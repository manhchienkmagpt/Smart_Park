/* Lucian UX/UI Prompt #435 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#435
 * Element: Toast notifications (spring entrance, self-drawing check icon, countdown time bar,
 * 3-card deck stacking, horizontal swipe-to-dismiss, action/undo pill, and × close button).
 */
package vn.atbm.park.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.atbm.park.core.designsystem.theme.ParkTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Custom [SnackbarVisuals] cho phép truyền sắc thái thông báo ([tone]), nút hành động ([actionLabel]),
 * hoặc chế độ hoàn tác tại chỗ ([undoneMessage]) theo mẫu Lucian #435.
 */
class LucianToastVisuals(
    override val message: String,
    val tone: ChipTone = ChipTone.Success,
    override val actionLabel: String? = null,
    val undoneMessage: String? = null,
    val onAction: (() -> Unit)? = null,
    override val withDismissAction: Boolean = true,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
) : SnackbarVisuals

suspend fun SnackbarHostState.showLucianToast(
    message: String,
    tone: ChipTone = ChipTone.Success,
    actionLabel: String? = null,
    undoneMessage: String? = null,
    duration: SnackbarDuration = SnackbarDuration.Short,
    onAction: (() -> Unit)? = null,
): SnackbarResult = showSnackbar(
    LucianToastVisuals(
        message = message,
        tone = tone,
        actionLabel = actionLabel,
        undoneMessage = undoneMessage,
        onAction = onAction,
        duration = duration,
    ),
)

private class ToastDeckItem(
    val id: Long,
    val message: String,
    val tone: ChipTone,
    val actionLabel: String?,
    val undoneMessage: String?,
    val totalDurationMs: Long,
    val onAction: (() -> Unit)?,
    val backingSnackbar: SnackbarData?,
) {
    var isUndone by mutableStateOf(false)
    var isClosing by mutableStateOf(false)
    var swipeDir by mutableStateOf(0) // -1 left, +1 right, 0 normal fade/drop
    var resetClockNonce by mutableLongStateOf(0L)
    var activeDurationMs by mutableLongStateOf(totalDurationMs)
}

/**
 * Bộ hiển thị thông báo dạng pop-up chuyển thể nguyên bản từ Lucian UX/UI Prompt #435:
 * - Nảy lên từ cạnh dưới theo vật lý lò xo, xếp chồng tối đa 3 thẻ như bộ bài (chạm vào xòe ra và tạm dừng đếm ngược).
 * - Vòng tròn trạng thái nảy lên và tự vẽ nét dấu tích (stroke draw), kèm thanh thời gian mảnh chạy dọc đáy thẻ.
 * - Hỗ trợ nút hành động / hoàn tác dạng viên thuốc (.u435-un), nút đóng × (.u435-x) và vuốt ngang để gạt bỏ.
 */
@Composable
fun LucianToastHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val deck = remember { mutableStateListOf<ToastDeckItem>() }
    var nextId by remember { mutableLongStateOf(1L) }
    var expanded by remember { mutableStateOf(false) }
    var draggingCount by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    val currentData = hostState.currentSnackbarData
    LaunchedEffect(currentData) {
        val data = currentData ?: return@LaunchedEffect
        val visuals = data.visuals
        val lucian = visuals as? LucianToastVisuals
        val lifeMs = when (visuals.duration) {
            SnackbarDuration.Short -> 4500L
            SnackbarDuration.Long -> 6800L
            SnackbarDuration.Indefinite -> 12_000L
        }
        val needsBlockingResult = visuals.actionLabel != null && lucian?.onAction == null

        val item = ToastDeckItem(
            id = nextId++,
            message = visuals.message,
            tone = lucian?.tone ?: ChipTone.Success,
            actionLabel = visuals.actionLabel,
            undoneMessage = lucian?.undoneMessage,
            totalDurationMs = lifeMs,
            onAction = lucian?.onAction,
            backingSnackbar = if (needsBlockingResult) data else null,
        )
        deck.add(item)

        // Giải phóng hàng đợi ngay nếu không cần chờ SnackbarResult.ActionPerformed để các thông báo chồng lên nhau như #435
        if (!needsBlockingResult) {
            data.dismiss()
        }

        // Giới hạn tối đa 3 thẻ đang mở (.u435 MAX = 3)
        val live = deck.filter { !it.isClosing }
        if (live.size > 3) {
            val oldest = live.first()
            oldest.isClosing = true
            oldest.backingSnackbar?.dismiss()
            scope.launch {
                delay(260)
                deck.remove(oldest)
            }
        }
    }

    LaunchedEffect(deck.size) {
        if (deck.size <= 1) expanded = false
    }

    if (deck.isEmpty()) return

    val liveItems = deck.filter { !it.isClosing }
    val liveCount = liveItems.size.coerceAtLeast(1)
    val boxHeight by animateDpAsState(
        targetValue = if (expanded && liveCount > 1) (liveCount * 56 + (liveCount - 1) * 8 + 16).dp else 82.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 280f),
        label = "u435_rg_h",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(boxHeight),
        contentAlignment = Alignment.BottomCenter,
    ) {
        deck.forEach { item ->
            key(item.id) {
                val liveIdx = liveItems.indexOf(item)
                val depthFromFront = if (liveIdx >= 0) (liveItems.size - 1 - liveIdx) else 0
                val stackOffsetY by animateDpAsState(
                    targetValue = if (expanded) (-depthFromFront * 64).dp else (-depthFromFront * 11).dp,
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 280f),
                    label = "u435_stack_y",
                )
                val stackScale by animateFloatAsState(
                    targetValue = if (expanded) 1f else (1f - depthFromFront * 0.055f).coerceAtLeast(0.84f),
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 280f),
                    label = "u435_stack_s",
                )
                val isBackHidden = !expanded && depthFromFront > 0 && !item.isClosing

                LucianToastCard(
                    item = item,
                    stackOffsetY = stackOffsetY,
                    stackScale = stackScale,
                    isBackCard = isBackHidden,
                    zOrder = (20 - depthFromFront).toFloat(),
                    globalPaused = expanded || draggingCount > 0,
                    onTapCard = {
                        if (liveItems.size > 1) expanded = !expanded
                    },
                    onDragStateChange = { dragging ->
                        draggingCount = (draggingCount + if (dragging) 1 else -1).coerceAtLeast(0)
                    },
                    onRequestDismiss = { dir ->
                        if (!item.isClosing) {
                            item.swipeDir = dir
                            item.isClosing = true
                            item.backingSnackbar?.dismiss()
                            scope.launch {
                                delay(if (dir != 0) 240L else 250L)
                                deck.remove(item)
                            }
                        }
                    },
                    onActionClick = {
                        item.onAction?.invoke()
                        if (item.undoneMessage != null && !item.isUndone) {
                            item.isUndone = true
                            item.activeDurationMs = 2000L
                            item.resetClockNonce++
                        } else {
                            item.backingSnackbar?.performAction()
                            if (!item.isClosing) {
                                item.isClosing = true
                                scope.launch {
                                    delay(220L)
                                    deck.remove(item)
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun LucianToastCard(
    item: ToastDeckItem,
    stackOffsetY: androidx.compose.ui.unit.Dp,
    stackScale: Float,
    isBackCard: Boolean,
    zOrder: Float,
    globalPaused: Boolean,
    onTapCard: () -> Unit,
    onDragStateChange: (Boolean) -> Unit,
    onRequestDismiss: (Int) -> Unit,
    onActionClick: () -> Unit,
) {
    val density = LocalDensity.current
    val isDark = ParkTheme.controller.isDark
    val ext = ParkTheme.colors

    // Chuyển động nảy vào từ cạnh dưới (.u435-t.is-in: --y:84px, --s:.9, --o:0)
    val enterProgress = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }
    val iconPop = remember { Animatable(0.3f) }
    val checkDraw = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 280f),
            )
        }
        launch {
            delay(70)
            iconPop.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.50f, stiffness = 340f),
            )
        }
        launch {
            delay(160)
            checkDraw.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 380),
            )
        }
    }

    LaunchedEffect(item.isClosing) {
        if (item.isClosing) {
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 230),
            )
        }
    }

    var dragX by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val cardInteraction = remember { MutableInteractionSource() }
    val isPressed by cardInteraction.collectIsPressedAsState()

    val animDragX by animateFloatAsState(
        targetValue = dragX,
        animationSpec = if (isDragging) spring(stiffness = Spring.StiffnessHigh)
        else spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "u435_dx",
    )

    // Đồng hồ đếm ngược thanh tiến độ (.u435-pb), tạm dừng khi người dùng giữ/kéo hoặc xòe chồng thẻ
    var progress by remember { mutableFloatStateOf(1f) }
    val paused = globalPaused || isPressed || isDragging

    LaunchedEffect(item.resetClockNonce, item.isClosing) {
        if (item.isClosing) return@LaunchedEffect
        val totalMs = item.activeDurationMs.coerceAtLeast(200L)
        val stepMs = 32L
        var elapsedMs = 0L
        progress = 1f
        while (elapsedMs < totalMs && !item.isClosing) {
            delay(stepMs)
            if (!paused) {
                elapsedMs += stepMs
                progress = (1f - elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            }
        }
        if (!item.isClosing) {
            onRequestDismiss(0)
        }
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (isBackCard) 0f else 1f,
        animationSpec = tween(200),
        label = "u435_back_alpha",
    )

    val accentColor = when {
        item.isUndone -> MaterialTheme.colorScheme.onSurfaceVariant
        item.tone == ChipTone.Success -> ext.lucianMint
        item.tone == ChipTone.Danger -> ext.danger.content
        item.tone == ChipTone.Warning -> ext.warning.content
        else -> MaterialTheme.colorScheme.primary
    }

    // Màu nền thẻ nổi bật giống mẫu #435 ở cả giao diện Sáng & Tối
    val surfaceBg = if (isDark) Color(0xFF1A2033) else MaterialTheme.colorScheme.surface
    val borderCol = if (isDark) Color.White.copy(alpha = 0.11f) else MaterialTheme.colorScheme.outlineVariant
    val pillBg = if (isDark) Color(0xFF283048) else MaterialTheme.colorScheme.surfaceVariant

    val enterOffsetPx = with(density) { ((1f - enterProgress.value) * 68f).dp.toPx() }
    val exitT = exitProgress.value
    val swipeDismissPx = with(density) { 360.dp.toPx() }
    val dropDismissPx = with(density) { 16.dp.toPx() }

    val totalTranslationX = if (item.isClosing && item.swipeDir != 0) {
        animDragX + item.swipeDir * swipeDismissPx * exitT
    } else {
        animDragX
    }
    val totalTranslationY = with(density) { stackOffsetY.toPx() } + enterOffsetPx +
        if (item.isClosing && item.swipeDir == 0) dropDismissPx * exitT else 0f

    val dragFade = (1f - abs(animDragX) / with(density) { 320.dp.toPx() }).coerceIn(0.35f, 1f)
    val cardAlpha = enterProgress.value.coerceIn(0f, 1f) * (1f - exitT) * dragFade
    val cardScale = stackScale * (0.90f + 0.10f * enterProgress.value) *
        if (item.isClosing && item.swipeDir == 0) (1f - 0.06f * exitT) else 1f
    val cardRotation = if (item.isClosing && item.swipeDir != 0) {
        item.swipeDir * 6f * exitT
    } else {
        (animDragX / with(density) { 56.dp.toPx() }).coerceIn(-5f, 5f)
    }

    val dismissThresholdPx = with(density) { 80.dp.toPx() }

    Surface(
        modifier = Modifier
            .zIndex(zOrder)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .offset { IntOffset(totalTranslationX.roundToInt(), totalTranslationY.roundToInt()) }
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
                alpha = cardAlpha
                rotationZ = cardRotation
            }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .pointerInput(item.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        onDragStateChange(true)
                    },
                    onDragEnd = {
                        isDragging = false
                        onDragStateChange(false)
                        if (abs(dragX) > dismissThresholdPx) {
                            onRequestDismiss(if (dragX > 0f) 1 else -1)
                        } else {
                            dragX = 0f
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        onDragStateChange(false)
                        dragX = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount
                    },
                )
            }
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = onTapCard,
            ),
        shape = RoundedCornerShape(16.dp),
        color = surfaceBg,
        border = BorderStroke(1.dp, borderCol),
        shadowElevation = 10.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(contentAlpha)
                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                // Vòng tròn biểu tượng tự vẽ nét (.u435-ic)
                LucianToastStatusIcon(
                    tone = item.tone,
                    isUndone = item.isUndone,
                    accentColor = accentColor,
                    pillBg = pillBg,
                    popScale = iconPop.value,
                    drawProgress = checkDraw.value,
                )

                // Nội dung thông báo (.u435-tx)
                val displayText = if (item.isUndone && item.undoneMessage != null) item.undoneMessage else item.message
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                // Nút hành động / Hoàn tác dạng viên thuốc (.u435-un)
                if (item.actionLabel != null && !item.isUndone) {
                    val actionInteraction = remember { MutableInteractionSource() }
                    val actionPressed by actionInteraction.collectIsPressedAsState()
                    val actionScale by animateFloatAsState(
                        targetValue = if (actionPressed) 0.93f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "u435_act_s",
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .scale(actionScale)
                            .clickable(
                                interactionSource = actionInteraction,
                                indication = null,
                                onClick = onActionClick,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(pillBg)
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = item.actionLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                // Nút đóng × (.u435-x)
                val closeInteraction = remember { MutableInteractionSource() }
                val closePressed by closeInteraction.collectIsPressedAsState()
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (closePressed) pillBg else Color.Transparent)
                        .semantics { contentDescription = "Đóng thông báo" }
                        .clickable(
                            interactionSource = closeInteraction,
                            indication = null,
                            onClick = { onRequestDismiss(0) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val xColor = if (closePressed) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant
                    Canvas(Modifier.size(11.dp)) {
                        val s = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(xColor, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = s.width, cap = s.cap)
                        drawLine(xColor, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = s.width, cap = s.cap)
                    }
                }
            }

            // Thanh thời gian mảnh chạy dọc đáy thẻ (.u435-pb)
            if (!isBackCard) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(accentColor.copy(alpha = 0.80f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun LucianToastStatusIcon(
    tone: ChipTone,
    isUndone: Boolean,
    accentColor: Color,
    pillBg: Color,
    popScale: Float,
    drawProgress: Float,
) {
    val isDark = ParkTheme.controller.isDark
    val bg = if (isUndone) pillBg else accentColor
    val fg = when {
        isUndone -> MaterialTheme.colorScheme.onSurfaceVariant
        isDark && tone == ChipTone.Success -> Color(0xFF0B1726)
        else -> Color.White
    }

    Box(
        modifier = Modifier
            .size(22.dp)
            .scale(popScale)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(13.dp)) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            when {
                isUndone -> {
                    // Mũi tên hoàn tác (.u435-ic .bk)
                    val arrow = Path().apply {
                        moveTo(w * 0.38f, h * 0.58f)
                        lineTo(w * 0.18f, h * 0.38f)
                        lineTo(w * 0.38f, h * 0.18f)
                        moveTo(w * 0.20f, h * 0.38f)
                        lineTo(w * 0.62f, h * 0.38f)
                        cubicTo(w * 0.88f, h * 0.38f, w * 0.88f, h * 0.82f, w * 0.62f, h * 0.82f)
                        lineTo(w * 0.45f, h * 0.82f)
                    }
                    drawPath(arrow, color = fg, style = stroke)
                }

                tone == ChipTone.Danger -> {
                    drawLine(fg, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), stroke.width, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), stroke.width, StrokeCap.Round)
                }

                tone == ChipTone.Warning -> {
                    drawLine(fg, Offset(w * 0.5f, h * 0.20f), Offset(w * 0.5f, h * 0.56f), stroke.width, StrokeCap.Round)
                    drawCircle(fg, radius = 1.3.dp.toPx(), center = Offset(w * 0.5f, h * 0.78f))
                }

                else -> {
                    // Nét vẽ dấu tích động (.u435-ic .ok path: m6 12.5 4 4 8-9 trên hệ toạ độ 24x24)
                    val fullCheck = Path().apply {
                        moveTo(w * (6f / 24f), h * (12.5f / 24f))
                        lineTo(w * (10f / 24f), h * (16.5f / 24f))
                        lineTo(w * (18f / 24f), h * (7.5f / 24f))
                    }
                    val measure = PathMeasure().apply { setPath(fullCheck, false) }
                    val segment = Path()
                    measure.getSegment(0f, measure.length * drawProgress.coerceIn(0f, 1f), segment, true)
                    drawPath(segment, color = fg, style = stroke)
                }
            }
        }
    }
}
