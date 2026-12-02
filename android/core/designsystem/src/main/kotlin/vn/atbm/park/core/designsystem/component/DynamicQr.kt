package vn.atbm.park.core.designsystem.component

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import vn.atbm.park.core.model.QrCode
import kotlin.time.TimeSource

private const val REFRESH_BEFORE_SECONDS = 15L
private const val QR_TTL_SECONDS = 60f

/**
 * Hiển thị QR có chữ ký, hạn 60 giây. Tự xin QR mới trước khi hết hạn để ảnh chụp màn hình
 * cũ nhanh chóng vô giá trị; chỉ chạy khi màn hình đang hiển thị (RESUMED).
 */
@Composable
fun DynamicQr(
    title: String,
    subtitle: String,
    fetch: suspend () -> Result<QrCode>,
    modifier: Modifier = Modifier,
) {
    SecureScreen()
    var qr by remember { mutableStateOf<QrCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var remaining by remember { mutableLongStateOf(0L) }
    val currentFetch by rememberUpdatedState(fetch)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val result = currentFetch()
                val current = result.getOrNull()
                if (current == null) {
                    // Không giữ mã cũ (có thể đã hết hạn) trên màn hình khi làm mới thất bại
                    qr = null
                    error = result.exceptionOrNull()?.message
                    delay(5_000)
                    continue
                }
                qr = current
                error = null
                // Đếm ngược bằng đồng hồ đơn điệu từ lúc nhận mã → không lệ thuộc giờ máy bị sai
                val receivedAt = TimeSource.Monotonic.markNow()
                do {
                    remaining = current.ttlSeconds - receivedAt.elapsedNow().inWholeSeconds
                    delay(1_000)
                } while (remaining > REFRESH_BEFORE_SECONDS)
            }
        }
    }

    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
            Crossfade(targetState = qr?.token, label = "qr") { token ->
                if (token != null) QrCodeImage(token, Modifier.testTag("qr_image")) else LoadingBox()
            }
        }
        if (qr != null && error == null) {
            LinearProgressIndicator(
                progress = { (remaining.coerceIn(0, 60) / QR_TTL_SECONDS) },
                modifier = Modifier.fillMaxWidth(0.7f),
            )
            Text("Mã tự làm mới sau ${(remaining - REFRESH_BEFORE_SECONDS).coerceAtLeast(0)} giây",
                style = MaterialTheme.typography.bodyMedium)
        }
        ErrorBanner(error)
        Text(
            "Mỗi mã chỉ dùng được một lần và hết hạn sau 60 giây. Không chia sẻ ảnh chụp mã QR.",
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
