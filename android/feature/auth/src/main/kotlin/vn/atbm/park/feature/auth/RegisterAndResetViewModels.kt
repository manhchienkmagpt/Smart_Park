package vn.atbm.park.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionRepository
import javax.inject.Inject

/** Kiểm tra sơ bộ phía client cho trải nghiệm tốt; server mới là nơi áp chính sách (ASVS 6.2). */
internal fun passwordHint(password: String): String? = when {
    password.isEmpty() -> null
    password.length < 8 -> "Tối thiểu 8 ký tự"
    password.length > 128 -> "Tối đa 128 ký tự"
    else -> null
}

data class RegisterUiState(
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val password: String = "",
    val confirm: String = "",
    val isSubmitting: Boolean = false,
    val error: String? = null,
) {
    val passwordError: String? get() = passwordHint(password)
    val confirmError: String? get() = if (confirm.isNotEmpty() && confirm != password) "Mật khẩu nhập lại không khớp" else null
    val canSubmit: Boolean
        get() = fullName.isNotBlank() && email.contains('@') && password.length >= 8 &&
            passwordError == null && confirm == password && !isSubmitting
}

sealed interface AuthEffect {
    data class Done(val message: String) : AuthEffect
}

@HiltViewModel
internal class RegisterViewModel @Inject constructor(
    private val session: SessionRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(RegisterUiState())
    val uiState: StateFlow<RegisterUiState> = _uiState.asStateFlow()
    private val _effects = Channel<AuthEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun update(transform: RegisterUiState.() -> RegisterUiState) = _uiState.update { it.transform().copy(error = null) }

    fun submit() {
        val s = _uiState.value
        if (!s.canSubmit) return
        _uiState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            session.register(s.email, s.password, s.fullName, s.phone)
                .onSuccess { _effects.send(AuthEffect.Done("Đăng ký thành công, hãy đăng nhập")) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }
}

enum class ResetStep { EMAIL, VERIFY_CODE, NEW_PASSWORD }

data class ResetUiState(
    val step: ResetStep = ResetStep.EMAIL,
    val email: String = "",
    val otp: String = "",
    val newPassword: String = "",
    val confirmPassword: String = "",
    val isSubmitting: Boolean = false,
    val info: String? = null,
    val error: String? = null,
    val shakeNonce: Int = 0,
) {
    val passwordError: String? get() = passwordHint(newPassword)
    val confirmError: String?
        get() = if (confirmPassword.isNotEmpty() && confirmPassword != newPassword) "Mật khẩu nhập lại không khớp" else null
    val canRequest: Boolean get() = email.contains('@') && !isSubmitting
    val canVerify: Boolean get() = otp.length == 6 && !isSubmitting
    val canReset: Boolean
        get() = step == ResetStep.NEW_PASSWORD && otp.length == 6 &&
            newPassword.length >= 8 && passwordError == null &&
            confirmPassword == newPassword && !isSubmitting
}

@HiltViewModel
internal class ResetPasswordViewModel @Inject constructor(
    private val session: SessionRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ResetUiState())
    val uiState: StateFlow<ResetUiState> = _uiState.asStateFlow()
    private val _effects = Channel<AuthEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun update(transform: ResetUiState.() -> ResetUiState) = _uiState.update { it.transform().copy(error = null) }

    fun onOtpChange(rawDigits: String) {
        val digits = rawDigits.filter(Char::isDigit).take(6)
        val prev = _uiState.value.otp
        _uiState.update { it.copy(otp = digits, error = null) }
        // Tự động kiểm tra ngay khi người dùng vừa nhập đủ 6 chữ số
        if (digits.length == 6 && prev.length < 6 && !_uiState.value.isSubmitting) {
            verifyOtp()
        }
    }

    fun editEmail() {
        _uiState.update {
            it.copy(
                step = ResetStep.EMAIL,
                otp = "",
                newPassword = "",
                confirmPassword = "",
                error = null,
                info = null,
            )
        }
    }

    fun requestOtp() {
        val s = _uiState.value
        if (!s.canRequest) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            session.forgotPassword(s.email)
                .onSuccess { msg ->
                    _uiState.update {
                        it.copy(
                            step = ResetStep.VERIFY_CODE,
                            otp = "",
                            newPassword = "",
                            confirmPassword = "",
                            info = msg,
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message, shakeNonce = it.shakeNonce + 1) } }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }

    fun verifyOtp() {
        val s = _uiState.value
        if (!s.canVerify) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            session.verifyResetCode(s.email, s.otp)
                .onSuccess { msg ->
                    _uiState.update {
                        it.copy(
                            step = ResetStep.NEW_PASSWORD,
                            info = msg,
                            error = null,
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            otp = "",
                            error = e.message,
                            shakeNonce = it.shakeNonce + 1,
                        )
                    }
                }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }

    fun reset() {
        val s = _uiState.value
        if (!s.canReset) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            session.resetPassword(s.email, s.otp, s.newPassword)
                .onSuccess { msg -> _effects.send(AuthEffect.Done(msg)) }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.message, shakeNonce = it.shakeNonce + 1) }
                }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }
}
