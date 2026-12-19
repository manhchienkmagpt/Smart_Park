package vn.atbm.park

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.atbm.park.core.designsystem.theme.ParkTheme
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertPathValidatorException
import javax.inject.Inject
import javax.net.ssl.SSLHandshakeException

@AndroidEntryPoint
class TlsDemoActivity : ComponentActivity() {
    // The same singleton that Hilt supplies to ParkApi.
    @Inject lateinit var client: OkHttpClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val roots = client.x509TrustManager!!.acceptedIssuers
        val fingerprint = roots.singleOrNull()?.let { ca ->
            MessageDigest.getInstance("SHA-256").digest(ca.encoded).joinToString("") { "%02X".format(it) }
        }
        val candidate = intent.getStringExtra("candidateSha256")
        setContent {
            ParkTheme {
                Column(
                    Modifier.fillMaxSize().systemBarsPadding().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("OkHttp tin CA nào?", style = MaterialTheme.typography.headlineMedium)
                    Text("CA tin cậy: ${roots.size}", style = MaterialTheme.typography.titleLarge)
                    if (fingerprint != null) {
                        Text("SHA-256 của CA trong app", style = MaterialTheme.typography.labelLarge)
                        Text(fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                    if (candidate != null) {
                        Text("SHA-256 của CA vừa nhập", style = MaterialTheme.typography.labelLarge)
                        Text(candidate, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        Text(
                            when {
                                fingerprint == null -> "Không xác định được CA duy nhất"
                                candidate == fingerprint -> "OkHttp tin CA vừa nhập"
                                else -> "OkHttp không tin CA vừa nhập"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = if (candidate == fingerprint) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text("GET /api/v1/health", fontFamily = FontFamily.Monospace)
                    Probe("CA nội bộ", 18443)
                    if (candidate == null) Probe("CA thử nghiệm", 18444)
                }
            }
        }
    }

    @Composable
    private fun Probe(label: String, port: Int) {
        var result by remember { mutableStateOf("Đang kết nối…") }
        LaunchedEffect(port) {
            result = withContext(Dispatchers.IO) {
                val request = Request.Builder().url("https://10.0.2.2:$port/api/v1/health").build()
                try {
                    client.newCall(request).execute().use { "HTTP ${it.code}" }
                } catch (e: SSLHandshakeException) {
                    val cause = generateSequence<Throwable>(e) { it.cause }
                        .filterIsInstance<CertPathValidatorException>().firstOrNull()
                    if (cause?.message?.contains("Trust anchor for certification path not found") == true) {
                        "Từ chối · Trust anchor for certification path not found"
                    } else {
                        "Lỗi bắt tay TLS khác"
                    }
                } catch (e: IOException) {
                    e.javaClass.simpleName
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$label · 10.0.2.2:$port")
                Text("$port → $result", style = MaterialTheme.typography.titleMedium,
                    color = if (result.startsWith("HTTP")) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.primary)
            }
        }
    }
}
