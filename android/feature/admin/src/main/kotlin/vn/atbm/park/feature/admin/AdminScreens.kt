package vn.atbm.park.feature.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.data.NewRide
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.HeroBannerCard
import vn.atbm.park.core.designsystem.component.IconBadge
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatMetricCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayDateTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role

@Composable
private fun <T> AdminList(
    title: String,
    subtitle: String? = null,
    state: AdminListState<T>,
    onBack: () -> Unit,
    onMessageShown: () -> Unit,
    onRetry: () -> Unit,
    header: LazyListScope.() -> Unit = {},
    item: @Composable (T) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); onMessageShown() } }
    ParkScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(state.error, onRetry = onRetry) }
            header()
            items(state.items) { item(it) }
        }
    }
}

private fun Role.labelVi(): String = when (this) {
    Role.VISITOR -> "Khách tham quan"
    Role.STAFF -> "Nhân viên"
    Role.ADMIN -> "Quản lý"
}

private fun RideStatus.labelVi(): String = when (this) {
    RideStatus.OPEN -> "Đang mở"
    RideStatus.CLOSED -> "Tạm đóng"
    RideStatus.MAINTENANCE -> "Bảo trì"
}

// ------------------------------------------------------------------ Dashboard
internal enum class AdminSection(val title: String, val subtitle: String, val icon: ImageVector, val tone: ChipTone) {
    Users("Tài khoản & phân quyền", "Đổi vai trò nhân viên, khoá hoặc mở khoá tài khoản", Icons.Filled.Group, ChipTone.Info),
    Rides("Trò chơi & lịch chơi", "Thêm trò chơi mới, đổi trạng thái và mở khung giờ", Icons.Filled.Attractions, ChipTone.Warning),
    TicketTypes("Hạng vé tham quan", "Điều chỉnh giá vé và bật hoặc tắt mở bán", Icons.Filled.ConfirmationNumber, ChipTone.Success),
    Schedules("Giờ mở cửa công viên", "Thiết lập lịch hoạt động và ngày nghỉ bảo trì", Icons.Filled.CalendarMonth, ChipTone.Neutral),
    Audit("Nhật ký hoạt động", "Xem lịch sử đăng nhập, đổi quyền và soát vé tại cổng", Icons.Filled.History, ChipTone.Danger),
}

@Composable
internal fun AdminDashboardRoute(onBack: () -> Unit, onOpen: (AdminSection) -> Unit) {
    val vm: AdminDashboardViewModel = hiltViewModel()
    val stats by vm.stats.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }
    ParkScaffold(
        title = "Quản lý công viên",
        subtitle = "Tổng quan vận hành trong ngày",
        onBack = onBack,
        actions = {
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                val s = stats?.getOrNull()
                val err = stats?.exceptionOrNull()?.message
                val onHero = ParkTheme.colors.onHero
                HeroBannerCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("DOANH THU HÔM NAY", style = MaterialTheme.typography.labelSmall, color = onHero.copy(alpha = 0.85f))
                        Surface(color = Color.White.copy(alpha = 0.18f), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                parkToday().display(),
                                style = MaterialTheme.typography.labelSmall,
                                color = onHero,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Text(
                        s?.let { formatVnd(it.revenueToday) } ?: (err ?: "Đang tải..."),
                        style = MaterialTheme.typography.headlineLarge,
                        color = onHero,
                    )
                    if (s != null) {
                        Text(
                            "Tổng cộng ${s.users} thành viên đã đăng ký",
                            style = MaterialTheme.typography.bodySmall,
                            color = onHero.copy(alpha = 0.88f),
                        )
                    }
                }
            }

            stats?.getOrNull()?.let { s ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatMetricCard(
                                label = "Khách vào cổng",
                                value = "${s.visitorsToday}",
                                subtitle = "Lượt khách hôm nay",
                                icon = Icons.Filled.People,
                                tone = ChipTone.Success,
                                modifier = Modifier.weight(1f),
                            )
                            StatMetricCard(
                                label = "Vé bán ra",
                                value = "${s.ticketsSoldToday}",
                                subtitle = "Đã mua hôm nay",
                                icon = Icons.Filled.ConfirmationNumber,
                                tone = ChipTone.Info,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatMetricCard(
                                label = "Trò chơi mở",
                                value = "${s.ridesOpen}",
                                subtitle = "Đang đón khách",
                                icon = Icons.Filled.Attractions,
                                tone = ChipTone.Warning,
                                modifier = Modifier.weight(1f),
                            )
                            StatMetricCard(
                                label = "Đang xếp hàng",
                                value = "${s.waitingInQueues}",
                                subtitle = "Khách chờ tới lượt",
                                icon = Icons.Filled.Groups,
                                tone = ChipTone.Info,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            item {
                Text("Danh mục quản lý", style = MaterialTheme.typography.titleMedium)
            }

            items(AdminSection.entries) { section ->
                val palette = section.tone.resolveColors()
                SectionCard(onClick = { onOpen(section) }) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = section.icon,
                            containerColor = palette.container,
                            contentColor = palette.content,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(section.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                section.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
    AdminList(
        title = "Tài khoản & phân quyền",
        subtitle = "${state.items.size} thành viên",
        state = state,
        onBack = onBack,
        onMessageShown = vm::messageShown,
        onRetry = vm::refresh,
        header = {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ParkTextField(
                        value = search,
                        onValueChange = vm::onSearch,
                        label = "Tìm theo email hoặc họ tên",
                        leadingIcon = Icons.Filled.Search,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = vm::refresh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) { Text("Tìm") }
                }
            }
        },
    ) { user ->
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(user.fullName, style = MaterialTheme.typography.titleMedium)
                    Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when {
                    !user.isActive -> StatusChip("Đã khoá", ChipTone.Danger)
                    user.lockedUntil != null -> StatusChip("Tạm khoá đăng nhập", ChipTone.Warning)
                    else -> StatusChip("Đang hoạt động", ChipTone.Success)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Role.entries) { role ->
                    FilterChip(
                        selected = user.role == role,
                        onClick = { if (user.role != role) vm.setRole(user, role) },
                        label = { Text(role.labelVi()) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.toggleActive(user) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (user.isActive) "Khoá tài khoản" else "Mở khoá tài khoản")
                }
                if (user.lockedUntil != null) {
                    TextButton(
                        onClick = { vm.unlock(user) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Cho phép đăng nhập lại") }
                }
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
    AdminList(
        title = "Quản lý trò chơi",
        subtitle = "${state.items.size} trò chơi",
        state = state,
        onBack = onBack,
        onMessageShown = vm::messageShown,
        onRetry = vm::refresh,
        header = {
            item {
                PrimaryButton(
                    text = "Thêm trò chơi mới",
                    onClick = { showCreate = true },
                    leadingIcon = Icons.Filled.Add,
                )
            }
        },
    ) { ride ->
        SectionCard {
            Text(ride.name, style = MaterialTheme.typography.titleLarge)
            Text(
                "${ride.zone} • ${ride.capacityPerRun} chỗ/lượt • ${if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price)} • ${ride.crowdLevel.label}" +
                    if (ride.requiresBooking) " • Đặt khung giờ" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RideStatus.entries) { status ->
                    FilterChip(
                        selected = ride.status == status,
                        onClick = { vm.setStatus(ride, status) },
                        label = { Text(status.labelVi()) },
                    )
                }
            }
            if (ride.requiresBooking) {
                OutlinedButton(
                    onClick = { vm.generateSlots(ride, parkToday().plusDays(7)) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.CalendarMonth, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mở khung giờ ngày ${parkToday().plusDays(7).display()}")
                }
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
        title = { Text("Thêm trò chơi mới") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkTextField(name, { name = it.take(120) }, "Tên trò chơi")
                ParkTextField(zone, { zone = it.take(60) }, "Khu vực")
                ParkTextField(duration, { duration = it.filter(Char::isDigit).take(3) }, "Thời lượng mỗi lượt (phút)", keyboardType = KeyboardType.Number)
                ParkTextField(capacity, { capacity = it.filter(Char::isDigit).take(4) }, "Số chỗ mỗi lượt", keyboardType = KeyboardType.Number)
                ParkTextField(price, { price = it.filter(Char::isDigit).take(8) }, "Giá vé lượt chơi (đ)", keyboardType = KeyboardType.Number)
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onCreate(NewRide(name, "", zone, duration.toInt(), capacity.toInt(), price.toLong(), null))
                },
            ) { Text("Thêm", fontWeight = FontWeight.Bold) }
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
    AdminList(
        title = "Hạng vé tham quan",
        subtitle = "Bảng giá & trạng thái mở bán",
        state = state,
        onBack = onBack,
        onMessageShown = vm::messageShown,
        onRetry = vm::refresh,
        header = {
            item {
                SectionCard {
                    Text("Thêm hạng vé mới", style = MaterialTheme.typography.titleMedium)
                    ParkTextField(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '_' }.take(32) }, "Mã viết tắt (VD: GIA_DINH)")
                    ParkTextField(name, { name = it.take(120) }, "Tên hạng vé")
                    ParkTextField(price, { price = it.filter(Char::isDigit).take(9) }, "Giá vé (đ)", keyboardType = KeyboardType.Number)
                    PrimaryButton(
                        text = "Tạo hạng vé",
                        enabled = code.length >= 2 && name.isNotBlank() && (price.toLongOrNull() ?: 0) > 0,
                        onClick = { vm.create(code, name, price.toLong()); code = ""; name = ""; price = "" },
                        leadingIcon = Icons.Filled.Add,
                    )
                }
            }
        },
    ) { type ->
        var newPrice by rememberSaveable(type.id) { mutableStateOf(type.price.toString()) }
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(type.name, style = MaterialTheme.typography.titleMedium)
                    Text(formatVnd(type.price), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                Switch(checked = type.isActive, onCheckedChange = { vm.toggle(type) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkTextField(
                    value = newPrice,
                    onValueChange = { newPrice = it.filter(Char::isDigit).take(9) },
                    label = "Giá vé mới (đ)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    enabled = (newPrice.toLongOrNull() ?: 0) > 0 && newPrice.toLongOrNull() != type.price,
                    onClick = { vm.setPrice(type, newPrice.toLong()) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 52.dp),
                ) { Text("Lưu giá") }
            }
        }
    }
}

// ------------------------------------------------------------------ Schedules
@Composable
internal fun AdminSchedulesRoute(onBack: () -> Unit) {
    val vm: AdminSchedulesViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    AdminList(
        title = "Giờ mở cửa",
        subtitle = "Lịch đón khách theo từng ngày",
        state = state,
        onBack = onBack,
        onMessageShown = vm::messageShown,
        onRetry = vm::refresh,
    ) { day ->
        var open by rememberSaveable(day.day.toString()) { mutableStateOf(day.openTime) }
        var close by rememberSaveable(day.day.toString()) { mutableStateOf(day.closeTime) }
        val timeOk = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").let { it.matches(open) && it.matches(close) } && open < close
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(day.day.display(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                when {
                    day.isClosed -> StatusChip("Đóng cửa", ChipTone.Danger)
                    day.isDefault -> StatusChip("Khung giờ thường", ChipTone.Neutral)
                    else -> StatusChip("Giờ riêng", ChipTone.Success)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ParkTextField(open, { open = it.take(5) }, "Giờ mở cửa (08:00)", modifier = Modifier.weight(1f))
                ParkTextField(close, { close = it.take(5) }, "Giờ đóng cửa (21:00)", modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = timeOk,
                    onClick = { vm.save(day.day, open, close, false) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Lưu giờ mở cửa") }
                TextButton(
                    enabled = timeOk,
                    onClick = { vm.save(day.day, open, close, !day.isClosed) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        if (day.isClosed) "Mở cửa trở lại" else "Nghỉ ngày này",
                        color = if (day.isClosed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Activity logs
private val AUDIT_FILTERS: List<Pair<String?, String>> = listOf(
    null to "Tất cả",
    "LOGIN_FAILED" to "Nhập sai mật khẩu",
    "ACCOUNT_LOCKED" to "Tạm khoá tài khoản",
    "REFRESH_TOKEN_REUSE" to "Đăng nhập bất thường",
    "QR_SCAN_REJECTED" to "Vé bị từ chối",
    "QR_SCAN_OK" to "Qua cổng thành công",
    "ROLE_CHANGED" to "Thay đổi quyền",
)

private fun auditActionTitle(action: String): String = when (action) {
    "LOGIN_FAILED" -> "Nhập sai mật khẩu đăng nhập"
    "LOGIN_OK", "LOGIN_SUCCESS" -> "Đăng nhập thành công"
    "REGISTER" -> "Đăng ký tài khoản mới"
    "ACCOUNT_LOCKED" -> "Tạm khoá đăng nhập do nhập sai nhiều lần"
    "ACCOUNT_UNLOCKED" -> "Mở khoá đăng nhập tài khoản"
    "REFRESH_TOKEN_REUSE" -> "Phát hiện phiên đăng nhập bất thường"
    "PASSWORD_CHANGED", "PASSWORD_RESET" -> "Đổi mật khẩu tài khoản"
    "QR_SCAN_REJECTED" -> "Vé không hợp lệ tại cổng soát vé"
    "QR_SCAN_OK" -> "Soát vé qua cổng thành công"
    "ROLE_CHANGED" -> "Cập nhật vai trò thành viên"
    else -> AUDIT_FILTERS.firstOrNull { it.first == action }?.second ?: "Hoạt động hệ thống"
}

@Composable
internal fun AdminAuditRoute(onBack: () -> Unit) {
    val vm: AdminAuditViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    AdminList(
        title = "Nhật ký hoạt động",
        subtitle = "Theo dõi các sự kiện quan trọng trong công viên",
        state = state,
        onBack = onBack,
        onMessageShown = vm::messageShown,
        onRetry = vm::refresh,
        header = {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AUDIT_FILTERS) { (code, label) ->
                        FilterChip(
                            selected = filter == code,
                            onClick = { vm.setFilter(code) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
    ) { entry ->
        val danger = entry.action in setOf("LOGIN_FAILED", "ACCOUNT_LOCKED", "REFRESH_TOKEN_REUSE", "QR_SCAN_REJECTED")
        val tone = when {
            danger -> ChipTone.Danger
            entry.action == "QR_SCAN_OK" -> ChipTone.Success
            else -> ChipTone.Info
        }
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    auditActionTitle(entry.action),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                StatusChip(entry.createdAt.displayDateTime(), tone)
            }
            val meta = buildList {
                entry.userId?.let { add("Thành viên #$it") }
                entry.ip?.takeIf { it.isNotBlank() }?.let { add("Kết nối từ $it") }
            }.joinToString("  •  ")
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (entry.detail.isNotBlank()) {
                Text(entry.detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
