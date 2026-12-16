package vn.atbm.park.core.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.atbm.park.core.data.local.ParkDatabase
import vn.atbm.park.core.model.User
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.SessionEvents
import vn.atbm.park.core.network.dto.ChangePasswordRequest
import vn.atbm.park.core.network.dto.ForgotPasswordRequest
import vn.atbm.park.core.network.dto.LoginRequest
import vn.atbm.park.core.network.dto.RefreshRequest
import vn.atbm.park.core.network.dto.RegisterRequest
import vn.atbm.park.core.network.dto.ResetPasswordRequest
import vn.atbm.park.core.network.dto.TokenResponse
import vn.atbm.park.core.network.dto.UpdateProfileRequest
import vn.atbm.park.core.network.dto.VerifyOtpRequest
import vn.atbm.park.core.security.AuthTokens
import vn.atbm.park.core.security.TokenStore
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SessionState {
    data object Loading : SessionState
    data object SignedOut : SessionState
    data class SignedIn(val user: User) : SessionState

    /** Có phiên lưu trên máy nhưng chưa xác minh được (mất mạng / server tạm lỗi). */
    data class Unavailable(val message: String) : SessionState
}

interface SessionRepository {
    val state: StateFlow<SessionState>
    suspend fun restore()
    suspend fun login(email: String, password: String): Result<User>
    suspend fun register(email: String, password: String, fullName: String, phone: String?): Result<Unit>
    suspend fun forgotPassword(email: String): Result<String>
    suspend fun verifyResetCode(email: String, otp: String): Result<String>
    suspend fun resetPassword(email: String, otp: String, newPassword: String): Result<String>
    suspend fun changePassword(current: String, new: String): Result<Unit>
    suspend fun updateProfile(fullName: String, phone: String?): Result<User>
    suspend fun logout()
}

@Singleton
internal class DefaultSessionRepository @Inject constructor(
    private val api: ParkApi,
    private val tokenStore: TokenStore,
    private val database: ParkDatabase,
    sessionEvents: SessionEvents,
) : SessionRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    init {
        scope.launch { sessionEvents.expired.collect { signOutLocally() } }
    }

    override suspend fun restore() {
        val hasTokens = withContext(Dispatchers.IO) { tokenStore.current() != null }
        if (!hasTokens) {
            _state.value = SessionState.SignedOut
            return
        }
        _state.value = SessionState.Loading
        apiCall { api.me() }
            .onSuccess { _state.value = SessionState.SignedIn(it.toModel()) }
            .onFailure { error ->
                // Refresh token bị server từ chối → TokenAuthenticator đã xoá token và phát SessionEvents.
                // Lỗi tạm thời (mạng, 5xx, rate limit) → giữ phiên để người dùng thử lại.
                val stillHasTokens = withContext(Dispatchers.IO) { tokenStore.current() != null }
                _state.value = if (stillHasTokens) SessionState.Unavailable(error.message ?: "") else SessionState.SignedOut
            }
    }

    private suspend fun establish(tokens: TokenResponse): User {
        tokenStore.save(AuthTokens(tokens.accessToken, tokens.refreshToken))
        val user = try {
            api.me().toModel() // lấy kèm danh sách quyền
        } catch (e: Exception) {
            // Không hoàn tất đăng nhập → không để lại phiên "ngầm" trên máy
            withContext(NonCancellable) { tokenStore.clear() }
            throw e
        }
        _state.value = SessionState.SignedIn(user)
        return user
    }

    override suspend fun login(email: String, password: String) =
        apiCall { establish(api.login(LoginRequest(email.trim(), password))) }

    override suspend fun register(email: String, password: String, fullName: String, phone: String?) =
        apiCall { api.register(RegisterRequest(email.trim(), password, fullName.trim(), phone?.ifBlank { null })) }
            .map { }

    override suspend fun forgotPassword(email: String) =
        apiCall { api.forgotPassword(ForgotPasswordRequest(email.trim())).message }

    override suspend fun verifyResetCode(email: String, otp: String) =
        apiCall { api.verifyResetCode(VerifyOtpRequest(email.trim(), otp.trim())).message }

    override suspend fun resetPassword(email: String, otp: String, newPassword: String) =
        apiCall { api.resetPassword(ResetPasswordRequest(email.trim(), otp.trim(), newPassword)).message }

    override suspend fun changePassword(current: String, new: String) =
        apiCall { establish(api.changePassword(ChangePasswordRequest(current, new))) }.map { }

    override suspend fun updateProfile(fullName: String, phone: String?) =
        apiCall { api.updateMe(UpdateProfileRequest(fullName.trim(), phone?.ifBlank { null })).toModel() }
            .onSuccess { _state.value = SessionState.SignedIn(it) }

    override suspend fun logout() {
        val refresh = tokenStore.current()?.refreshToken
        if (refresh != null) apiCall { api.logout(RefreshRequest(refresh)) } // thu hồi phía server
        signOutLocally()
    }

    private suspend fun signOutLocally() {
        tokenStore.clear()
        withContext(Dispatchers.IO) { database.clearAllTables() }
        _state.value = SessionState.SignedOut
    }
}
