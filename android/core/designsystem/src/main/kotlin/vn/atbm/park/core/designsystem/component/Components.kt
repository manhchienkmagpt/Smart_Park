/* Lucian UX/UI Prompt #461 (Boarding pass), #298 (Tear-off discount coupon), #036 (Password strength meter)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Adapted to Android Jetpack Compose Material 3 with spring micro-interactions & holographic pass sheen.
 */
package vn.atbm.park.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.designsystem.theme.SemanticToneColors

/** Nút chính có độ nảy lò xo từ LucianLabs, chiều cao >= 52dp, hiển thị vòng xoay khi đang xử lý. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "primary_btn_scale",
    )

    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp, pressedElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .scale(scale),
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(20.dp),
                strokeWidth = 2.2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun ParkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    error: String? = null,
    supportingText: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    leadingIcon: ImageVector? = null,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        isError = error != null,
        supportingText = (error ?: supportingText)?.let { { Text(it) } },
        leadingIcon = leadingIcon?.let { icon ->
            { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
        },
        visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
            autoCorrectEnabled = !isPassword,
        ),
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (revealed) "Ẩn mật khẩu" else "Hiện mật khẩu",
                    )
                }
            }
        } else {
            null
        },
    )
}

@Composable
fun ErrorBanner(message: String?, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val tone = ParkTheme.colors.danger
    AnimatedVisibility(visible = message != null, modifier = modifier.lucianShake(message)) {
        Surface(
            color = tone.container,
            border = BorderStroke(1.dp, tone.border),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = tone.content, modifier = Modifier.size(20.dp))
                Text(
                    message.orEmpty(),
                    color = tone.content,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                if (onRetry != null) {
                    TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Thử lại", color = tone.content, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().semantics { contentDescription = "Đang tải" }, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(strokeWidth = 3.dp)
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

enum class ChipTone { Success, Warning, Danger, Info, Neutral }

@Composable
fun ChipTone.resolveColors(): SemanticToneColors = when (this) {
    ChipTone.Success -> ParkTheme.colors.success
    ChipTone.Warning -> ParkTheme.colors.warning
    ChipTone.Danger -> ParkTheme.colors.danger
    ChipTone.Info -> ParkTheme.colors.info
    ChipTone.Neutral -> ParkTheme.colors.neutral
}

@Composable
fun StatusChip(text: String, tone: ChipTone, modifier: Modifier = Modifier) {
    val palette = tone.resolveColors()
    Surface(
        color = palette.container,
        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Text(
            text = text,
            color = palette.content,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}

/** Biểu tượng nằm trong khung nền bo góc theo quy chuẩn icon sizing của ui-ux-pro-max. */
@Composable
fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(iconSize))
        }
    }
}

/** Thẻ chỉ số tổng quan cho Trang chủ, Quản lý & Điều phối hàng chờ. */
@Composable
fun StatMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: ChipTone = ChipTone.Info,
) {
    val palette = tone.resolveColors()
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) {
                IconBadge(
                    icon = icon,
                    containerColor = palette.container,
                    contentColor = palette.content,
                    size = 38.dp,
                    iconSize = 20.dp,
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Thẻ khối nội dung có độ nảy lò xo nhẹ khi chạm và viền mảnh phân tách rõ bề mặt ở cả Light & Dark mode. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(contentPadding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    val colors = CardDefaults.cardColors(containerColor = containerColor)
    val border = if (containerColor == MaterialTheme.colorScheme.surface) BorderStroke(1.dp, borderColor) else null
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.975f else 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "card_press_scale",
        )
        Card(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier = modifier.fillMaxWidth().scale(scale),
            shape = MaterialTheme.shapes.medium,
            colors = colors,
            border = border,
            content = inner,
        )
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = colors,
            border = border,
            content = inner,
        )
    }
}

/** Thẻ Hero chuyển sắc 3 dải màu đặc trưng của LucianLabs (--ux-grad). */
@Composable
fun HeroBannerCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ext = ParkTheme.colors
    val brush = Brush.linearGradient(listOf(ext.heroStart, ext.heroMid, ext.heroEnd))
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(brush)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/**
 * Hình dáng vé sự kiện có rãnh khuyết bán nguyệt hai bên tại đường xé cuống vé +
 * hiệu ứng nghiêng 3D & dải ánh sắc holographic lướt qua khi chạm (Lucian #461 Boarding pass).
 */
private fun ticketCutoutShape(cornerRadiusPx: Float, notchRadiusPx: Float, notchYFraction: Float): Shape =
    GenericShape { size, _ ->
        val w = size.width
        val h = size.height
        val r = cornerRadiusPx.coerceAtMost(minOf(w, h) / 4f)
        val nr = notchRadiusPx.coerceAtMost(h / 6f)
        val ny = (h * notchYFraction).coerceIn(r + nr + 4f, h - r - nr - 4f)

        moveTo(r, 0f)
        lineTo(w - r, 0f)
        arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
        lineTo(w, ny - nr)
        arcTo(Rect(w - nr, ny - nr, w + nr, ny + nr), -90f, -180f, false)
        lineTo(w, h - r)
        arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
        lineTo(r, h)
        arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
        lineTo(0f, ny + nr)
        arcTo(Rect(-nr, ny - nr, nr, ny + nr), 90f, -180f, false)
        lineTo(0f, r)
        arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
        close()
    }

@Composable
fun TicketPassCard(
    modifier: Modifier = Modifier,
    accentStripeColor: Color = MaterialTheme.colorScheme.primary,
    upperContent: @Composable ColumnScope.() -> Unit,
    stubContent: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val cornerPx = with(density) { 20.dp.toPx() }
    val notchPx = with(density) { 10.dp.toPx() }
    val shape = ticketCutoutShape(cornerPx, notchPx, 0.64f)
    val dashColor = MaterialTheme.colorScheme.outline

    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var targetNx by remember { mutableFloatStateOf(0f) }
    var targetNy by remember { mutableFloatStateOf(0f) }
    var touching by remember { mutableStateOf(false) }

    val nx by animateFloatAsState(
        targetValue = targetNx,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "u461_nx",
    )
    val ny by animateFloatAsState(
        targetValue = targetNy,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "u461_ny",
    )
    val sheenAlpha by animateFloatAsState(
        targetValue = if (touching) 1f else 0.35f,
        animationSpec = tween(320),
        label = "u461_sheen",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { cardSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active != null && cardSize.width > 0 && cardSize.height > 0) {
                            touching = true
                            targetNx = ((active.position.x / cardSize.width) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
                            targetNy = ((active.position.y / cardSize.height) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
                        } else {
                            touching = false
                            targetNx = 0f
                            targetNy = 0f
                            break
                        }
                    }
                }
            }
            .graphicsLayer {
                rotationX = -ny * 4.5f
                rotationY = nx * 5.5f
                cameraDistance = 14f * this.density
            },
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    // Dải ánh sắc holographic lướt chéo từ Lucian #461 (.u461-sh)
                    val shift = nx * size.width * 0.4f
                    val sheenBrush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFFFF96E1).copy(alpha = 0.14f * sheenAlpha),
                            Color(0xFF96C8FF).copy(alpha = 0.18f * sheenAlpha),
                            Color(0xFF96F5D7).copy(alpha = 0.14f * sheenAlpha),
                            Color.Transparent,
                        ),
                        start = Offset(size.width * 0.15f + shift, 0f),
                        end = Offset(size.width * 0.85f + shift, size.height),
                    )
                    drawRect(brush = sheenBrush)
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(accentStripeColor),
            )
            Column(
                Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                content = upperContent,
            )
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(2.dp),
            ) {
                drawLine(
                    color = dashColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = stubContent,
            )
        }
    }
}

/**
 * Thanh đo độ mạnh mật khẩu 4 vạch gọn nhẹ — chuyển thể từ Lucian UX/UI Prompt #036 (Password strength meter).
 */
@Composable
fun PasswordStrengthMeter(
    password: String,
    modifier: Modifier = Modifier,
) {
    if (password.isEmpty()) return

    val hasMinLen = password.length >= 8
    val hasStrongLen = password.length >= 12
    val hasMixedCase = password.any { it.isUpperCase() } && password.any { it.isLowerCase() }
    val hasDigitOrSymbol = password.any { it.isDigit() || !it.isLetterOrDigit() }

    val score = listOf(hasMinLen, hasMixedCase, hasDigitOrSymbol, hasStrongLen).count { it }.coerceAtLeast(1)
    val (levelLabel, tone) = when (score) {
        1 -> "Yếu" to ChipTone.Danger
        2 -> "Trung bình" to ChipTone.Warning
        3 -> "Khá" to ChipTone.Info
        else -> "Mạnh" to ChipTone.Success
    }
    val activeColor by animateColorAsState(
        targetValue = tone.resolveColors().content,
        animationSpec = tween(300),
        label = "strength_color",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            repeat(4) { index ->
                val filled by animateFloatAsState(
                    targetValue = if (index < score) 1f else 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "bar_$index",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(filled)
                            .background(activeColor),
                    )
                }
            }
        }
        Text(levelLabel, style = MaterialTheme.typography.labelMedium, color = activeColor)
    }
}
