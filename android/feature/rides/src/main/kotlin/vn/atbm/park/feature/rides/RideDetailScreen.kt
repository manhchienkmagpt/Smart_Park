package vn.atbm.park.feature.rides

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.IconBadge
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.RideBannerImage
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideSlot
import vn.atbm.park.core.model.RideStatus

data class RideDetailUiState(
    val partySize: Int = 1,
    val vip: Boolean = false,
    val vipAvailable: Int = 0,
    val walletBalance: Long? = null,
    val openQr: Long? = null,
    val ride: Ride? = null,
    val day: LocalDate = parkToday(),
    val slots: List<RideSlot> = emptyList(),
    val loadingSlots: Boolean = false,
    val busySlotId: Long? = null,
    val joiningQueue: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
internal class RideDetailViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RideRepository,
    private val tickets: vn.atbm.park.core.data.TicketRepository,
    private val wallet: vn.atbm.park.core.data.WalletRepository,
    private val session: vn.atbm.park.core.data.SessionRepository,
) : ViewModel() {
    private val rideId = savedStateHandle.toRoute<RideDetailDestination>().rideId
    private val _uiState = MutableStateFlow(RideDetailUiState())
    val uiState: StateFlow<RideDetailUiState> = _uiState.asStateFlow()
    val visitor =
        (session.state.value as? vn.atbm.park.core.data.SessionState.SignedIn)?.user?.role ==
            vn.atbm.park.core.model.Role.VISITOR
    private var cachedTickets = listOf<vn.atbm.park.core.model.Ticket>()
    private var lastWalk: Boolean? = null
    private var queueKey = UUID.randomUUID().toString()
    private val bookingKeys = mutableMapOf<Long, String>()

    init {
        viewModelScope.launch {
            vn.atbm.park.core.data.ParkEvents.events.collect {
                repository.ride(rideId).onSuccess { ride ->
                    _uiState.update { it.copy(ride = ride) }
                }
                if (visitor) {
                    tickets.refreshTickets()
                    refreshWallet()
                }
            }
        }
        if (visitor) {
            refreshWallet()
            viewModelScope.launch {
                tickets.refreshTickets()
                tickets.tickets.collect { list ->
                    cachedTickets = list
                    _uiState.update { state ->
                        state.copy(
                            vipAvailable =
                                list.count {
                                    it.visitDate == state.day &&
                                        it.fastPassRemaining > 0 &&
                                        it.status.name in listOf("ISSUED", "CHECKED_IN")
                                }
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            repository
                .ride(rideId)
                .onSuccess { ride ->
                    _uiState.update { it.copy(ride = ride) }
                    if (ride.requiresBooking) loadSlots(parkToday())
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
        }
    }

    fun refreshWallet() {
        viewModelScope.launch {
            wallet.balance().onSuccess { b -> _uiState.update { it.copy(walletBalance = b) } }
        }
    }

    private var slotsJob: Job? = null

    fun loadSlots(day: LocalDate) {
        // Huỷ request của ngày trước: kết quả cũ về muộn không được ghi đè ngày đang chọn
        slotsJob?.cancel()
        _uiState.update {
            it.copy(
                day = day,
                vip = false,
                vipAvailable =
                    cachedTickets.count { t ->
                        t.visitDate == day &&
                            t.fastPassRemaining > 0 &&
                            t.status.name in listOf("ISSUED", "CHECKED_IN")
                    },
                slots = emptyList(),
                loadingSlots = true,
                error = null,
            )
        }
        slotsJob =
            viewModelScope.launch {
                val result = repository.slots(rideId, day)
                _uiState.update {
                    if (it.day != day) it
                    else
                        it.copy(
                            loadingSlots = false,
                            slots = result.getOrDefault(emptyList()),
                            error = result.exceptionOrNull()?.message,
                        )
                }
            }
    }

    fun updateParty(count: Int, vip: Boolean) {
        bookingKeys.clear()
        queueKey = UUID.randomUUID().toString()
        _uiState.update { it.copy(partySize = count, vip = vip && it.vipAvailable >= count) }
    }

    fun qrOpened() {
        _uiState.update { it.copy(openQr = null) }
    }

    fun book(slot: RideSlot) {
        val s = _uiState.value
        val key = bookingKeys.getOrPut(slot.id) { UUID.randomUUID().toString() }
        _uiState.update { it.copy(busySlotId = slot.id, error = null) }
        viewModelScope.launch {
            repository
                .book(slot.id, key, s.partySize, s.vip)
                .onSuccess {
                    bookingKeys.remove(slot.id)
                    _uiState.update { s ->
                        s.copy(
                            message =
                                "Đã đặt suất ${it.startAt.displayTime()} — xem tại Lượt chơi của tôi"
                        )
                    }
                    refreshWallet()
                    loadSlots(_uiState.value.day)
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(busySlotId = null) }
        }
    }

    fun joinQueue(walk: Boolean) {
        if (walk != lastWalk) queueKey = UUID.randomUUID().toString()
        lastWalk = walk
        val s = _uiState.value
        _uiState.update { it.copy(joiningQueue = true, error = null) }
        viewModelScope.launch {
            repository
                .joinQueue(rideId, queueKey, s.partySize, s.vip, walk)
                .onSuccess { e ->
                    queueKey = UUID.randomUUID().toString()
                    refreshWallet()
                    _uiState.update {
                        it.copy(
                            openQr = if (walk) e.id else null,
                            message = if (walk) null else "Đã đăng ký lượt chơi",
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(joiningQueue = false) }
        }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }
}

@Composable
private fun InfoPill(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(value, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
internal fun RideDetailRoute(
    onBack: () -> Unit,
    onOpenMyRides: (() -> Unit)? = null,
    onWalkQr: (Long) -> Unit,
) {
    val vm: RideDetailViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    var topUpAmount by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(s.openQr) {
        s.openQr?.let {
            vm.qrOpened()
            onWalkQr(it)
        }
    }
    topUpAmount?.let { amount ->
        vn.atbm.park.feature.wallet.PaymentFlow(
            amount = amount,
            close = {
                topUpAmount = null
                vm.refreshWallet()
            },
            success = {
                topUpAmount = null
                vm.refreshWallet()
            },
        )
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let { msg ->
            vn.atbm.park.core.designsystem.component
                .LucianToastVisuals(
                    message = msg,
                    actionLabel = if (onOpenMyRides != null) "Xem lượt" else null,
                    onAction = onOpenMyRides,
                )
                .let { snackbar.showSnackbar(it) }
            vm.messageShown()
        }
    }
    val ride = s.ride
    ParkScaffold(
        title = ride?.name ?: "Trò chơi",
        subtitle = ride?.zone,
        onBack = onBack,
        snackbarHostState = snackbar,
    ) { padding ->
        if (ride == null) {
            if (s.error != null) ErrorBanner(s.error, Modifier.padding(padding).padding(16.dp))
            else LoadingBox(Modifier.padding(padding))
            return@ParkScaffold
        }
        val open = ride.status == RideStatus.OPEN
        val (statusLabel, statusTone) = ride.status.label()
        val (crowdLabel, crowdTone) = ride.crowdLevel.chip()
        val ext = ParkTheme.colors
        val totalCost = if (s.vip) 0L else ride.price * s.partySize
        val currentBalance = s.walletBalance
        val shortfall =
            if (currentBalance != null && totalCost > currentBalance) totalCost - currentBalance
            else 0L

        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Box(
                    Modifier.fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.large)
                        .background(Brush.linearGradient(listOf(ext.heroStart, ext.heroEnd)))
                ) {
                    RideBannerImage(
                        rideName = ride.name,
                        imageUrl = ride.imageUrl,
                        modifier = Modifier.fillMaxSize(),
                    )
                    StatusChip(
                        statusLabel,
                        statusTone,
                        Modifier.align(Alignment.TopStart).padding(12.dp),
                    )
                    if (open) {
                        StatusChip(
                            crowdLabel,
                            crowdTone,
                            Modifier.align(Alignment.TopEnd).padding(12.dp),
                        )
                    }
                }
            }

            item {
                SectionCard {
                    if (ride.description.isNotBlank()) {
                        Text(ride.description, style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InfoPill(Icons.Filled.Place, "Khu vực", ride.zone, Modifier.weight(1f))
                        InfoPill(
                            Icons.Filled.Payments,
                            "Phí lượt chơi",
                            if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price),
                            Modifier.weight(1f),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InfoPill(
                            Icons.Filled.AccessTime,
                            "Thời lượng",
                            "${ride.durationMinutes} phút • ${ride.capacityPerRun} chỗ",
                            Modifier.weight(1f),
                        )
                        InfoPill(
                            Icons.Filled.Groups,
                            "Tình trạng khách",
                            if (open) crowdLabel else statusLabel,
                            Modifier.weight(1f),
                        )
                    }
                    ride.minHeightCm?.let { cm ->
                        InfoPill(
                            Icons.Filled.Straighten,
                            "Chiều cao tối thiểu",
                            "Từ $cm cm",
                            Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (!vm.visitor) return@LazyColumn

            // Trường hợp 1: Trò chơi miễn phí & không cần đặt chỗ trước
            if (!ride.requiresBooking && ride.price == 0L) {
                item {
                    SectionCard(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconBadge(icon = Icons.Filled.Groups)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Miễn phí cùng vé vào cổng",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    if (open) "Tình trạng hiện tại: $crowdLabel — Vào chơi tự do không cần đặt chỗ hay quét mã QR."
                                    else "Trò chơi hiện đang $statusLabel.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                return@LazyColumn
            }

            // Trường hợp 2 & 3: Trò chơi có phí hoặc cần đặt khung giờ cố định
            item {
                SectionCard {
                    Text("Số người chơi", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            { vm.updateParty(s.partySize - 1, s.vip) },
                            enabled = s.partySize > 1,
                        ) {
                            Text("−")
                        }
                        Text("  ${s.partySize} người  ")
                        OutlinedButton(
                            { vm.updateParty(s.partySize + 1, s.vip) },
                            enabled = s.partySize < ride.capacityPerRun,
                        ) {
                            Text("+")
                        }
                    }
                    if (ride.price > 0L) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Switch(
                                s.vip,
                                { vm.updateParty(s.partySize, it) },
                                enabled = s.vipAvailable >= s.partySize,
                            )
                            Text(" Dùng Fast-Pass • ${s.vipAvailable} vé")
                        }
                        Text(
                            if (s.vip) "Tổng phí: 0 ₫ (Miễn phí bằng VIP)"
                            else "Tổng phí: ${formatVnd(totalCost)}",
                            fontWeight = FontWeight.SemiBold,
                        )
                        currentBalance?.let { bal ->
                            Text(
                                "Số dư ví hiện tại: ${formatVnd(bal)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (shortfall > 0L) {
                item {
                    SectionCard(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    ) {
                        Text(
                            "Số dư ví thiếu ${formatVnd(shortfall)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Nạp nhanh qua VietQR để hoàn tất mua lượt chơi ngay tại đây.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val charge = maxOf(10_000L, shortfall)
                        PrimaryButton(
                            text = "Nạp nhanh ${formatVnd(charge)} qua VietQR",
                            onClick = { topUpAmount = charge },
                        )
                    }
                }
            }

            if (!ride.requiresBooking && ride.price > 0L) {
                item {
                    SectionCard(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconBadge(icon = Icons.Filled.Payments)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Mua vé lượt trò chơi",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    "Dùng linh hoạt bất kỳ lúc nào trong ngày hôm nay. Có thể huỷ hoàn tiền trước khi quét QR.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        PrimaryButton(
                            text =
                                if (open) "Mua lượt chơi • Nhận QR"
                                else "Trò chơi đang tạm đóng",
                            onClick = { vm.joinQueue(walk = true) },
                            enabled = open && shortfall == 0L,
                            loading = s.joiningQueue,
                        )
                    }
                }
                item { ErrorBanner(s.error) }
                return@LazyColumn
            }

            // Trường hợp 3: Trò chơi theo suất giờ cố định (requiresBooking = true)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Chọn khung giờ cố định", style = MaterialTheme.typography.titleMedium)
                    val today = parkToday()
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items((0L..6L).map { today.plusDays(it) }) { day ->
                            val selected = day == s.day
                            Surface(
                                onClick = { vm.loadSlots(day) },
                                shape = RoundedCornerShape(14.dp),
                                color =
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface,
                                border =
                                    BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                            ) {
                                Column(
                                    Modifier.width(74.dp)
                                        .padding(vertical = 8.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        if (day == today) "Hôm nay" else "Ngày",
                                        style = MaterialTheme.typography.labelSmall,
                                        color =
                                            if (selected)
                                                MaterialTheme.colorScheme.onPrimary.copy(
                                                    alpha = 0.85f
                                                )
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        day.display().take(5),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color =
                                            if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { ErrorBanner(s.error) }

            if (s.loadingSlots) {
                item { LoadingBox(Modifier.fillMaxWidth().padding(24.dp)) }
            } else if (s.slots.isEmpty()) {
                item {
                    SectionCard {
                        Text(
                            "Không còn khung giờ mở đặt trước trong ngày ${s.day.display()}.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(s.slots, key = { it.id }) { slot ->
                val ratio =
                    if (slot.capacity > 0)
                        (slot.available.toFloat() / slot.capacity).coerceIn(0f, 1f)
                    else 0f
                val slotFull = slot.available < s.partySize
                SectionCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "${slot.startAt.displayTime()} – ${slot.endAt.displayTime()}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            StatusChip(
                                text =
                                    if (slotFull) "Hết chỗ"
                                    else "Còn ${slot.available}/${slot.capacity} chỗ",
                                tone =
                                    when {
                                        slotFull -> ChipTone.Danger
                                        ratio <= 0.25f -> ChipTone.Warning
                                        else -> ChipTone.Success
                                    },
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        OutlinedButton(
                            onClick = { vm.book(slot) },
                            enabled = open && !slotFull && s.busySlotId == null && shortfall == 0L,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                when {
                                    s.busySlotId == slot.id -> "Đang đặt..."
                                    slotFull -> "Đã đầy"
                                    else -> "Đặt suất"
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier =
                            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                    )
                }
            }
        }
    }
}
