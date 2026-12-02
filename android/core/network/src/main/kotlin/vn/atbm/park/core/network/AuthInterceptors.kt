package vn.atbm.park.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import vn.atbm.park.core.network.dto.RefreshRequest
import vn.atbm.park.core.security.AuthTokens
import vn.atbm.park.core.security.TokenStore
import javax.inject.Inject
import javax.inject.Singleton

private const val AUTH_HEADER = "Authorization"

/**
 * Gắn access token. Cùng client phục vụ cả endpoint công khai (login/register...) nên khi chưa có
 * token thì gửi không header (skill android-retrofit: quyết định throw-vs-proceed).
 */
@Singleton
internal class AuthInterceptor @Inject constructor(
    private val tokenStore: TokenStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.contains("/auth/") && !request.url.encodedPath.endsWith("/logout")) {
            return chain.proceed(request)
        }
        val token = tokenStore.current()?.accessToken ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header(AUTH_HEADER, "Bearer $token").build())
    }
}

/**
 * Khi nhận 401: làm mới token MỘT lần, các request song song dùng chung kết quả (khoá đồng bộ),
 * refresh token mới được lưu trước khi dùng access token mới (skill token-storage).
 * Không refresh khi 403 (sai quyền, refresh sẽ lặp vô hạn).
 */
@Singleton
internal class TokenAuthenticator @Inject constructor(
    private val tokenStore: TokenStore,
    private val refreshApi: dagger.Lazy<RefreshApi>,
    private val sessionEvents: SessionEvents,
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) return null
        val failedToken = response.request.header(AUTH_HEADER)?.removePrefix("Bearer ") ?: return null

        val fresh: AuthTokens = synchronized(lock) {
            val current = tokenStore.current() ?: return null
            if (current.accessToken != failedToken) {
                current // request khác đã refresh xong
            } else {
                val result = runCatching {
                    refreshApi.get().refresh(RefreshRequest(current.refreshToken)).execute()
                }.getOrNull()
                val body = result?.takeIf { it.isSuccessful }?.body()
                if (body == null) {
                    // Chỉ huỷ phiên khi server khẳng định refresh token không hợp lệ (400/401).
                    // 429 (rate limit), 5xx, lỗi mạng: giữ token để thử lại sau.
                    if (result != null && result.code() in setOf(400, 401)) {
                        runBlocking { tokenStore.clear() }
                        sessionEvents.notifyExpired()
                    }
                    return null
                }
                AuthTokens(body.accessToken, body.refreshToken).also { runBlocking { tokenStore.save(it) } }
            }
        }
        return response.request.newBuilder().header(AUTH_HEADER, "Bearer ${fresh.accessToken}").build()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
