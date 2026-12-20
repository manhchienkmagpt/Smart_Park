package vn.atbm.park.feature.auth

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.atbm.park.core.data.DataError
import vn.atbm.park.core.data.ServerConnectionRepository
import vn.atbm.park.core.data.SessionRepository
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.User

private class FakeSession(
    private val loginResult: Result<User>,
    private val expectedOtp: String = "482915",
) : SessionRepository {
    var attempts = mutableListOf<Pair<String, String>>()
    var resets = mutableListOf<Triple<String, String, String>>()
    override val state = MutableStateFlow<SessionState>(SessionState.SignedOut)
    override suspend fun restore() = Unit
    override suspend fun login(email: String, password: String): Result<User> {
        attempts += email to password
        return loginResult
    }
    override suspend fun register(email: String, password: String, fullName: String, phone: String?) = Result.success(Unit)
    override suspend fun forgotPassword(email: String) = Result.success("Đã gửi mã")
    override suspend fun verifyResetCode(email: String, otp: String): Result<String> =
        if (otp == expectedOtp) Result.success("Mã hợp lệ")
        else Result.failure(DataError.Api(400, "INVALID_OTP", "Mã xác nhận không đúng hoặc đã hết hạn"))
    override suspend fun resetPassword(email: String, otp: String, newPassword: String): Result<String> {
        resets += Triple(email, otp, newPassword)
        return Result.success("Đã đặt lại mật khẩu")
    }
    override suspend fun changePassword(current: String, new: String) = Result.success(Unit)
    override suspend fun updateProfile(fullName: String, phone: String?) = loginResult
    override suspend fun logout() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LoginTest {
    @get:Rule val compose = createComposeRule()

    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `failed login shows server message and clears the password`() {
        val session = FakeSession(Result.failure(DataError.Api(401, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng")))
        val vm = LoginViewModel(session)
        vm.onEmailChange("visitor@park.local")
        vm.onPasswordChange("wrong-password")
        vm.onSubmit()

        val state = vm.uiState.value
        assertEquals(listOf("visitor@park.local" to "wrong-password"), session.attempts)
        assertEquals("Email hoặc mật khẩu không đúng", state.error)
        assertEquals("", state.password)
        assertFalse(state.isSubmitting)
    }

    @Test
    fun `submit button is enabled only with valid input`() {
        val state = MutableStateFlow(LoginUiState())
        val actions = object : LoginActions {
            override fun onEmailChange(value: String) { state.value = state.value.copy(email = value) }
            override fun onPasswordChange(value: String) { state.value = state.value.copy(password = value) }
            override fun onSubmit() = Unit
        }
        compose.setContent {
            val s by state.collectAsState()
            ParkTheme { LoginContent(s, actions, onRegister = {}, onForgot = {}) }
        }
        compose.onNodeWithTag("login_submit").assertIsNotEnabled()
        compose.onNodeWithTag("login_email").performTextInput("visitor@park.local")
        compose.onNodeWithTag("login_submit").assertIsNotEnabled()
        compose.onNodeWithTag("login_password").performTextInput("Correct-Horse-42")
        compose.onNodeWithTag("login_submit").assertIsEnabled()
    }

    @Test
    fun `error and integrity warning are rendered`() {
        compose.setContent {
            ParkTheme {
                LoginContent(
                    LoginUiState(error = "Tài khoản tạm khoá"),
                    object : LoginActions {
                        override fun onEmailChange(value: String) = Unit
                        override fun onPasswordChange(value: String) = Unit
                        override fun onSubmit() = Unit
                    },
                    onRegister = {}, onForgot = {}, warning = "Thiết bị có dấu hiệu đã root",
                )
            }
        }
        compose.onNodeWithText("Tài khoản tạm khoá").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Thiết bị có dấu hiệu đã root").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Chưa có tài khoản? Đăng ký").performScrollTo().performClick()
    }

    @Test
    fun `password reset unlocks new password step only after OTP is verified and requires matching confirmation`() {
        val session = FakeSession(Result.failure(Exception("unused")), expectedOtp = "482915")
        val vm = ResetPasswordViewModel(session)

        vm.update { copy(email = "visitor@park.local") }
        vm.requestOtp()
        assertEquals(ResetStep.VERIFY_CODE, vm.uiState.value.step)

        // Mã sai -> giữ nguyên ở bước kiểm tra mã, xoá mã vừa nhập, không mở form mật khẩu
        vm.onOtpChange("000000")
        assertEquals(ResetStep.VERIFY_CODE, vm.uiState.value.step)
        assertEquals("", vm.uiState.value.otp)
        assertEquals("Mã xác nhận không đúng hoặc đã hết hạn", vm.uiState.value.error)

        // Mã đúng -> tự mở bước 3 (Đặt mật khẩu mới)
        vm.onOtpChange("482915")
        assertEquals(ResetStep.NEW_PASSWORD, vm.uiState.value.step)
        assertFalse(vm.uiState.value.canReset)

        // Nhập mật khẩu 2 lần chưa khớp -> chưa cho lưu
        vm.update { copy(newPassword = "New-Strong-Password-99", confirmPassword = "Mismatch-Password-99") }
        assertFalse(vm.uiState.value.canReset)
        assertEquals("Mật khẩu nhập lại không khớp", vm.uiState.value.confirmError)

        // Nhập khớp cả 2 lần -> cho phép lưu mật khẩu mới
        vm.update { copy(confirmPassword = "New-Strong-Password-99") }
        assertTrue(vm.uiState.value.canReset)
        vm.reset()
        assertEquals(listOf(Triple("visitor@park.local", "482915", "New-Strong-Password-99")), session.resets)
    }

    @Test
    fun `login screen displays active server pill and triggers connect callback`() {
        var opened = false
        compose.setContent {
            ParkTheme {
                LoginContent(
                    LoginUiState(),
                    object : LoginActions {
                        override fun onEmailChange(value: String) = Unit
                        override fun onPasswordChange(value: String) = Unit
                        override fun onSubmit() = Unit
                    },
                    onRegister = {},
                    onForgot = {},
                    serverUrl = "https://192.168.1.45/",
                    onOpenServerConnect = { opened = true },
                )
            }
        }
        compose.onNodeWithText("192.168.1.45").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("server_connect_pill").performScrollTo().performClick()
        assertTrue(opened)
    }

    @Test
    fun `server connect viewmodel verifies QR scan, handles failure, and resets to default`() {
        val fakeRepo = object : ServerConnectionRepository {
            override val currentUrl = MutableStateFlow("https://10.0.2.2/")
            override val defaultUrl = "https://10.0.2.2/"
            override val pinnedCaFingerprint = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
            override fun parseDisplayUrl(rawInput: String) = Result.success("https://192.168.1.45/")
            override suspend fun connect(rawInput: String): Result<String> =
                if (rawInput.contains("192.168.1.45")) {
                    currentUrl.value = "https://192.168.1.45/"
                    Result.success("https://192.168.1.45/")
                } else {
                    Result.failure(IllegalArgumentException("Chỉ chấp nhận kết nối HTTPS bảo mật."))
                }
            override suspend fun resetToDefault(): Result<String> {
                currentUrl.value = defaultUrl
                return Result.success(defaultUrl)
            }
        }

        val vm = ServerConnectViewModel(fakeRepo)
        var connectedUrl: String? = null

        // QR lỗi -> tạm dừng scanner và hiện lỗi
        vm.onQrScanned("http://bad-server/") { connectedUrl = it }
        assertEquals(null, connectedUrl)
        assertTrue(vm.uiState.value.scannerPaused)
        assertTrue(vm.uiState.value.error.orEmpty().contains("HTTPS"))

        // Quét lại QR hợp lệ -> thành công
        vm.resumeScanner()
        vm.onQrScanned("https://192.168.1.45/app/") { connectedUrl = it }
        assertEquals("https://192.168.1.45/", connectedUrl)
        assertEquals("https://192.168.1.45/", fakeRepo.currentUrl.value)

        // Khôi phục mặc định
        vm.resetToDefault { connectedUrl = it }
        assertEquals("https://10.0.2.2/", connectedUrl)
    }
}
