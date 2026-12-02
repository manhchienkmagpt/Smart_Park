package vn.atbm.park.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton

@Composable
internal fun LoginRoute(onRegister: () -> Unit, onForgot: () -> Unit, warning: String?) {
    val viewModel: LoginViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LoginContent(uiState, viewModel, onRegister, onForgot, warning)
}

@Composable
fun LoginContent(
    uiState: LoginUiState,
    actions: LoginActions,
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    warning: String? = null,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            Icon(Icons.Filled.Attractions, contentDescription = null, Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text("Công viên ATBM", style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary)
            Text("Vui chơi an toàn — vé điện tử bảo mật", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            if (warning != null) ErrorBanner(warning)
            ParkTextField(uiState.email, actions::onEmailChange, "Email",
                keyboardType = KeyboardType.Email, modifier = Modifier.testTag("login_email"))
            ParkTextField(uiState.password, actions::onPasswordChange, "Mật khẩu", isPassword = true,
                modifier = Modifier.testTag("login_password"))
            ErrorBanner(uiState.error)
            PrimaryButton("Đăng nhập", actions::onSubmit, enabled = uiState.canSubmit,
                loading = uiState.isSubmitting, modifier = Modifier.testTag("login_submit"))
            TextButton(onClick = onForgot) { Text("Quên mật khẩu?") }
            TextButton(onClick = onRegister) { Text("Chưa có tài khoản? Đăng ký") }
        }
    }
}
