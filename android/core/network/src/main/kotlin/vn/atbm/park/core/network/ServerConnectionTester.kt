package vn.atbm.park.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException

/**
 * Kiểm tra khả năng kết nối và tính hợp lệ của chứng chỉ TLS (CA pinning)
 * tới `/api/v1/health` trước khi lưu địa chỉ máy chủ mới.
 */
@Singleton
class ServerConnectionTester internal constructor(
    private val probeClient: OkHttpClient,
    private val pinnedCaSha256: () -> String,
    private val allowHttpForTest: Boolean = false,
) {

    @Inject
    constructor(
        @BaseClient baseClient: OkHttpClient,
        store: ServerConfigStore,
    ) : this(
        probeClient = baseClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build(),
        pinnedCaSha256 = store::pinnedCaSha256,
        allowHttpForTest = false,
    )

    suspend fun verify(rawInput: String): Result<String> {
        val parsed = ServerUrlParser.parse(rawInput).getOrElse { return Result.failure(it) }
        val expectedFp = parsed.caFingerprint
        if (expectedFp != null) {
            val appFp = pinnedCaSha256().lowercase()
            if (expectedFp != appFp) {
                return Result.failure(
                    IllegalStateException(
                        "Chứng chỉ CA của máy chủ không khớp với bản ứng dụng này. " +
                            "Hãy build và cài lại APK từ máy chủ mới.",
                    ),
                )
            }
        }
        return probeHealth(parsed.baseUrl)
    }

    internal suspend fun probeHealth(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val healthUrl = baseUrl.trimEnd('/') + "/api/v1/health"
        if (!allowHttpForTest && !healthUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("Chỉ hỗ trợ kết nối HTTPS."))
        }
        val hostLabel = runCatching {
            val u = baseUrl.toHttpUrl()
            if (u.port == 443) u.host else "${u.host}:${u.port}"
        }.getOrDefault(baseUrl)

        val request = Request.Builder()
            .url(healthUrl)
            .header("Accept", "application/json")
            .build()

        try {
            probeClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Máy chủ tại $hostLabel phản hồi mã lỗi HTTP ${response.code}."),
                    )
                }
                val body = response.body?.string().orEmpty()
                val status = runCatching {
                    Json.parseToJsonElement(body).jsonObject["status"]?.jsonPrimitive?.content
                }.getOrNull()
                if (status != "ok") {
                    return@withContext Result.failure(
                        IOException("Địa chỉ $hostLabel không phải máy chủ Smart Park hợp lệ."),
                    )
                }
                Result.success(baseUrl)
            }
        } catch (e: SSLException) {
            Result.failure(
                IOException(
                    "Không xác thực được chứng chỉ TLS tại $hostLabel (IP chưa có trong chứng chỉ hoặc lệch Root CA). " +
                        "Hãy chạy Start-SmartPark.cmd trên máy chủ rồi quét lại.",
                    e,
                ),
            )
        } catch (e: IOException) {
            Result.failure(
                IOException(
                    "Không kết nối được tới $hostLabel. Kiểm tra điện thoại có cùng mạng Wi-Fi với máy chủ và cổng HTTPS không bị tường lửa chặn.",
                    e,
                ),
            )
        }
    }
}
