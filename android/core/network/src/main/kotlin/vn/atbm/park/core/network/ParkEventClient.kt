package vn.atbm.park.core.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.json.*
import okhttp3.*

internal fun parseEvent(line: String): String? {
    if (!line.startsWith("data:")) return null
    return runCatching {
            Json.parseToJsonElement(line.removePrefix("data:").trim())
                .jsonObject["type"]
                ?.jsonPrimitive
                ?.content
        }
        .getOrNull()
}

@Singleton
class ParkEventClient @Inject constructor(
    client: OkHttpClient,
    private val serverConfig: ServerConfigStore,
) {
    private val http = client.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun events() = serverConfig.baseUrl.flatMapLatest { base ->
        callbackFlow<String> {
            val request =
                Request.Builder()
                    .url(base.trimEnd('/') + "/api/v1/events/stream")
                    .header("Accept", "text/event-stream")
                    .build()
            val call = http.newCall(request)
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        close(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                if (!it.isSuccessful) throw IOException("SSE HTTP " + it.code)
                                val source =
                                    it.body?.source() ?: throw IOException("Empty stream")
                                while (!call.isCanceled()) {
                                    val line = source.readUtf8Line() ?: break
                                    parseEvent(line)?.let { kind -> trySend(kind) }
                                }
                            }
                            close(IOException("SSE disconnected"))
                        } catch (e: IOException) {
                            close(e)
                        }
                    }
                }
            )
            awaitClose { call.cancel() }
        }.retryWhen { e, n ->
            delay(1000L shl n.coerceAtMost(5).toInt())
            e is IOException
        }
    }
}
