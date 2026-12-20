package vn.atbm.park.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.ByteArrayInputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.atbm.park.core.data.ParkEvents
import vn.atbm.park.core.network.BaseClient
import vn.atbm.park.core.network.ServerConfigStore

@Serializable data object MapDestination

@HiltViewModel
internal class MapViewModel @Inject constructor(
    val client: OkHttpClient,
    @BaseClient val baseClient: OkHttpClient,
    val serverConfig: ServerConfigStore,
) : ViewModel()

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ParkMapScreen(onBack: () -> Unit, onRide: (Long) -> Unit) {
    val vm: MapViewModel = hiltViewModel()
    val currentBase by vm.serverConfig.baseUrl.collectAsStateWithLifecycle()
    val base = currentBase.trimEnd('/')
    var mapView by remember(base) { mutableStateOf<WebView?>(null) }

    LaunchedEffect(base) {
        ParkEvents.events.collect {
            mapView?.evaluateJavascript("window.dispatchEvent(new Event('park-update'))", null)
        }
    }

    key(base) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    mapView = this
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            if (request.isForMainFrame && uri.scheme == "smartpark") {
                                when (uri.host) {
                                    "back" -> onBack()
                                    "ride" -> uri.lastPathSegment?.toLongOrNull()?.let(onRide)
                                }
                            }
                            return true
                        }

                        // Mọi GET cùng origin (HTML/JS/CSS và /api/v1/park/map) đi qua OkHttp với ParkTrust
                        // để hỗ trợ IP LAN động mà không giảm bảo mật CA pinning.
                        // Chỉ riêng /api/v1/park/map dùng client đã gắn Bearer token; script không thấy token.
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val url = request.url.toString()
                            if (request.method != "GET" || !url.startsWith("$base/")) return null
                            val isMapApi = url == "$base/api/v1/park/map"
                            val httpClient = if (isMapApi) vm.client else vm.baseClient
                            return try {
                                httpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                                    val contentType = response.header("Content-Type")
                                    val mimeType = contentType?.substringBefore(';')?.trim()?.ifBlank { null }
                                        ?: inferMimeType(url, isMapApi)
                                    val charset = contentType
                                        ?.split(';')
                                        ?.firstOrNull { it.trim().startsWith("charset=", ignoreCase = true) }
                                        ?.substringAfter('=')
                                        ?.trim()
                                        ?.ifBlank { null }
                                        ?: "UTF-8"
                                    val headers = if (isMapApi) mapOf("Cache-Control" to "no-store") else emptyMap()
                                    WebResourceResponse(
                                        mimeType,
                                        charset,
                                        response.code,
                                        response.message.ifBlank { "OK" },
                                        headers,
                                        ByteArrayInputStream(response.body?.bytes() ?: byteArrayOf()),
                                    )
                                }
                            } catch (_: IOException) {
                                WebResourceResponse(
                                    if (isMapApi) "application/json" else "text/plain",
                                    "UTF-8",
                                    503,
                                    "Unavailable",
                                    emptyMap(),
                                    null,
                                )
                            }
                        }
                    }
                    loadUrl("$base/native-map")
                }
            },
            onRelease = { mapView = null; it.destroy() },
        )
    }
}

private fun inferMimeType(url: String, isMapApi: Boolean): String = when {
    isMapApi -> "application/json"
    url.endsWith(".js", ignoreCase = true) -> "application/javascript"
    url.endsWith(".css", ignoreCase = true) -> "text/css"
    url.endsWith(".svg", ignoreCase = true) -> "image/svg+xml"
    url.endsWith(".png", ignoreCase = true) -> "image/png"
    url.endsWith(".jpg", ignoreCase = true) || url.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
    url.endsWith(".json", ignoreCase = true) -> "application/json"
    else -> "text/html"
}
