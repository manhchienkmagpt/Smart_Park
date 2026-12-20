/* Lucian UX/UI Prompt #447 (Day–night dark mode toggle) & #036 (Password strength meter)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Adapted for ProfileRoute with double new-password confirmation and plain Vietnamese wording.
 */
package vn.atbm.park.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.DayNightThemeToggle
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PasswordStrengthMeter
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.theme.ParkTheme
import javax.inject.Inject

data class ProfileUiState(
    val email: String = "",
    val role: String = "",
    val fullName: String = "",
    val phone: String = "",
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmNewPassword: String = "",
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null,
) {
    val newPasswordError: String?
        get() = passwordHint(newPassword)
            ?: if (newPassword.isNotEmpty() && currentPassword.isNotEmpty() && newPassword == currentPassword) {
                "Mật khẩu mới phải khác mật khẩu hiện tại"
            } else {
                null
            }
    val confirmPasswordError: String?
        get() = if (confirmNewPassword.isNotEmpty() && confirmNewPassword != newPassword) {
            "Mật khẩu nhập lại không khớp"
        } else {
            null
        }
    val canChangePassword: Boolean
        get() = currentPassword.isNotEmpty() &&
            newPassword.length >= 8 &&
            newPasswordError == null &&
            confirmNewPassword == newPassword &&
            !isSaving
}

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
            { _uiState.update { it.copy(message = "Đã lưu thông tin cá nhân") } },
            { e -> _uiState.update { it.copy(error = e.message) } },
        )
    }

    fun changePassword() = run {
        val s = _uiState.value
        if (!s.canChangePassword) return@run
        _uiState.update { it.copy(isSaving = true) }
        session.changePassword(s.currentPassword, s.newPassword).fold(
            {
                _uiState.update {
                    it.copy(
                        message = "Đã đổi mật khẩu thành công",
                        currentPassword = "",
                        newPassword = "",
                        confirmNewPassword = "",
                    )
                }
            },
            { e -> _uiState.update { it.copy(error = e.message) } },
        )
    }

    fun logout() {
        viewModelScope.launch { session.logout() }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            _uiState.update { it.copy(isSaving = false) }
        }
    }
}

private fun initialsOf(fullName: String, email: String): String {
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
        parts.size == 1 -> parts.first().take(2).uppercase()
        email.isNotBlank() -> email.take(2).uppercase()
        else -> "SP"
    }
}

@Composable
internal fun ProfileRoute(onBack: () -> Unit) {
    val vm: ProfileViewModel = hiltViewModel()
    val serverVm: ServerConnectViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val currentServerUrl by serverVm.currentUrl.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var showServerDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(s.message) {
        s.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Đăng xuất?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        vm.logout()
                    },
                ) {
                    Text("Đăng xuất", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("Huỷ") }
            },
        )
    }

    if (showServerDialog) {
        ServerConnectDialog(
            onDismiss = { showServerDialog = false },
            onConnected = { url ->
                showServerDialog = false
                vm.update { copy(message = "Đã kết nối máy chủ ${formatServerHost(url)}") }
            },
            viewModel = serverVm,
        )
    }

    val (roleName, roleTone) = when (s.role) {
        "ADMIN" -> "Quản trị viên" to ChipTone.Danger
        "STAFF" -> "Nhân viên công viên" to ChipTone.Warning
        else -> "Khách tham quan" to ChipTone.Info
    }

    ParkScaffold("Tài khoản", onBack = onBack, snackbarHostState = snackbar) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(58.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                initialsOf(s.fullName, s.email),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            s.fullName.ifBlank { "Khách tham quan" },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            s.email,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusChip(text = roleName, tone = roleTone)
                    }
                }
            }

            // Nút gạt Ngày–Đêm kích thước đầy đủ từ Lucian #447
            SectionCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Giao diện Sáng / Tối", style = MaterialTheme.typography.titleMedium)
                    DayNightThemeToggle(width = 104.dp, height = 44.dp)
                }
            }

            SectionCard {
                Text("Máy chủ kết nối", style = MaterialTheme.typography.titleMedium)
                Text(
                    currentServerUrl,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { showServerDialog = true },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Quét QR / Đổi máy chủ")
                }
            }

            SectionCard {
                Text("Thông tin cá nhân", style = MaterialTheme.typography.titleMedium)
                ParkTextField(
                    value = s.fullName,
                    onValueChange = { v -> vm.update { copy(fullName = v.take(100)) } },
                    label = "Họ và tên",
                    leadingIcon = Icons.Filled.Person,
                )
                ParkTextField(
                    value = s.phone,
                    onValueChange = { v -> vm.update { copy(phone = v.filter { it.isDigit() || it == '+' }.take(15)) } },
                    label = "Số điện thoại",
                    keyboardType = KeyboardType.Phone,
                    leadingIcon = Icons.Filled.Phone,
                )
                PrimaryButton("Lưu thông tin", vm::saveProfile, enabled = s.fullName.isNotBlank(), loading = s.isSaving)
            }

            SectionCard {
                Text("Đổi mật khẩu", style = MaterialTheme.typography.titleMedium)
                ParkTextField(
                    value = s.currentPassword,
                    onValueChange = { v -> vm.update { copy(currentPassword = v) } },
                    label = "Mật khẩu hiện tại",
                    isPassword = true,
                    leadingIcon = Icons.Filled.Lock,
                )
                ParkTextField(
                    value = s.newPassword,
                    onValueChange = { v -> vm.update { copy(newPassword = v) } },
                    label = "Mật khẩu mới",
                    isPassword = true,
                    leadingIcon = Icons.Filled.Lock,
                    error = s.newPasswordError,
                )
                PasswordStrengthMeter(password = s.newPassword)
                ParkTextField(
                    value = s.confirmNewPassword,
                    onValueChange = { v -> vm.update { copy(confirmNewPassword = v) } },
                    label = "Nhập lại mật khẩu mới",
                    isPassword = true,
                    leadingIcon = Icons.Filled.Lock,
                    error = s.confirmPasswordError,
                )
                PrimaryButton(
                    "Đổi mật khẩu",
                    vm::changePassword,
                    enabled = s.canChangePassword,
                    loading = s.isSaving,
                )
            }

            ErrorBanner(s.error)

            val danger = ParkTheme.colors.danger
            OutlinedButton(
                onClick = { confirmLogout = true },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, danger.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = danger.content),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Đăng xuất", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
