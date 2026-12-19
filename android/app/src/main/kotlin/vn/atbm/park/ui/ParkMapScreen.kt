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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import vn.atbm.park.core.data.ParkEvents
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.ByteArrayInputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.atbm.park.core.network.BuildConfig

@Serializable data object MapDestination

@HiltViewModel
internal class MapViewModel @Inject constructor(val client: OkHttpClient) : ViewModel()

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ParkMapScreen(onBack: () -> Unit, onRide: (Long) -> Unit) {
    val vm: MapViewModel = hiltViewModel()
    val base = BuildConfig.BASE_URL.trimEnd('/')
    var mapView by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(Unit) {
        ParkEvents.events.collect {
            mapView?.evaluateJavascript("window.dispatchEvent(new Event('park-update'))", null)
        }
    }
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

                    // Only the map data request uses the signed-in client. Scripts never see tokens.
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val url = request.url.toString()
                        if (url != "$base/api/v1/park/map" || request.method != "GET") return null
                        return try {
                            vm.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                                WebResourceResponse("application/json", "UTF-8", response.code,
                                    response.message.ifBlank { "Map" }, mapOf("Cache-Control" to "no-store"),
                                    ByteArrayInputStream(response.body?.bytes() ?: byteArrayOf()))
                            }
                        } catch (_: IOException) {
                            WebResourceResponse("application/json", "UTF-8", 503, "Unavailable", emptyMap(), null)
                        }
                    }
                }
                loadUrl("$base/native-map")
            }
        },
        onRelease = { mapView = null; it.destroy() },
    )
}
