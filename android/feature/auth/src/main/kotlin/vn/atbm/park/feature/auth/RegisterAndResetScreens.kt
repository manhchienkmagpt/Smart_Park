/* Lucian UX/UI Prompt #406 (Verification code), #480 (PIN keypad), #036 (Password strength meter)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Minimal, self-explanatory registration and password recovery flows for Smart Park.
 */
package vn.atbm.park.feature.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import vn.atbm.park.core.designsystem.component.CollectEffects
import vn.atbm.park.core.designsystem.component.DayNightThemeToggle
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.LucianPinKeypad
import vn.atbm.park.core.designsystem.component.LucianVerificationBoxes
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PasswordStrengthMeter
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard

@Composable
private fun CollectAuthEffects(effects: Flow<AuthEffect>, onDone: (String) -> Unit) {
    CollectEffects(effects) { if (it is AuthEffect.Done) onDone(it.message) }
}

@Composable
internal fun RegisterRoute(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: RegisterViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    CollectAuthEffects(vm.effects, onDone)
    ParkScaffold(
        title = "Tạo tài khoản",
        onBack = onBack,
        actions = {
            DayNightThemeToggle(modifier = Modifier.padding(end = 12.dp), width = 72.dp, height = 32.dp)
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                ParkTextField(
                    value = s.fullName,
                    onValueChange = { v -> vm.update { copy(fullName = v.take(100)) } },
                    label = "Họ và tên",
                    leadingIcon = Icons.Filled.Person,
                )
                ParkTextField(
                    value = s.email,
                    onValueChange = { v -> vm.update { copy(email = v.take(254)) } },
                    label = "Email",
                    keyboardType = KeyboardType.Email,
                    leadingIcon = Icons.Filled.Email,
                )
                ParkTextField(
                    value = s.phone,
                    onValueChange = { v -> vm.update { copy(phone = v.filter { it.isDigit() || it == '+' }.take(15)) } },
                    label = "Số điện thoại (tuỳ chọn)",
                    keyboardType = KeyboardType.Phone,
                    leadingIcon = Icons.Filled.Phone,
                )
                ParkTextField(
                    value = s.password,
                    onValueChange = { v -> vm.update { copy(password = v) } },
                    label = "Mật khẩu",
                    isPassword = true,
                    leadingIcon = Icons.Filled.Lock,
                    error = s.passwordError,
                )
                PasswordStrengthMeter(password = s.password)
                ParkTextField(
                    value = s.confirm,
                    onValueChange = { v -> vm.update { copy(confirm = v) } },
                    label = "Nhập lại mật khẩu",
                    isPassword = true,
                    leadingIcon = Icons.Filled.Lock,
                    error = s.confirmError,
                )
            }

            ErrorBanner(s.error)
            PrimaryButton("Đăng ký", vm::submit, enabled = s.canSubmit, loading = s.isSubmitting)
        }
    }
}

@Composable
internal fun ForgotPasswordRoute(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: ResetPasswordViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()

    CollectAuthEffects(vm.effects, onDone)
    val title = when (s.step) {
        ResetStep.EMAIL -> "Quên mật khẩu"
        ResetStep.VERIFY_CODE -> "Nhập mã xác thực"
        ResetStep.NEW_PASSWORD -> "Đặt mật khẩu mới"
    }

    ParkScaffold(
        title = title,
        onBack = onBack,
        actions = {
            DayNightThemeToggle(modifier = Modifier.padding(end = 12.dp), width = 72.dp, height = 32.dp)
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AnimatedContent(
                targetState = s.step,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    (slideInHorizontally { if (forward) it / 3 else -it / 3 } + fadeIn()).togetherWith(
                        slideOutHorizontally { if (forward) -it / 3 else it / 3 } + fadeOut(),
                    )
                },
                label = "reset_step_transition",
            ) { currentStep ->
                when (currentStep) {
                    ResetStep.EMAIL -> {
                        SectionCard {
                            ParkTextField(
                                value = s.email,
                                onValueChange = { v -> vm.update { copy(email = v.take(254)) } },
                                label = "Email",
                                keyboardType = KeyboardType.Email,
                                leadingIcon = Icons.Filled.Email,
                            )

                            ErrorBanner(s.error)
                            PrimaryButton("Gửi mã", vm::requestOtp, enabled = s.canRequest, loading = s.isSubmitting)
                        }
                    }

                    ResetStep.VERIFY_CODE -> {
                        SectionCard {
                            Text(
                                text = s.email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            val shakeKey = s.shakeNonce.takeIf { it > 0 }

                            LucianVerificationBoxes(
                                code = s.otp,
                                isError = s.error != null,
                                errorTrigger = shakeKey,
                            )

                            ErrorBanner(s.error)

                            LucianPinKeypad(
                                code = s.otp,
                                onCodeChange = vm::onOtpChange,
                                enabled = !s.isSubmitting,
                            )

                            PrimaryButton(
                                text = "Xác nhận",
                                onClick = vm::verifyOtp,
                                enabled = s.canVerify,
                                loading = s.isSubmitting,
                            )

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(
                                    onClick = vm::editEmail,
                                    enabled = !s.isSubmitting,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("Đổi email") }
                                TextButton(
                                    onClick = vm::requestOtp,
                                    enabled = !s.isSubmitting,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("Gửi lại mã", fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }

                    ResetStep.NEW_PASSWORD -> {
                        SectionCard {
                            ParkTextField(
                                value = s.newPassword,
                                onValueChange = { v -> vm.update { copy(newPassword = v) } },
                                label = "Mật khẩu mới",
                                isPassword = true,
                                leadingIcon = Icons.Filled.Lock,
                                error = s.passwordError,
                            )
                            PasswordStrengthMeter(password = s.newPassword)

                            ParkTextField(
                                value = s.confirmPassword,
                                onValueChange = { v -> vm.update { copy(confirmPassword = v) } },
                                label = "Nhập lại mật khẩu mới",
                                isPassword = true,
                                leadingIcon = Icons.Filled.Lock,
                                error = s.confirmError,
                            )

                            ErrorBanner(s.error)
                            PrimaryButton("Lưu mật khẩu", vm::reset, enabled = s.canReset, loading = s.isSubmitting)
                        }
                    }
                }
            }
        }
    }
}
