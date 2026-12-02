package vn.atbm.park.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import vn.atbm.park.core.designsystem.component.CollectEffects
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton

@Composable
private fun CollectAuthEffects(effects: Flow<AuthEffect>, onDone: (String) -> Unit) {
    CollectEffects(effects) { if (it is AuthEffect.Done) onDone(it.message) }
}

@Composable
internal fun RegisterRoute(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: RegisterViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    CollectAuthEffects(vm.effects, onDone)
    ParkScaffold("Tạo tài khoản", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ParkTextField(s.fullName, { v -> vm.update { copy(fullName = v.take(100)) } }, "Họ và tên")
            ParkTextField(s.email, { v -> vm.update { copy(email = v.take(254)) } }, "Email", keyboardType = KeyboardType.Email)
            ParkTextField(s.phone, { v -> vm.update { copy(phone = v.filter { it.isDigit() || it == '+' }.take(15)) } },
                "Số điện thoại (tuỳ chọn)", keyboardType = KeyboardType.Phone)
            ParkTextField(s.password, { v -> vm.update { copy(password = v) } }, "Mật khẩu", isPassword = true,
                error = s.passwordError, supportingText = "Tối thiểu 8 ký tự, không dùng mật khẩu phổ biến")
            ParkTextField(s.confirm, { v -> vm.update { copy(confirm = v) } }, "Nhập lại mật khẩu", isPassword = true,
                error = s.confirmError)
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
    ParkScaffold("Quên mật khẩu", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Nhập email đã đăng ký. Chúng tôi sẽ gửi mã OTP gồm 6 chữ số (hiệu lực 10 phút, dùng 1 lần).",
                style = MaterialTheme.typography.bodyMedium)
            ParkTextField(s.email, { v -> vm.update { copy(email = v.take(254)) } }, "Email",
                keyboardType = KeyboardType.Email, enabled = !s.otpSent)
            if (!s.otpSent) {
                ErrorBanner(s.error)
                PrimaryButton("Gửi mã OTP", vm::requestOtp, enabled = s.canRequest, loading = s.isSubmitting)
            } else {
                s.info?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
                ParkTextField(s.otp, { v -> vm.update { copy(otp = v.filter(Char::isDigit).take(6)) } }, "Mã OTP",
                    keyboardType = KeyboardType.NumberPassword)
                ParkTextField(s.newPassword, { v -> vm.update { copy(newPassword = v) } }, "Mật khẩu mới",
                    isPassword = true, error = s.passwordError)
                ErrorBanner(s.error)
                PrimaryButton("Đặt lại mật khẩu", vm::reset, enabled = s.canReset, loading = s.isSubmitting)
            }
        }
    }
}
