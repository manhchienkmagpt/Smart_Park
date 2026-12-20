/* Lucian UX/UI Prompt #041 (Notched bottom tab bar) · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#041
 * Role-aware notched bottom navigation bar with floating gradient sphere adapted for Smart Park ATBM.
 */
package vn.atbm.park.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Attractions
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.designsystem.component.LucianNavTab
import vn.atbm.park.core.designsystem.component.LucianNotchedNavBar
import vn.atbm.park.core.designsystem.component.LucianToastHost
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.model.Permissions
import vn.atbm.park.core.model.Role
import vn.atbm.park.core.model.User
import vn.atbm.park.feature.admin.AdminDestination
import vn.atbm.park.feature.admin.adminGraph
import vn.atbm.park.feature.auth.LoginDestination
import vn.atbm.park.feature.auth.ProfileDestination
import vn.atbm.park.feature.auth.ServerConnectDialog
import vn.atbm.park.feature.auth.authGraph
import vn.atbm.park.feature.auth.formatServerHost
import vn.atbm.park.feature.auth.profileScreen
import vn.atbm.park.feature.rides.RidesDestination
import vn.atbm.park.feature.rides.ridesGraph
import vn.atbm.park.feature.staff.QueueControlDestination
import vn.atbm.park.feature.staff.ScannerDestination
import vn.atbm.park.feature.staff.staffGraph
import vn.atbm.park.feature.tickets.TicketsDestination
import vn.atbm.park.feature.tickets.ticketsGraph
import vn.atbm.park.feature.wallet.WalletDestination
import vn.atbm.park.feature.wallet.walletScreen
import kotlin.reflect.KClass

@Composable
fun ParkApp(
    viewModel: AppViewModel = hiltViewModel(),
    pendingConnectLink: String? = null,
    onConsumeConnectLink: () -> Unit = {},
) {
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val currentServerUrl by viewModel.currentServerUrl.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    var showServerDialog by rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(session) {
        if (session is SessionState.SignedIn) viewModel.client.events().collect { kind ->
            vn.atbm.park.core.data.ParkEvents.publish(kind)
            when(kind){
                "QUEUE_CALLED" -> showMessage("Đã tới lượt! Mở QR trong Lượt chơi của tôi.")
                "QUEUE_EXPIRED" -> showMessage("Lượt chơi đã hết hạn")
                "TICKET_SCANNED" -> showMessage("Đã cập nhật vé tại cổng")
                "PAYMENT_SUCCEEDED" -> showMessage("Thanh toán thành công")
                "PAYMENT_REVIEW" -> showMessage("Thanh toán đang được đối soát")
                "BOOKING_SCANNED" -> showMessage("Đã xác nhận lượt chơi")
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        when (val s = session) {
            SessionState.Loading -> LoadingBox()
            SessionState.SignedOut -> AuthNavHost(viewModel.integrityWarning, showMessage)
            is SessionState.Unavailable -> SessionUnavailable(
                message = s.message,
                serverUrl = currentServerUrl,
                onRetry = viewModel::retry,
                onChangeServer = { showServerDialog = true },
                onSignOut = viewModel::signOut,
            )
            is SessionState.SignedIn -> key(s.user.id) {
                MainNavHost(s.user, viewModel.integrityWarning, currentServerUrl, showMessage)
            }
        }
        LucianToastHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 86.dp))
    }

    if (showServerDialog) {
        ServerConnectDialog(
            onDismiss = { showServerDialog = false },
            onConnected = { url ->
                showServerDialog = false
                showMessage("Đã chuyển sang máy chủ ${formatServerHost(url)}")
                viewModel.retry()
            },
        )
    }

    if (pendingConnectLink != null) {
        DeepLinkConnectDialog(
            rawLink = pendingConnectLink,
            preview = remember(pendingConnectLink) { viewModel.parseConnectPreview(pendingConnectLink) },
            onConfirm = { onDone -> viewModel.connectFromDeepLink(pendingConnectLink, onDone) },
            onSuccess = { url ->
                onConsumeConnectLink()
                showMessage("Đã kết nối máy chủ ${formatServerHost(url)}")
            },
            onDismiss = onConsumeConnectLink,
        )
    }
}

@Composable
private fun DeepLinkConnectDialog(
    rawLink: String,
    preview: Result<String>,
    onConfirm: ((Result<String>) -> Unit) -> Unit,
    onSuccess: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var connecting by remember(rawLink) { mutableStateOf(false) }
    var error by remember(rawLink) { mutableStateOf<String?>(null) }
    val targetUrl = preview.getOrNull()

    AlertDialog(
        onDismissRequest = { if (!connecting) onDismiss() },
        icon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null) },
        title = { Text("Kết nối máy chủ mới?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (targetUrl != null) {
                    Text("Bạn vừa quét liên kết chuyển máy chủ Smart Park sang:")
                    Text(
                        targetUrl,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "Ứng dụng sẽ kiểm tra chứng chỉ HTTPS (CA ghim) trước khi lưu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        preview.exceptionOrNull()?.message ?: "Liên kết kết nối máy chủ không hợp lệ.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (connecting) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.4.dp)
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (targetUrl != null) {
                TextButton(
                    enabled = !connecting,
                    onClick = {
                        connecting = true
                        error = null
                        onConfirm { result ->
                            connecting = false
                            result.fold(
                                onSuccess = onSuccess,
                                onFailure = { e -> error = e.message ?: "Không kết nối được máy chủ." },
                            )
                        }
                    },
                ) {
                    Text("Xác nhận kết nối")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !connecting, onClick = onDismiss) { Text("Huỷ") }
        },
    )
}

@Composable
private fun SessionUnavailable(
    message: String,
    serverUrl: String,
    onRetry: () -> Unit,
    onChangeServer: () -> Unit,
    onSignOut: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptyState(
                "Chưa kết nối được máy chủ",
                "$message\nMáy chủ hiện tại: ${formatServerHost(serverUrl)}",
                Icons.Filled.CloudOff,
            )
            PrimaryButton("Thử lại", onRetry)
            OutlinedButton(
                onClick = onChangeServer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Quét QR đổi máy chủ")
            }
            TextButton(onClick = onSignOut) { Text("Đăng nhập tài khoản khác") }
        }
    }
}

@Composable
private fun AuthNavHost(warning: String?, onMessage: (String) -> Unit) {
    val navController = rememberNavController()
    NavHost(navController, startDestination = LoginDestination) {
        authGraph(navController, warning, onMessage)
    }
}

private data class BottomTabItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val destination: Any,
    val routeClass: KClass<*>,
)

private fun bottomTabsFor(user: User): List<BottomTabItem> = buildList {
    add(BottomTabItem("Trang chủ", Icons.Filled.Home, Icons.Outlined.Home, HomeDestination, HomeDestination::class))
    when (user.role) {
        Role.ADMIN -> {
            if (user.can(Permissions.SCAN_GATE)) {
                add(
                    BottomTabItem(
                        "Quét QR",
                        Icons.Filled.QrCodeScanner,
                        Icons.Outlined.QrCodeScanner,
                        ScannerDestination,
                        ScannerDestination::class,
                    ),
                )
            }
        }
        Role.STAFF -> {
            if (user.can(Permissions.SCAN_GATE)) {
                add(
                    BottomTabItem(
                        "Quét QR",
                        Icons.Filled.QrCodeScanner,
                        Icons.Outlined.QrCodeScanner,
                        ScannerDestination,
                        ScannerDestination::class,
                    ),
                )
            }
            if (user.can(Permissions.QUEUE_MANAGE)) {
                add(
                    BottomTabItem(
                        "Vận hành",
                        Icons.Filled.People,
                        Icons.Outlined.People,
                        ScannerDestination,
                        ScannerDestination::class,
                    ),
                )
            }
            add(BottomTabItem("Trò chơi", Icons.Filled.Attractions, Icons.Outlined.Attractions, RidesDestination, RidesDestination::class))
        }
        Role.VISITOR -> {
            add(BottomTabItem("Trò chơi", Icons.Filled.Attractions, Icons.Outlined.Attractions, RidesDestination, RidesDestination::class))
            if (user.can(Permissions.TICKET_PURCHASE)) {
                add(
                    BottomTabItem(
                        "Vé của tôi",
                        Icons.Filled.ConfirmationNumber,
                        Icons.Outlined.ConfirmationNumber,
                        TicketsDestination,
                        TicketsDestination::class,
                    ),
                )
            }
            if (user.can(Permissions.WALLET_OWN)) {
                add(
                    BottomTabItem(
                        "Ví",
                        Icons.Filled.AccountBalanceWallet,
                        Icons.Outlined.AccountBalanceWallet,
                        WalletDestination,
                        WalletDestination::class,
                    ),
                )
            }
        }
    }
    add(BottomTabItem("Tài khoản", Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle, ProfileDestination, ProfileDestination::class))
}

@Composable
private fun MainNavHost(user: User, warning: String?, serverUrl: String, onMessage: (String) -> Unit) {
    val navController = rememberNavController()
    val tabs = remember(user.id, user.role, user.permissions) { bottomTabsFor(user) }
    val lucianTabs = remember(tabs) {
        tabs.map { LucianNavTab(it.label, it.selectedIcon, it.unselectedIcon) }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val activeTabIndex = tabs.indexOfFirst { tab -> currentDestination?.hasRoute(tab.routeClass) == true }

    val navigateTopLevel: (Any) -> Unit = { dest ->
        navController.navigate(dest) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = HomeDestination,
            modifier = Modifier.weight(1f),
        ) {
            composable<HomeDestination> {
                HomeScreen(user, warning, serverUrl) { target ->
                    if (tabs.any { it.destination == target }) navigateTopLevel(target)
                    else navController.navigate(target)
                }
            }
            if (user.role == Role.VISITOR) {
                composable<MapDestination> {
                    ParkMapScreen(
                        onBack = { navController.popBackStack() },
                        onRide = { navController.navigate(vn.atbm.park.feature.rides.RideDetailDestination(it)) }
                    )
                }
            }
            profileScreen(onBack = navController::popBackStack)
            if(user.role == Role.VISITOR) ticketsGraph(navController, onMessage)
            ridesGraph(navController,user.role==Role.VISITOR)
            if(user.role == Role.VISITOR) walletScreen(navController)
            staffGraph(navController)

        }

        AnimatedVisibility(visible = activeTabIndex >= 0) {
            LucianNotchedNavBar(
                tabs = lucianTabs,
                selectedIndex = activeTabIndex.coerceAtLeast(0),
                onSelect = { idx ->
                    val target = tabs[idx].destination
                    if (idx != activeTabIndex) navigateTopLevel(target)
                },
            )
        }
    }
}
