package vn.atbm.park.core.network

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import vn.atbm.park.core.security.AuthTokens
import vn.atbm.park.core.security.TokenStore
import java.util.concurrent.atomic.AtomicInteger

private class FakeTokenStore(var tokens: AuthTokens?) : TokenStore {
    override fun current() = tokens
    override suspend fun save(tokens: AuthTokens) { this.tokens = tokens }
    override suspend fun clear() { tokens = null }
}

class TokenAuthenticatorTest {
    private val server = MockWebServer()
    private val refreshCalls = AtomicInteger()
    private var refreshStatus = 200
    private lateinit var store: FakeTokenStore
    private lateinit var events: SessionEvents
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/v1/auth/refresh" -> {
                    refreshCalls.incrementAndGet()
                    Thread.sleep(150) // mô phỏng độ trễ để các 401 song song chồng lên nhau
                    if (refreshStatus == 200) {
                        MockResponse().setBody(
                            """{"access_token":"new-access","refresh_token":"new-refresh","expires_in":900,
                               "user":{"id":1,"email":"a@b.vn","full_name":"A","role":"VISITOR","created_at":"2026-01-01T00:00:00Z"}}""",
                        )
                    } else {
                        MockResponse().setResponseCode(refreshStatus).setBody("""{"error":{"code":"X","message":"x"}}""")
                    }
                }
                else -> if (request.getHeader("Authorization") == "Bearer new-access") {
                    MockResponse().setBody("{}")
                } else {
                    MockResponse().setResponseCode(401)
                }
            }
        }
        server.start()
        store = FakeTokenStore(AuthTokens("old-access", "old-refresh"))
        events = SessionEvents()
        val json = Json { ignoreUnknownKeys = true }
        val refreshApi = Retrofit.Builder().baseUrl(server.url("/")).client(OkHttpClient())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build().create(RefreshApi::class.java)
        client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, { refreshApi }, events))
            .build()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build()).execute()

    @Test
    fun `parallel 401s trigger exactly one refresh and all requests succeed`() = runTest {
        val codes = (1..5).map { async(kotlinx.coroutines.Dispatchers.IO) { get("/api/v1/tickets").use { it.code } } }.awaitAll()
        assertEquals(listOf(200, 200, 200, 200, 200), codes)
        assertEquals(1, refreshCalls.get())
        assertEquals(AuthTokens("new-access", "new-refresh"), store.tokens)
    }

    @Test
    fun `rejected refresh clears tokens and signals session expiry`() = runBlocking {
        refreshStatus = 401
        val expired = async { withTimeoutOrNull(3_000) { events.expired.first() } }
        val code = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { get("/api/v1/wallet").use { it.code } }
        assertEquals(401, code)
        assertNull(store.tokens)
        assertEquals(Unit, expired.await())
    }

    @Test
    fun `rate-limited or failing refresh keeps the session for a later retry`() = runBlocking {
        for (status in listOf(429, 503)) {
            refreshStatus = status
            store.tokens = AuthTokens("old-access", "old-refresh")
            val expired = async { withTimeoutOrNull(500) { events.expired.first() } }
            val code = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { get("/api/v1/wallet").use { it.code } }
            assertEquals(401, code)
            assertEquals(AuthTokens("old-access", "old-refresh"), store.tokens)
            assertNull(expired.await())
        }
    }

    @Test
    fun `login request is sent without Authorization header`() {
        get("/api/v1/auth/login").close()
        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Authorization"))
    }
}
