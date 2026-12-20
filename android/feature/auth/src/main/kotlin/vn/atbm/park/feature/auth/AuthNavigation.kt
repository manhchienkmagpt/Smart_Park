package vn.atbm.park.feature.auth

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

@Serializable data object LoginDestination
@Serializable internal data object RegisterDestination
@Serializable internal data object ForgotPasswordDestination
@Serializable data object ProfileDestination

/** Màn hình khi chưa đăng nhập. [onMessage] hiển thị thông báo (vd. đăng ký thành công). */
fun NavGraphBuilder.authGraph(navController: NavController, warning: String?, onMessage: (String) -> Unit) {
    composable<LoginDestination> {
        LoginRoute(
            onRegister = { navController.navigate(RegisterDestination) },
            onForgot = { navController.navigate(ForgotPasswordDestination) },
            warning = warning,
            onMessage = onMessage,
        )
    }
    composable<RegisterDestination> {
        RegisterRoute(onBack = navController::popBackStack) { msg ->
            onMessage(msg)
            navController.popBackStack()
        }
    }
    composable<ForgotPasswordDestination> {
        ForgotPasswordRoute(onBack = navController::popBackStack) { msg ->
            onMessage(msg)
            navController.popBackStack()
        }
    }
}

fun NavGraphBuilder.profileScreen(onBack: () -> Unit) {
    composable<ProfileDestination> { ProfileRoute(onBack) }
}
