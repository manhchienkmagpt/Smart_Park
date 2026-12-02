package vn.atbm.park.feature.auth

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionRepository
import javax.inject.Inject

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val error: String? = null,
) {
    val canSubmit: Boolean get() = email.contains('@') && password.isNotEmpty() && !isSubmitting
}

@Stable
interface LoginActions {
    fun onEmailChange(value: String)
    fun onPasswordChange(value: String)
    fun onSubmit()
}

@HiltViewModel
internal class LoginViewModel @Inject constructor(
    private val session: SessionRepository,
) : ViewModel(), LoginActions {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    override fun onEmailChange(value: String) = _uiState.update { it.copy(email = value.take(254), error = null) }
    override fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value.take(128), error = null) }

    override fun onSubmit() {
        val state = _uiState.value
        if (!state.canSubmit) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            // Thành công: SessionRepository chuyển sang SignedIn, app tự điều hướng
            session.login(state.email, state.password).onFailure { e ->
                _uiState.update { it.copy(isSubmitting = false, password = "", error = e.message) }
            }
        }
    }
}
