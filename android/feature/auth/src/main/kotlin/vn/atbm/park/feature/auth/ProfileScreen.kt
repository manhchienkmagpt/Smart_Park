package vn.atbm.park.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionRepository
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import javax.inject.Inject

data class ProfileUiState(
    val email: String = "",
    val role: String = "",
    val fullName: String = "",
    val phone: String = "",
    val currentPassword: String = "",
    val newPassword: String = "",
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

@HiltViewModel
internal class ProfileViewModel @Inject constructor(
    private val session: SessionRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        (session.state.value as? SessionState.SignedIn)?.user?.let { u ->
            _uiState.value = ProfileUiState(u.email, u.role.name, u.fullName, u.phone.orEmpty())
        }
    }

    fun update(transform: ProfileUiState.() -> ProfileUiState) =
        _uiState.update { it.transform().copy(error = null, message = null) }

    fun saveProfile() = run {
        val s = _uiState.value
        _uiState.update { it.copy(isSaving = true) }
        session.updateProfile(s.fullName, s.phone).fold(
            { _uiState.update { it.copy(message = "Đã lưu thông tin") } },
            { e -> _uiState.update { it.copy(error = e.message) } },
        )
    }

    fun changePassword() = run {
        val s = _uiState.value
        _uiState.update { it.copy(isSaving = true) }
        session.changePassword(s.currentPassword, s.newPassword).fold(
            { _uiState.update { it.copy(message = "Đã đổi mật khẩu, các thiết bị khác bị đăng xuất", currentPassword = "", newPassword = "") } },
            { e -> _uiState.update { it.copy(error = e.message) } },
        )
    }

    fun logout() {
        viewModelScope.launch { session.logout() }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            _uiState.update { it.copy(isSaving = false) }
        }
    }
}

@Composable
internal fun ProfileRoute(onBack: () -> Unit) {
    val vm: ProfileViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it) } }
    ParkScaffold("Tài khoản", onBack = onBack, snackbarHostState = snackbar) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                Text(s.email, style = MaterialTheme.typography.titleMedium)
                Text("Vai trò: ${s.role}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard {
                Text("Thông tin cá nhân", style = MaterialTheme.typography.titleMedium)
                ParkTextField(s.fullName, { v -> vm.update { copy(fullName = v.take(100)) } }, "Họ và tên")
                ParkTextField(s.phone, { v -> vm.update { copy(phone = v.filter { it.isDigit() || it == '+' }.take(15)) } },
                    "Số điện thoại", keyboardType = KeyboardType.Phone)
                PrimaryButton("Lưu thông tin", vm::saveProfile, enabled = s.fullName.isNotBlank(), loading = s.isSaving)
            }
            SectionCard {
                Text("Đổi mật khẩu", style = MaterialTheme.typography.titleMedium)
                ParkTextField(s.currentPassword, { v -> vm.update { copy(currentPassword = v) } }, "Mật khẩu hiện tại", isPassword = true)
                ParkTextField(s.newPassword, { v -> vm.update { copy(newPassword = v) } }, "Mật khẩu mới",
                    isPassword = true, error = passwordHint(s.newPassword))
                PrimaryButton("Đổi mật khẩu", vm::changePassword,
                    enabled = s.currentPassword.isNotEmpty() && s.newPassword.length >= 8, loading = s.isSaving)
            }
            ErrorBanner(s.error)
            OutlinedButton(onClick = vm::logout, modifier = Modifier) { Text("Đăng xuất") }
        }
    }
}
