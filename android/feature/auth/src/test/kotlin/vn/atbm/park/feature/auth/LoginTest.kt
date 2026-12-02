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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.atbm.park.core.data.DataError
import vn.atbm.park.core.data.SessionRepository
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.User

private class FakeSession(private val loginResult: Result<User>) : SessionRepository {
    var attempts = mutableListOf<Pair<String, String>>()
    override val state = MutableStateFlow<SessionState>(SessionState.SignedOut)
    override suspend fun restore() = Unit
    override suspend fun login(email: String, password: String): Result<User> {
        attempts += email to password
        return loginResult
    }
    override suspend fun register(email: String, password: String, fullName: String, phone: String?) = Result.success(Unit)
    override suspend fun forgotPassword(email: String) = Result.success("ok")
    override suspend fun resetPassword(email: String, otp: String, newPassword: String) = Result.success("ok")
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
}
