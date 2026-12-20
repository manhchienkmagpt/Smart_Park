package vn.atbm.park.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chuyển hướng động mọi request Retrofit/API từ host mặc định sang địa chỉ máy chủ
 * hiện tại trong [ServerConfigStore] mà không cần khởi tạo lại singleton Retrofit.
 */
@Singleton
class DynamicBaseUrlInterceptor internal constructor(
    private val defaultOrigin: HttpUrl,
    private val targetUrlProvider: () -> HttpUrl,
) : Interceptor {

    @Inject
    constructor(store: ServerConfigStore) : this(
        defaultOrigin = store.defaultBaseUrl.toHttpUrl(),
        targetUrlProvider = store::currentHttpUrl,
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host != defaultOrigin.host || url.port != defaultOrigin.port) {
            return chain.proceed(request)
        }
        val target = targetUrlProvider()
        if (url.scheme == target.scheme && url.host == target.host && url.port == target.port) {
            return chain.proceed(request)
        }
        val rewritten = url.newBuilder()
            .scheme(target.scheme)
            .host(target.host)
            .port(target.port)
            .build()
        return chain.proceed(request.newBuilder().url(rewritten).build())
    }
}
