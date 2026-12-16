/* Lucian UX/UI Prompt #478 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#478
 * Corner-bracket snap-in & laser beam sweep QR presentation card with friendly consumer wording.
 */
package vn.atbm.park.core.designsystem.component

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
 * Hiển thị mã QR động tự làm mới định kỳ để ảnh chụp màn hình cũ không thể dùng lại.
 * Khung QR luôn giữ nền trắng tinh khiết kèm hiệu ứng 4 góc ngắm khép vào & tia sáng quét qua từ Lucian #478.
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

    // Tia sáng quét xuống mỗi lần nhận mã QR mới (.u478-sc) — hữu hạn nên không chặn Compose test clock
    val beamProgress = remember { Animatable(0f) }
    LaunchedEffect(qr?.token) {
        if (qr?.token != null) {
            beamProgress.snapTo(0f)
            beamProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            )
        }
    }

    val bracketScale by animateFloatAsState(
        targetValue = if (qr != null) 1f else 1.09f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow),
        label = "u478_brackets",
    )

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val result = currentFetch()
                val current = result.getOrNull()
                if (current == null) {
                    qr = null
                    error = result.exceptionOrNull()?.message
                    delay(5_000)
                    continue
                }
                qr = current
                error = null
                val receivedAt = TimeSource.Monotonic.markNow()
                do {
                    remaining = current.ttlSeconds - receivedAt.elapsedNow().inWholeSeconds
                    delay(1_000)
                } while (remaining > REFRESH_BEFORE_SECONDS)
            }
        }
    }

    val bracketColor = MaterialTheme.colorScheme.primary

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusChip(text = "Vé điện tử chính hãng", tone = ChipTone.Success)
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 6.dp,
        ) {
            Column(
                Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(268.dp), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.size(248.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(18.dp))
                                .padding(10.dp),
                        ) {
                            Crossfade(targetState = qr?.token, label = "qr") { token ->
                                if (token != null) {
                                    QrCodeImage(token, Modifier.testTag("qr_image"), size = 224.dp)
                                } else {
                                    LoadingBox()
                                }
                            }
                            // Tia sáng quét nhẹ qua mã mới từ Lucian #478 (.u478-sc)
                            val p = beamProgress.value
                            if (qr != null && p > 0.01f && p < 0.99f) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val beamH = 44.dp.toPx()
                                    val y = (size.height + beamH) * p - beamH
                                    val fade = if (p < 0.15f) p / 0.15f else if (p > 0.82f) (1f - p) / 0.18f else 1f
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color(0xFF6A57F2).copy(alpha = 0.16f * fade),
                                                Color(0xFF6A57F2).copy(alpha = 0.42f * fade),
                                            ),
                                            startY = y,
                                            endY = y + beamH,
                                        ),
                                        topLeft = Offset(0f, y.coerceAtLeast(0f)),
                                        size = Size(size.width, beamH),
                                    )
                                    val lineY = (y + beamH).coerceIn(0f, size.height)
                                    drawLine(
                                        color = Color(0xFF6A57F2).copy(alpha = 0.75f * fade),
                                        start = Offset(size.width * 0.06f, lineY),
                                        end = Offset(size.width * 0.94f, lineY),
                                        strokeWidth = 2.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                    )
                                }
                            }
                        }
                    }

                    // 4 góc ngắm định vị khép vào theo lò xo (.u478-br)
                    Canvas(Modifier.fillMaxSize().scale(bracketScale)) {
                        val arm = 24.dp.toPx()
                        val stroke = 3.dp.toPx()
                        val w = size.width
                        val h = size.height
                        drawLine(bracketColor, Offset(0f, arm), Offset(0f, 0f), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Round)
                        drawRoundRect(
                            color = bracketColor.copy(alpha = 0.08f),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(20.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                }

                if (qr != null && error == null) {
                    val refreshIn = (remaining - REFRESH_BEFORE_SECONDS).coerceAtLeast(0)
                    LinearProgressIndicator(
                        progress = { (remaining.coerceIn(0, 60) / QR_TTL_SECONDS) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Filled.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            "Mã tự động đổi mới sau $refreshIn giây",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        ErrorBanner(error)

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    "Vui lòng mở trực tiếp màn hình này tại cổng. Ảnh chụp màn hình sẽ không có hiệu lực.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
