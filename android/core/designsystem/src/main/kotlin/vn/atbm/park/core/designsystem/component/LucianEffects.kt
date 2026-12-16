/* Lucian UX/UI Prompt #447 (Day–night dark mode toggle), #406 (Verification code),
 * #480 (PIN keypad), #041 (Notched bottom tab bar), #062 (Sign-in card feedback)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Ported faithfully to Jetpack Compose Canvas, Spring Physics & Material 3 tokens.
 */
package vn.atbm.park.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import vn.atbm.park.core.designsystem.theme.ParkTheme
import kotlin.math.roundToInt

/**
 * Hiệu ứng lắc ngang (head-shake) từ Lucian #062 / #406 / #480 khi người dùng nhập sai.
 */
fun Modifier.lucianShake(triggerKey: Any?): Modifier = composed {
    val offsetX = remember { Animatable(0f) }
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        if (triggerKey != null) {
            offsetX.snapTo(0f)
            tilt.snapTo(0f)
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 480
                    (-18f) at 70
                    16f at 150
                    (-12f) at 230
                    8f at 310
                    (-4f) at 390
                    0f at 480
                },
            )
        }
    }
    this.graphicsLayer {
        translationX = offsetX.value
        rotationZ = offsetX.value * 0.04f
    }
}

/**
 * Lucian UX/UI Prompt #447 · Day–night dark mode toggle
 * Nút gạt Ngày–Đêm có bầu trời vẽ bên trong: Mặt trời vàng lăn sang thành Mặt trăng có hố thiên thạch,
 * bầu trời xanh chuyển sang tím than đêm, mây trắng lặn xuống và các vì sao rơi xuống lấp lánh.
 */
@Composable
fun DayNightThemeToggle(
    isDark: Boolean = ParkTheme.controller.isDark,
    onToggle: () -> Unit = ParkTheme.controller.toggle,
    modifier: Modifier = Modifier,
    width: Dp = 84.dp,
    height: Dp = 36.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "u447_press",
    )
    val progress by animateFloatAsState(
        targetValue = if (isDark) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 240f),
        label = "u447_progress",
    )
    val skyFraction = progress.coerceIn(0f, 1f)

    // Đảm bảo vùng chạm tối thiểu 48dp theo chuẩn Android (pro-rules.md)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics {
                role = Role.Switch
                contentDescription = "Chế độ ban đêm"
                stateDescription = if (isDark) "Đang bật ban đêm" else "Đang bật ban ngày"
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(width, height)
                .scale(pressScale)
                .shadow(4.dp, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50)),
        ) {
            val w = size.width
            val h = size.height
            val pad = h * 0.09f
            val thumbDiameter = h - pad * 2f
            val thumbRadius = thumbDiameter / 2f
            val travel = w - pad * 2f - thumbDiameter
            val thumbCenterX = pad + thumbRadius + travel * progress
            val thumbCenterY = h / 2f

            // 1. Nền bầu trời ban ngày (#3E97EC -> #86C8FF) chuyển sang đêm (#151840 -> #2C3170)
            drawRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF3E97EC), Color(0xFF86C8FF))),
            )
            if (skyFraction > 0.01f) {
                drawRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFF151840), Color(0xFF2C3170))),
                    alpha = skyFraction,
                )
            }

            // 2. Ba vòng hào quang mờ toả ra quanh mặt trời / mặt trăng (.u447-halo)
            drawCircle(Color.White.copy(alpha = 0.06f), radius = h * 1.15f, center = Offset(thumbCenterX, thumbCenterY))
            drawCircle(Color.White.copy(alpha = 0.09f), radius = h * 0.88f, center = Offset(thumbCenterX, thumbCenterY))
            drawCircle(Color.White.copy(alpha = 0.13f), radius = h * 0.64f, center = Offset(thumbCenterX, thumbCenterY))

            // 3. Hai lớp mây trắng lặn xuống khi chuyển sang ban đêm (.u447-cl)
            val cloudDrop = skyFraction * h * 0.95f
            if (skyFraction < 0.99f) {
                val backCloud = Color(0xFFCFE7FF).copy(alpha = 1f - skyFraction)
                val frontCloud = Color.White.copy(alpha = 1f - skyFraction)
                val puffsBack = listOf(0.42f to 0.72f, 0.56f to 0.58f, 0.72f to 0.64f, 0.86f to 0.48f, 0.98f to 0.62f)
                puffsBack.forEach { (fx, fy) ->
                    drawCircle(backCloud, radius = h * 0.25f, center = Offset(w * fx, h * fy + cloudDrop))
                }
                val puffsFront = listOf(0.35f to 0.92f, 0.50f to 0.80f, 0.66f to 0.86f, 0.82f to 0.74f, 0.95f to 0.84f)
                puffsFront.forEach { (fx, fy) ->
                    drawCircle(frontCloud, radius = h * 0.24f, center = Offset(w * fx, h * fy + cloudDrop))
                }
            }

            // 4. Các vì sao 4 cánh rơi từ trên xuống khi trời tối (.u447-sr)
            if (skyFraction > 0.05f) {
                val starSlide = (1f - skyFraction) * (-h * 0.55f)
                val starAlpha = skyFraction
                val sparkles = listOf(
                    Triple(0.16f, 0.28f, h * 0.095f),
                    Triple(0.34f, 0.22f, h * 0.075f),
                    Triple(0.25f, 0.62f, h * 0.08f),
                    Triple(0.46f, 0.48f, h * 0.065f),
                )
                sparkles.forEach { (sx, sy, sr) ->
                    val cx = w * sx
                    val cy = h * sy + starSlide
                    val starPath = Path().apply {
                        moveTo(cx, cy - sr)
                        quadraticTo(cx, cy, cx + sr, cy)
                        quadraticTo(cx, cy, cx, cy + sr)
                        quadraticTo(cx, cy, cx - sr, cy)
                        quadraticTo(cx, cy, cx, cy - sr)
                        close()
                    }
                    drawPath(starPath, Color.White.copy(alpha = starAlpha))
                }
                val dots = listOf(0.10f to 0.56f, 0.40f to 0.76f, 0.52f to 0.22f, 0.29f to 0.84f)
                dots.forEach { (dx, dy) ->
                    drawCircle(
                        Color.White.copy(alpha = starAlpha * 0.85f),
                        radius = h * 0.022f,
                        center = Offset(w * dx, h * dy + starSlide),
                    )
                }
            }

            // 5. Đĩa Mặt trời vàng xoay 200 độ biến thành Mặt trăng bạc có 3 miệng hố (.u447-th)
            val thumbCenter = Offset(thumbCenterX, thumbCenterY)
            drawCircle(
                color = Color.Black.copy(alpha = 0.22f),
                radius = thumbRadius,
                center = Offset(thumbCenterX, thumbCenterY + h * 0.03f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFE27A), Color(0xFFFFC21F), Color(0xFFF2A900)),
                    center = Offset(thumbCenterX - thumbRadius * 0.28f, thumbCenterY - thumbRadius * 0.28f),
                    radius = thumbDiameter * 0.85f,
                ),
                radius = thumbRadius,
                center = thumbCenter,
            )
            if (skyFraction > 0.02f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFF4F3FA).copy(alpha = skyFraction),
                            Color(0xFFD6D3E6).copy(alpha = skyFraction),
                            Color(0xFFB9B5CF).copy(alpha = skyFraction),
                        ),
                        center = Offset(thumbCenterX - thumbRadius * 0.28f, thumbCenterY - thumbRadius * 0.28f),
                        radius = thumbDiameter * 0.85f,
                    ),
                    radius = thumbRadius,
                    center = thumbCenter,
                )
                rotate(degrees = progress * 200f - 200f, pivot = thumbCenter) {
                    val craterColor = Color(0xFFA9A4C4).copy(alpha = skyFraction)
                    drawCircle(
                        craterColor,
                        radius = thumbRadius * 0.22f * skyFraction,
                        center = Offset(thumbCenterX - thumbRadius * 0.28f, thumbCenterY - thumbRadius * 0.20f),
                    )
                    drawCircle(
                        craterColor,
                        radius = thumbRadius * 0.26f * skyFraction,
                        center = Offset(thumbCenterX + thumbRadius * 0.28f, thumbCenterY + thumbRadius * 0.24f),
                    )
                    drawCircle(
                        craterColor,
                        radius = thumbRadius * 0.13f * skyFraction,
                        center = Offset(thumbCenterX + thumbRadius * 0.24f, thumbCenterY - thumbRadius * 0.36f),
                    )
                }
            }
        }
    }
}

/**
 * Lucian UX/UI Prompt #406 · Verification code (6 ô hiển thị mã xác thực có hiệu ứng pop & viền focus).
 */
@Composable
fun LucianVerificationBoxes(
    code: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorTrigger: Any? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .lucianShake(errorTrigger),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val activeIndex = code.length.coerceAtMost(5)
            repeat(6) { index ->
                val char = code.getOrNull(index)?.toString().orEmpty()
                val filled = char.isNotEmpty()
                val isCurrent = !isError && index == activeIndex && code.length < 6

                val digitScale by animateFloatAsState(
                    targetValue = if (filled) 1f else 0.4f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                    label = "u406_pop_$index",
                )
                val borderColor by animateColorAsState(
                    targetValue = when {
                        isError -> MaterialTheme.colorScheme.error
                        isCurrent -> MaterialTheme.colorScheme.primary
                        filled -> MaterialTheme.colorScheme.outline
                        else -> MaterialTheme.colorScheme.outlineVariant
                    },
                    label = "u406_border_$index",
                )
                val bgColor by animateColorAsState(
                    targetValue = when {
                        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        isCurrent || filled -> MaterialTheme.colorScheme.surface
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    label = "u406_bg_$index",
                )

                Box(
                    modifier = Modifier
                        .then(
                            if (isCurrent) {
                                Modifier.border(
                                    3.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    RoundedCornerShape(15.dp),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .padding(2.dp)
                        .size(width = 44.dp, height = 54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .border(if (isCurrent) 1.8.dp else 1.dp, borderColor, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (filled) {
                        Text(
                            text = char,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.scale(digitScale),
                        )
                    } else if (isCurrent) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Lucian UX/UI Prompt #480 · PIN keypad (bàn phím số tiêu chuẩn 1–9, 0, xoá lùi với phản hồi nhấn lò xo).
 */
@Composable
fun LucianPinKeypad(
    code: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
        )
        rows.forEach { rowDigits ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowDigits.forEach { d ->
                    KeypadCell(
                        modifier = Modifier.weight(1f),
                        enabled = enabled,
                        onClick = { if (code.length < 6) onCodeChange(code + d) },
                    ) {
                        Text(
                            text = d,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f).height(50.dp))
            KeypadCell(
                modifier = Modifier.weight(1f),
                enabled = enabled,
                onClick = { if (code.length < 6) onCodeChange(code + "0") },
            ) {
                Text(
                    text = "0",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            KeypadCell(
                modifier = Modifier.weight(1f),
                enabled = enabled && code.isNotEmpty(),
                onClick = { if (code.isNotEmpty()) onCodeChange(code.dropLast(1)) },
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Xoá số",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun KeypadCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pillScale by animateFloatAsState(
        targetValue = if (pressed) 1.04f else 0.96f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "u480_key_pill",
    )
    val contentScale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessHigh),
        label = "u480_key_txt",
    )
    Box(
        modifier = modifier
            .height(50.dp)
            .scale(pillScale)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (pressed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.scale(contentScale), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Lucian UX/UI Prompt #041 · Notched bottom tab bar
 * Thanh điều hướng có cạnh trên lõm tròn (notch) trượt theo lò xo tới đúng vị trí tab đang chọn,
 * đồng thời quả cầu gradient nổi lên nâng biểu tượng của tab đó lên cao và hiện nhãn bên dưới.
 */
data class LucianNavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

@Composable
fun LucianNotchedNavBar(
    tabs: List<LucianNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val safeIndex = selectedIndex.coerceIn(0, tabs.lastIndex)
    val animatedIndex by animateFloatAsState(
        targetValue = safeIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "u041_notch_x",
    )

    val ext = ParkTheme.colors
    val barColor = MaterialTheme.colorScheme.surface
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val bubbleBrush = Brush.linearGradient(listOf(ext.heroStart, ext.heroMid, ext.heroEnd))

    val barHeight = 68.dp
    val bubbleSize = 50.dp
    val bubbleLift = 18.dp
    val totalHeight = barHeight + bubbleLift

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .height(totalHeight),
    ) {
        // Nền thanh điều hướng có khoét hõm cung tròn mềm mại trượt theo animatedIndex (.u041-bar)
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(barHeight),
        ) {
            val w = size.width
            val h = size.height
            val slotW = w / tabs.size
            val cx = slotW * (animatedIndex + 0.5f)
            val notchR = 32.dp.toPx()
            val shoulder = 16.dp.toPx()
            val depth = 22.dp.toPx()

            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo((cx - notchR - shoulder).coerceAtLeast(0f), 0f)
                cubicTo(
                    cx - notchR * 0.65f, 0f,
                    cx - notchR * 0.72f, depth,
                    cx, depth,
                )
                cubicTo(
                    cx + notchR * 0.72f, depth,
                    cx + notchR * 0.65f, 0f,
                    (cx + notchR + shoulder).coerceAtMost(w), 0f,
                )
                lineTo(w, 0f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path, color = barColor)

            // Đường viền mảnh chạy dọc mép hõm
            val strokePath = Path().apply {
                moveTo(0f, 0f)
                lineTo((cx - notchR - shoulder).coerceAtLeast(0f), 0f)
                cubicTo(
                    cx - notchR * 0.65f, 0f,
                    cx - notchR * 0.72f, depth,
                    cx, depth,
                )
                cubicTo(
                    cx + notchR * 0.72f, depth,
                    cx + notchR * 0.65f, 0f,
                    (cx + notchR + shoulder).coerceAtMost(w), 0f,
                )
                lineTo(w, 0f)
            }
            drawPath(
                strokePath,
                color = borderColor,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
        }

        // Quả cầu nổi chuyển sắc trượt theo tab đang chọn (.u041-bub)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val slotWidthPx = with(density) { (maxWidth / tabs.size).toPx() }
            val bubbleSizePx = with(density) { bubbleSize.toPx() }
            val bubbleX = (slotWidthPx * (animatedIndex + 0.5f) - bubbleSizePx / 2f).roundToInt()

            Box(
                modifier = Modifier
                    .offset { IntOffset(bubbleX, 0) }
                    .size(bubbleSize)
                    .shadow(8.dp, CircleShape, spotColor = ext.heroStart)
                    .clip(CircleShape)
                    .background(bubbleBrush),
            )
        }

        // Hàng nút tab (.u041-tabs)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(barHeight),
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == safeIndex
                val liftDp by animateFloatAsState(
                    targetValue = if (selected) -21f else 0f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 280f),
                    label = "u041_ic_lift_$index",
                )
                val labelAlpha by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.72f,
                    animationSpec = tween(220),
                    label = "u041_lab_$index",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(barHeight)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.label,
                        tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(24.dp)
                            .offset(y = liftDp.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.alpha(labelAlpha),
                    )
                }
            }
        }
    }
}
