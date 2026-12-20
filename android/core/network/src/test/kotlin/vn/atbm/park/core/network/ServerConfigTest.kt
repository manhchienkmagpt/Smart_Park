package vn.atbm.park.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class ServerConfigTest {

    private val validFp = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"

    @Test
    fun `parser accepts HTTPS LAN URLs, app URLs, custom ports, and manual IPs`() {
        assertEquals(
            ParsedServerEndpoint("https://192.168.1.45/", null),
            ServerUrlParser.parse("https://192.168.1.45/app/").getOrThrow(),
        )
        assertEquals(
            ParsedServerEndpoint("https://192.168.1.45/", null),
            ServerUrlParser.parse("https://192.168.1.45:443/app/").getOrThrow(),
        )
        assertEquals(
            ParsedServerEndpoint("https://192.168.1.45:8443/", null),
            ServerUrlParser.parse("https://192.168.1.45:8443/app/").getOrThrow(),
        )
        assertEquals(
            ParsedServerEndpoint("https://192.168.1.45/", null),
            ServerUrlParser.parse("192.168.1.45").getOrThrow(),
        )
        assertEquals(
            ParsedServerEndpoint("https://192.168.1.45:8443/", null),
            ServerUrlParser.parse("192.168.1.45:8443").getOrThrow(),
        )
    }

    @Test
    fun `parser accepts smartpark connect deep link with optional CA fingerprint`() {
        val raw = "smartpark://connect?url=https%3A%2F%2F192.168.1.45%3A8443%2F&fp=${validFp.uppercase()}"
        val parsed = ServerUrlParser.parse(raw).getOrThrow()
        assertEquals("https://192.168.1.45:8443/", parsed.baseUrl)
        assertEquals(validFp, parsed.caFingerprint)

        val withoutFp = ServerUrlParser.parse("smartpark://connect?url=https%3A%2F%2F10.0.0.5%2F").getOrThrow()
        assertEquals("https://10.0.0.5/", withoutFp.baseUrl)
        assertNull(withoutFp.caFingerprint)
    }

    @Test
    fun `parser rejects HTTP, credentials, unknown schemes, and malformed fingerprints`() {
        assertTrue(ServerUrlParser.parse("").isFailure)
        assertTrue(ServerUrlParser.parse("http://192.168.1.45/").isFailure)
        assertTrue(ServerUrlParser.parse("javascript:alert(1)").isFailure)
        assertTrue(ServerUrlParser.parse("https://user:pass@192.168.1.45/").isFailure)
        assertTrue(ServerUrlParser.parse("smartpark://ride/12").isFailure)
        assertTrue(ServerUrlParser.parse("smartpark://connect?url=http%3A%2F%2F192.168.1.45%2F").isFailure)
        assertTrue(ServerUrlParser.parse("smartpark://connect?url=https%3A%2F%2F192.168.1.45%2F&fp=nothex").isFailure)
    }

    @Test
    fun `dynamic base url interceptor routes requests to updated server at runtime`() {
        val serverA = MockWebServer()
        val serverB = MockWebServer()
        serverA.enqueue(MockResponse().setBody("from-A"))
        serverB.enqueue(MockResponse().setBody("from-B"))
        serverA.start()
        serverB.start()
        try {
            val activeTarget = AtomicReference(serverA.url("/"))
            val client = OkHttpClient.Builder()
                .addInterceptor(
                    DynamicBaseUrlInterceptor(
                        defaultOrigin = "https://10.0.2.2/".toHttpUrl(),
                        targetUrlProvider = { activeTarget.get() },
                    ),
                )
                .build()

            val bodyA = client.newCall(Request.Builder().url("https://10.0.2.2/api/v1/health").build())
                .execute().use { it.body?.string() }
            assertEquals("from-A", bodyA)

            activeTarget.set(serverB.url("/"))
            val bodyB = client.newCall(Request.Builder().url("https://10.0.2.2/api/v1/health").build())
                .execute().use { it.body?.string() }
            assertEquals("from-B", bodyB)
        } finally {
            serverA.shutdown()
            serverB.shutdown()
        }
    }

    @Test
    fun `connection tester validates health JSON and rejects mismatched CA fingerprint`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"other"}"""))
        server.start()
        try {
            val tester = ServerConnectionTester(
                probeClient = OkHttpClient(),
                pinnedCaSha256 = { validFp },
                allowHttpForTest = true,
            )

            // Valid health endpoint
            val ok = tester.probeHealth(server.url("/").toString())
            assertTrue(ok.isSuccess)

            // Non-Smart-Park JSON payload rejected
            val badPayload = tester.probeHealth(server.url("/").toString())
            assertTrue(badPayload.isFailure)

            // Mismatched CA fingerprint rejected before network call
            val wrongFp = "0".repeat(64)
            val mismatch = tester.verify("smartpark://connect?url=https%3A%2F%2F192.168.1.45%2F&fp=$wrongFp")
            assertTrue(mismatch.isFailure)
            assertTrue(mismatch.exceptionOrNull()?.message.orEmpty().contains("CA"))
        } finally {
            server.shutdown()
        }
    }
}
