package vn.atbm.park.core.data

import kotlinx.serialization.json.Json
import retrofit2.HttpException
import vn.atbm.park.core.network.dto.ErrorEnvelope
import java.io.IOException
import java.time.DateTimeException
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

/** Lỗi miền dữ liệu — ngoại lệ của Retrofit/OkHttp không bao giờ lọt lên ViewModel. */
sealed class DataError(override val message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: Throwable) :
        DataError("Không kết nối được máy chủ. Kiểm tra mạng và thử lại.", cause)

    class Insecure(cause: Throwable) :
        DataError("Kết nối không an toàn: chứng chỉ máy chủ không hợp lệ.", cause)

    /** Lỗi do server trả về với mã nghiệp vụ, vd. INSUFFICIENT_FUNDS, SLOT_FULL. */
    class Api(val httpStatus: Int, val code: String, message: String) : DataError(message)

    class Unauthorized(message: String) : DataError(message)

    /** Phản hồi không đúng định dạng mong đợi (JSON lạ, thời gian sai...). */
    class Malformed(cause: Throwable) : DataError("Dữ liệu từ máy chủ không hợp lệ", cause)
}

private val errorJson = Json { ignoreUnknownKeys = true }

internal suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e // không nuốt cancellation của coroutine
} catch (e: HttpException) {
    Result.failure(e.toDataError())
} catch (e: SSLException) {
    Result.failure(DataError.Insecure(e))
} catch (e: IOException) {
    Result.failure(DataError.Network(e))
} catch (e: IllegalArgumentException) {
    // gồm SerializationException của kotlinx.serialization và enum/giá trị không hợp lệ
    Result.failure(DataError.Malformed(e))
} catch (e: DateTimeException) {
    Result.failure(DataError.Malformed(e))
}

private fun HttpException.toDataError(): DataError {
    val body = response()?.errorBody()?.string()
    val parsed = body?.let { runCatching { errorJson.decodeFromString<ErrorEnvelope>(it) }.getOrNull() }
    val message = parsed?.error?.message ?: "Lỗi máy chủ (${code()})"
    return if (code() == 401) DataError.Unauthorized(message)
    else DataError.Api(code(), parsed?.error?.code ?: "HTTP_${code()}", message)
}
