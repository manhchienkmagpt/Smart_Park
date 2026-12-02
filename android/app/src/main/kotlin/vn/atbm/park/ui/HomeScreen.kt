package vn.atbm.park.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.model.Permissions
import vn.atbm.park.core.model.User
import vn.atbm.park.feature.admin.AdminDestination
import vn.atbm.park.feature.auth.ProfileDestination
import vn.atbm.park.feature.rides.MyRidesDestination
import vn.atbm.park.feature.rides.RidesDestination
import vn.atbm.park.feature.staff.QueueControlDestination
import vn.atbm.park.feature.staff.ScannerDestination
import vn.atbm.park.feature.tickets.TicketsDestination
import vn.atbm.park.feature.wallet.WalletDestination

@Serializable data object HomeDestination

private data class HomeTile(val title: String, val subtitle: String, val icon: ImageVector, val destination: Any)

/** Ô chức năng hiển thị theo quyền của người dùng (server vẫn kiểm tra quyền ở mọi API). */
private fun tilesFor(user: User): List<HomeTile> = buildList {
    if (user.can(Permissions.TICKET_PURCHASE)) {
        add(HomeTile("Vé của tôi", "Mua vé, QR vào cổng", Icons.Filled.ConfirmationNumber, TicketsDestination))
    }
    add(HomeTile("Trò chơi", "Thời gian chờ, đặt lịch", Icons.Filled.Attractions, RidesDestination))
    if (user.can(Permissions.TICKET_PURCHASE)) {
        add(HomeTile("Lượt chơi", "Hàng chờ ảo, lượt đã đặt", Icons.AutoMirrored.Filled.EventNote, MyRidesDestination))
    }
    if (user.can(Permissions.WALLET_OWN)) {
        add(HomeTile("Ví", "Nạp tiền, lịch sử", Icons.Filled.AccountBalanceWallet, WalletDestination))
    }
    if (user.can(Permissions.SCAN_GATE)) {
        add(HomeTile("Quét QR", "Cổng & trò chơi", Icons.Filled.QrCodeScanner, ScannerDestination))
    }
    if (user.can(Permissions.QUEUE_MANAGE)) {
        add(HomeTile("Hàng chờ", "Gọi lượt tiếp theo", Icons.Filled.People, QueueControlDestination))
    }
    if (user.can(Permissions.USER_MANAGE)) {
        add(HomeTile("Quản trị", "Người dùng, vé, lịch", Icons.Filled.AdminPanelSettings, AdminDestination))
    }
    add(HomeTile("Tài khoản", "Hồ sơ, mật khẩu", Icons.Filled.AccountCircle, ProfileDestination))
}

@Composable
internal fun HomeScreen(user: User, warning: String?, onNavigate: (Any) -> Unit) {
    ParkScaffold("Công viên ATBM") { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionCard(containerColor = MaterialTheme.colorScheme.primary) {
                    Text("Xin chào,", color = MaterialTheme.colorScheme.onPrimary)
                    Text(user.fullName, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary)
                    Text(
                        when (user.role.name) {
                            "ADMIN" -> "Quản trị viên"
                            "STAFF" -> "Nhân viên"
                            else -> "Khách tham quan"
                        },
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    )
                }
            }
            if (warning != null) item(span = { GridItemSpan(maxLineSpan) }) { ErrorBanner(warning) }
            items(tilesFor(user), key = { it.title }) { tile ->
                SectionCard(onClick = { onNavigate(tile.destination) }) {
                    Icon(tile.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(tile.title, style = MaterialTheme.typography.titleMedium)
                    Text(tile.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
