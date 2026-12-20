/* Lucian UX/UI Prompt #062 (Sign-in card feedback) & #447 (Day–night dark mode toggle)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#062
 * Ported to Jetpack Compose: blinking eye reveal, error head-shake, and morphing circular loading button.
 */
package vn.atbm.park.feature.auth

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.designsystem.component.DayNightThemeToggle
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.SmartParkLogoBadge
import vn.atbm.park.core.designsystem.component.SmartParkWordmark
import vn.atbm.park.core.designsystem.component.lucianShake
import vn.atbm.park.core.designsystem.theme.ParkTheme

@Composable
internal fun LoginRoute(
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    warning: String?,
    onMessage: (String) -> Unit = {},
) {
    val viewModel: LoginViewModel = hiltViewModel()
    val serverViewModel: ServerConnectViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentServerUrl by serverViewModel.currentUrl.collectAsStateWithLifecycle()
    var showServerDialog by rememberSaveable { mutableStateOf(false) }

    LoginContent(
        uiState = uiState,
        actions = viewModel,
        onRegister = onRegister,
        onForgot = onForgot,
        warning = warning,
        serverUrl = currentServerUrl,
        onOpenServerConnect = { showServerDialog = true },
    )

    if (showServerDialog) {
        ServerConnectDialog(
            onDismiss = { showServerDialog = false },
            onConnected = { url ->
                showServerDialog = false
                onMessage("Đã kết nối máy chủ ${formatServerHost(url)}")
            },
            viewModel = serverViewModel,
        )
    }
}

@Composable
fun LoginContent(
    uiState: LoginUiState,
    actions: LoginActions,
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    warning: String? = null,
    modifier: Modifier = Modifier,
    serverUrl: String? = null,
    onOpenServerConnect: (() -> Unit)? = null,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Hàng trên cùng: Cụm logo & chữ Smart Park chính thức + Nút gạt bầu trời Ngày/Đêm (#447)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmartParkWordmark(markSize = 30.dp)
                DayNightThemeToggle()
            }

            if (warning != null) ErrorBanner(warning)

            // Thẻ đăng nhập phản hồi chuyển động từ Lucian #062 (Sign-in card feedback)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .lucianShake(uiState.error),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 6.dp,
            ) {
                Column(
                    Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    SmartParkLogoBadge(size = 56.dp, cornerRadius = 16.dp)

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Chào mừng trở lại",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            "Đăng nhập vào tài khoản Smart Park của bạn",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    LucianCardField(
                        label = "Email",
                        value = uiState.email,
                        onValueChange = actions::onEmailChange,
                        placeholder = "ban@email.com",
                        keyboardType = KeyboardType.Email,
                        isError = false,
                        testTag = "login_email",
                    )

                    LucianCardField(
                        label = "Mật khẩu",
                        value = uiState.password,
                        onValueChange = actions::onPasswordChange,
                        placeholder = "Nhập mật khẩu của bạn",
                        isPassword = true,
                        isError = uiState.error != null,
                        testTag = "login_password",
                    )

                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        TextButton(
                            onClick = onForgot,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "Quên mật khẩu?",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    ErrorBanner(uiState.error)

                    // Nút Đăng nhập thu gọn thành vòng tròn xoay khi đang xử lý (.u062-go)
                    LucianMorphSubmitButton(
                        text = "Đăng nhập",
                        enabled = uiState.canSubmit,
                        loading = uiState.isSubmitting,
                        onClick = actions::onSubmit,
                        modifier = Modifier.testTag("login_submit"),
                    )
                }
            }

            OutlinedButton(
                onClick = onRegister,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text("Chưa có tài khoản? Đăng ký", style = MaterialTheme.typography.labelLarge)
            }

            if (serverUrl != null && onOpenServerConnect != null) {
                ServerStatusPill(
                    currentUrl = serverUrl,
                    onClick = onOpenServerConnect,
                )
            }
        }
    }
}

@Composable
private fun LucianCardField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    isError: Boolean = false,
    testTag: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var revealed by rememberSaveable { mutableStateOf(false) }

    val bgColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
            focused -> MaterialTheme.colorScheme.surface
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        },
        animationSpec = tween(220),
        label = "u062_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            focused -> MaterialTheme.colorScheme.primary
            else -> Color.Transparent
        },
        animationSpec = tween(220),
        label = "u062_border",
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (focused && !isError) {
                        Modifier.border(
                            3.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            RoundedCornerShape(18.dp),
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(if (focused && !isError) 2.dp else 0.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(bgColor)
                .border(1.5.dp, borderColor, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 16.dp, end = if (isPassword) 4.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
                            autoCorrectEnabled = !isPassword,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
                    )
                }
                if (isPassword) {
                    BlinkingEyeButton(
                        revealed = revealed,
                        onToggle = { revealed = !revealed },
                    )
                }
            }
        }
    }
}

/** Con mắt nháy mí từ Lucian #062 (.u062-eye: mí mắt mở ra theo lò xo và gạch chéo rút dần). */
@Composable
private fun BlinkingEyeButton(revealed: Boolean, onToggle: () -> Unit) {
    val lidScaleY by animateFloatAsState(
        targetValue = if (revealed) 1f else 0.52f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "u062_lid",
    )
    val slashProgress by animateFloatAsState(
        targetValue = if (revealed) 0f else 1f,
        animationSpec = tween(260),
        label = "u062_slash",
    )
    val tint = if (revealed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    IconButton(onClick = onToggle, modifier = Modifier.size(44.dp)) {
        Canvas(Modifier.size(22.dp)) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            scale(scaleX = 1f, scaleY = lidScaleY, pivot = Offset(w / 2f, h / 2f)) {
                val eyePath = Path().apply {
                    moveTo(w * 0.1f, h * 0.5f)
                    quadraticTo(w * 0.5f, h * 0.12f, w * 0.9f, h * 0.5f)
                    quadraticTo(w * 0.5f, h * 0.88f, w * 0.1f, h * 0.5f)
                    close()
                }
                drawPath(eyePath, color = tint, style = stroke)
                drawCircle(color = tint, radius = w * 0.13f, center = Offset(w / 2f, h / 2f), style = stroke)
            }
            if (slashProgress > 0.02f) {
                val start = Offset(w * 0.18f, h * 0.18f)
                val end = Offset(
                    w * (0.18f + 0.64f * slashProgress),
                    h * (0.18f + 0.64f * slashProgress),
                )
                drawLine(color = tint, start = start, end = end, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/** Nút bấm thu gọn thành hình tròn xoay mượt mà khi đang gửi (.u062-go). */
@Composable
private fun LucianMorphSubmitButton(
    text: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "u062_btn_scale",
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val targetWidth by animateDpAsState(
            targetValue = if (loading) 54.dp else maxWidth,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
            label = "u062_btn_w",
        )
        val cornerRadius by animateDpAsState(
            targetValue = if (loading) 27.dp else 17.dp,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
            label = "u062_btn_r",
        )

        Button(
            onClick = onClick,
            enabled = enabled && !loading,
            interactionSource = interactionSource,
            shape = RoundedCornerShape(cornerRadius),
            contentPadding = PaddingValues(0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.onSurface,
                contentColor = MaterialTheme.colorScheme.surface,
                disabledContainerColor = if (loading) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                disabledContentColor = if (loading) MaterialTheme.colorScheme.surface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            ),
            modifier = modifier
                .width(targetWidth)
                .height(54.dp)
                .scale(pressScale),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.4.dp,
                    color = MaterialTheme.colorScheme.surface,
                )
            } else {
                Text(text, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
