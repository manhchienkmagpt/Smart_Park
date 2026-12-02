package vn.atbm.park.feature.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.data.NewRide
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayDateTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role

@Composable
private fun <T> AdminList(
    title: String,
    state: AdminListState<T>,
    onBack: () -> Unit,
    onMessageShown: () -> Unit,
    onRetry: () -> Unit,
    header: LazyListScope.() -> Unit = {},
    item: @Composable (T) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); onMessageShown() } }
    ParkScaffold(title, onBack = onBack, snackbarHostState = snackbar) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(state.error, onRetry = onRetry) }
            header()
            items(state.items) { item(it) }
        }
    }
}

// ------------------------------------------------------------------ Dashboard
internal enum class AdminSection(val title: String, val icon: ImageVector) {
    Users("Người dùng & phân quyền", Icons.Filled.Group),
    Rides("Trò chơi & khung giờ", Icons.Filled.Attractions),
    TicketTypes("Loại vé", Icons.Filled.ConfirmationNumber),
    Schedules("Lịch hoạt động", Icons.Filled.CalendarMonth),
    Audit("Nhật ký bảo mật (audit)", Icons.Filled.Policy),
}

@Composable
internal fun AdminDashboardRoute(onBack: () -> Unit, onOpen: (AdminSection) -> Unit) {
    val vm: AdminDashboardViewModel = hiltViewModel()
    val stats by vm.stats.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }
    ParkScaffold("Quản trị hệ thống", onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val s = stats?.getOrNull()
                SectionCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text("Hôm nay", style = MaterialTheme.typography.titleMedium)
                    if (s == null) {
                        Text(stats?.exceptionOrNull()?.message ?: "Đang tải...")
                    } else {
                        Text("Khách đã vào cổng: ${s.visitorsToday}")
                        Text("Vé bán ra: ${s.ticketsSoldToday} • Doanh thu: ${formatVnd(s.revenueToday)}")
                        Text("Trò chơi đang mở: ${s.ridesOpen} • Đang xếp hàng: ${s.waitingInQueues}")
                        Text("Tổng tài khoản: ${s.users}")
                    }
                }
            }
            items(AdminSection.entries) { section ->
                SectionCard(onClick = { onOpen(section) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(section.icon, null, tint = MaterialTheme.colorScheme.primary)
                        Text(section.title, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Users
@Composable
internal fun AdminUsersRoute(onBack: () -> Unit) {
    val vm: AdminUsersViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    AdminList("Người dùng", state, onBack, vm::messageShown, vm::refresh, header = {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParkTextField(search, vm::onSearch, "Tìm email / tên", modifier = Modifier.weight(1f))
                TextButton(onClick = vm::refresh) { Text("Tìm") }
            }
        }
    }) { user ->
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(user.fullName, style = MaterialTheme.typography.titleMedium)
                    Text(user.email, style = MaterialTheme.typography.bodySmall)
                }
                if (!user.isActive) StatusChip("Đã khoá", ChipTone.Danger)
                else if (user.lockedUntil != null) StatusChip("Tạm khoá đăng nhập", ChipTone.Warning)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Role.entries) { role ->
                    FilterChip(selected = user.role == role, onClick = { if (user.role != role) vm.setRole(user, role) },
                        label = { Text(role.name) })
                }
            }
            Row {
                OutlinedButton(onClick = { vm.toggleActive(user) }) { Text(if (user.isActive) "Khoá tài khoản" else "Mở khoá") }
                if (user.lockedUntil != null) TextButton(onClick = { vm.unlock(user) }) { Text("Gỡ khoá đăng nhập") }
            }
        }
    }
}

// ------------------------------------------------------------------ Rides
@Composable
internal fun AdminRidesRoute(onBack: () -> Unit) {
    val vm: AdminRidesViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var showCreate by rememberSaveable { mutableStateOf(false) }
    if (showCreate) CreateRideDialog(onDismiss = { showCreate = false }) { vm.create(it); showCreate = false }
    AdminList("Trò chơi", state, onBack, vm::messageShown, vm::refresh, header = {
        item { OutlinedButton(onClick = { showCreate = true }) { Text("+ Thêm trò chơi") } }
    }) { ride ->
        SectionCard {
            Text(ride.name, style = MaterialTheme.typography.titleMedium)
            Text("${ride.zone} • ${ride.capacityPerRun} người/lượt • ${formatVnd(ride.price)} • chờ ${ride.waitingCount}")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RideStatus.entries) { status ->
                    FilterChip(selected = ride.status == status, onClick = { vm.setStatus(ride, status) },
                        label = { Text(status.name) })
                }
            }
            TextButton(onClick = { vm.generateSlots(ride, parkToday().plusDays(7)) }) {
                Text("Tạo khung giờ ngày ${parkToday().plusDays(7).display()}")
            }
        }
    }
}

@Composable
private fun CreateRideDialog(onDismiss: () -> Unit, onCreate: (NewRide) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var zone by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable { mutableStateOf("5") }
    var capacity by rememberSaveable { mutableStateOf("20") }
    var price by rememberSaveable { mutableStateOf("0") }
    val valid = name.isNotBlank() && duration.toIntOrNull() in 1..240 && capacity.toIntOrNull() in 1..1000 &&
        price.toLongOrNull()?.let { it >= 0 } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm trò chơi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ParkTextField(name, { name = it.take(120) }, "Tên")
                ParkTextField(zone, { zone = it.take(60) }, "Khu vực")
                ParkTextField(duration, { duration = it.filter(Char::isDigit).take(3) }, "Thời lượng (phút)", keyboardType = KeyboardType.Number)
                ParkTextField(capacity, { capacity = it.filter(Char::isDigit).take(4) }, "Sức chứa/lượt", keyboardType = KeyboardType.Number)
                ParkTextField(price, { price = it.filter(Char::isDigit).take(8) }, "Phí (đ)", keyboardType = KeyboardType.Number)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onCreate(NewRide(name, "", zone, duration.toInt(), capacity.toInt(), price.toLong(), null))
            }) { Text("Thêm") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

// ------------------------------------------------------------------ Ticket types
@Composable
internal fun AdminTicketTypesRoute(onBack: () -> Unit) {
    val vm: AdminTicketTypesViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    AdminList("Loại vé", state, onBack, vm::messageShown, vm::refresh, header = {
        item {
            SectionCard {
                Text("Thêm loại vé", style = MaterialTheme.typography.titleMedium)
                ParkTextField(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '_' }.take(32) }, "Mã (VD: SENIOR)")
                ParkTextField(name, { name = it.take(120) }, "Tên")
                ParkTextField(price, { price = it.filter(Char::isDigit).take(9) }, "Giá (đ)", keyboardType = KeyboardType.Number)
                OutlinedButton(
                    enabled = code.length >= 2 && name.isNotBlank() && (price.toLongOrNull() ?: 0) > 0,
                    onClick = { vm.create(code, name, price.toLong()); code = ""; name = ""; price = "" },
                ) { Text("Thêm") }
            }
        }
    }) { type ->
        var newPrice by rememberSaveable(type.id) { mutableStateOf(type.price.toString()) }
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${type.name} (${type.code})", style = MaterialTheme.typography.titleMedium)
                    Text(formatVnd(type.price))
                }
                Switch(checked = type.isActive, onCheckedChange = { vm.toggle(type) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParkTextField(newPrice, { newPrice = it.filter(Char::isDigit).take(9) }, "Giá mới",
                    keyboardType = KeyboardType.Number, modifier = Modifier.weight(1f))
                TextButton(
                    enabled = (newPrice.toLongOrNull() ?: 0) > 0 && newPrice.toLongOrNull() != type.price,
                    onClick = { vm.setPrice(type, newPrice.toLong()) },
                ) { Text("Lưu") }
            }
        }
    }
}

// ------------------------------------------------------------------ Schedules
@Composable
internal fun AdminSchedulesRoute(onBack: () -> Unit) {
    val vm: AdminSchedulesViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    AdminList("Lịch hoạt động", state, onBack, vm::messageShown, vm::refresh) { day ->
        var open by rememberSaveable(day.day.toString()) { mutableStateOf(day.openTime) }
        var close by rememberSaveable(day.day.toString()) { mutableStateOf(day.closeTime) }
        val timeOk = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").let { it.matches(open) && it.matches(close) } && open < close
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(day.day.display(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (day.isClosed) StatusChip("Đóng cửa", ChipTone.Danger)
                else if (day.isDefault) StatusChip("Mặc định", ChipTone.Neutral)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkTextField(open, { open = it.take(5) }, "Mở", modifier = Modifier.weight(1f))
                ParkTextField(close, { close = it.take(5) }, "Đóng", modifier = Modifier.weight(1f))
            }
            Row {
                TextButton(enabled = timeOk, onClick = { vm.save(day.day, open, close, false) }) { Text("Lưu giờ mở cửa") }
                TextButton(enabled = timeOk, onClick = { vm.save(day.day, open, close, !day.isClosed) }) {
                    Text(if (day.isClosed) "Mở lại" else "Đóng cửa ngày này")
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Audit
private val AUDIT_FILTERS = listOf(
    null, "LOGIN_FAILED", "ACCOUNT_LOCKED", "REFRESH_TOKEN_REUSE", "QR_SCAN_REJECTED", "QR_SCAN_OK", "ROLE_CHANGED",
)

@Composable
internal fun AdminAuditRoute(onBack: () -> Unit) {
    val vm: AdminAuditViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    AdminList("Nhật ký bảo mật", state, onBack, vm::messageShown, vm::refresh, header = {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AUDIT_FILTERS) { f ->
                    FilterChip(selected = filter == f, onClick = { vm.setFilter(f) }, label = { Text(f ?: "Tất cả") })
                }
            }
        }
    }) { entry ->
        val danger = entry.action in setOf("LOGIN_FAILED", "ACCOUNT_LOCKED", "REFRESH_TOKEN_REUSE", "QR_SCAN_REJECTED")
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.action, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                StatusChip(entry.createdAt.displayDateTime(), if (danger) ChipTone.Danger else ChipTone.Neutral)
            }
            Text("user=${entry.userId ?: "-"} ip=${entry.ip ?: "-"}", style = MaterialTheme.typography.bodySmall)
            if (entry.detail.isNotBlank()) Text(entry.detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
