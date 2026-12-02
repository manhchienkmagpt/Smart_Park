package vn.atbm.park.core.data

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Instant
import javax.net.ssl.SSLHandshakeException

class DataErrorTest {

    private fun httpError(code: Int, body: String) = HttpException(
        Response.error<Unit>(code, body.toResponseBody("application/json".toMediaType())),
    )

    @Test
    fun `server business error is mapped to Api with code and Vietnamese message`() = runTest {
        val result = apiCall<Unit> {
            throw httpError(409, """{"error":{"code":"INSUFFICIENT_FUNDS","message":"Số dư ví không đủ"}}""")
        }
        val error = result.exceptionOrNull() as DataError.Api
        assertEquals(409, error.httpStatus)
        assertEquals("INSUFFICIENT_FUNDS", error.code)
        assertEquals("Số dư ví không đủ", error.message)
    }

    @Test
    fun `401 maps to Unauthorized and non-JSON body still gives a message`() = runTest {
        assertTrue(apiCall<Unit> { throw httpError(401, "{}") }.exceptionOrNull() is DataError.Unauthorized)
        val err = apiCall<Unit> { throw httpError(502, "<html>bad gateway</html>") }.exceptionOrNull() as DataError.Api
        assertEquals("HTTP_502", err.code)
    }

    @Test
    fun `TLS failure is reported as insecure connection, not generic network error`() = runTest {
        val tls = apiCall<Unit> { throw SSLHandshakeException("untrusted cert") }.exceptionOrNull()
        assertTrue(tls is DataError.Insecure)
        val io = apiCall<Unit> { throw IOException("timeout") }.exceptionOrNull()
        assertTrue(io is DataError.Network)
    }

    @Test
    fun `malformed payloads become a DataError instead of crashing`() = runTest {
        val badJson = apiCall<Unit> { throw kotlinx.serialization.SerializationException("missing field") }
        assertTrue(badJson.exceptionOrNull() is DataError.Malformed)
        val badDate = apiCall { "not-a-date".toInstant() }
        assertTrue(badDate.exceptionOrNull() is DataError.Malformed)
    }

    @Test
    fun `timestamps with Z or offset are parsed to the same instant`() {
        val expected = Instant.parse("2026-12-02T06:30:00Z")
        assertEquals(expected, "2026-12-02T06:30:00Z".toInstant())
        assertEquals(expected, "2026-12-02T06:30:00+00:00".toInstant())
        assertEquals(expected, "2026-12-02T13:30:00+07:00".toInstant())
    }
}
