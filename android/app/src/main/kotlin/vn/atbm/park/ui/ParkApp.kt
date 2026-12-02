package vn.atbm.park.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.PrimaryButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.model.User
import vn.atbm.park.feature.admin.adminGraph
import vn.atbm.park.feature.auth.LoginDestination
import vn.atbm.park.feature.auth.authGraph
import vn.atbm.park.feature.auth.profileScreen
import vn.atbm.park.feature.rides.ridesGraph
import vn.atbm.park.feature.staff.staffGraph
import vn.atbm.park.feature.tickets.ticketsGraph
import vn.atbm.park.feature.wallet.walletScreen

@Composable
fun ParkApp(viewModel: AppViewModel = hiltViewModel()) {
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }

    Box(Modifier.fillMaxSize()) {
        when (val s = session) {
            SessionState.Loading -> LoadingBox()
            SessionState.SignedOut -> AuthNavHost(viewModel.integrityWarning, showMessage)
            is SessionState.Unavailable -> SessionUnavailable(s.message, viewModel::retry, viewModel::signOut)
            // key: đổi tài khoản → dựng lại toàn bộ back stack
            is SessionState.SignedIn -> key(s.user.id) { MainNavHost(s.user, viewModel.integrityWarning, showMessage) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
private fun SessionUnavailable(message: String, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState("Chưa kết nối được máy chủ", message, Icons.Filled.CloudOff)
        PrimaryButton("Thử lại", onRetry)
        TextButton(onClick = onSignOut) { Text("Đăng nhập tài khoản khác") }
    }
}

@Composable
private fun AuthNavHost(warning: String?, onMessage: (String) -> Unit) {
    val navController = rememberNavController()
    NavHost(navController, startDestination = LoginDestination) {
        authGraph(navController, warning, onMessage)
    }
}

@Composable
private fun MainNavHost(user: User, warning: String?, onMessage: (String) -> Unit) {
    val navController = rememberNavController()
    NavHost(navController, startDestination = HomeDestination) {
        composable<HomeDestination> {
            HomeScreen(user, warning) { navController.navigate(it) }
        }
        profileScreen(onBack = navController::popBackStack)
        ticketsGraph(navController, onMessage)
        ridesGraph(navController)
        walletScreen(navController)
        staffGraph(navController)
        adminGraph(navController)
    }
}
