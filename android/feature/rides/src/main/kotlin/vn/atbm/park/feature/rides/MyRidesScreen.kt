package vn.atbm.park.feature.rides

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.component.TicketPassCard
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.designsystem.displayDateTime
import vn.atbm.park.core.designsystem.displayTime
import vn.atbm.park.core.model.Booking
import vn.atbm.park.core.model.BookingStatus
import vn.atbm.park.core.model.QueueEntry
import vn.atbm.park.core.model.QueueStatus
import java.time.Instant
import javax.inject.Inject

data class MyRidesUiState(
    val bookings: List<Booking> = emptyList(),
    val queue: List<QueueEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
internal class MyRidesViewModel @Inject constructor(private val repository: RideRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(MyRidesUiState())
    val uiState: StateFlow<MyRidesUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val bookings = async { repository.bookings() }
            val queue = async { repository.myQueue() }
            val b = bookings.await()
            val q = queue.await()
            _uiState.update { prev ->
                MyRidesUiState(
                    bookings = b.getOrDefault(emptyList()),
                    queue = q.getOrDefault(emptyList()),
                    isLoading = false,
                    error = (b.exceptionOrNull() ?: q.exceptionOrNull())?.message,
                    message = prev.message,
                )
            }
        }
    }

    fun cancelBooking(id: Long) = act("Đã huỷ lượt đặt chỗ và hoàn tiền") { repository.cancelBooking(id).map { } }
    fun leaveQueue(id: Long) = act("Đã huỷ vé lượt và hoàn tiền về ví") { repository.leaveQueue(id) }
    fun messageShown() = _uiState.update { it.copy(message = null) }

    private fun act(successMsg: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            block()
                .onSuccess { _uiState.update { it.copy(message = successMsg) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            refresh()
        }
    }
}

@Composable
internal fun MyRidesRoute(onBack: () -> Unit, onBookingQr: (Long) -> Unit, onQueueQr: (Long) -> Unit) {
    val vm: MyRidesViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(vm) { vn.atbm.park.core.data.ParkEvents.events.collect { vm.refresh() } }
    val s by vm.uiState.collectAsStateWithLifecycle()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    ParkScaffold(
        title = "Lượt chơi của tôi",
        subtitle = "${s.queue.size} vé lượt • ${s.bookings.size} lịch đặt",
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                SegmentedButton(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text("Vé lượt đã mua (${s.queue.size})")
                }
                SegmentedButton(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) {
                    Text("Lịch đặt suất (${s.bookings.size})")
                }
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (s.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                item { ErrorBanner(s.error, onRetry = vm::refresh) }

                if (tabIndex == 0) {
                    if (s.queue.isEmpty() && !s.isLoading) {
                        item {
                            EmptyState(
                                title = "Chưa có vé lượt trò chơi nào",
                                message = "Mở chi tiết trò chơi tính phí để mua lượt chơi và nhận mã QR dùng trong ngày.",
                                icon = Icons.Filled.Groups,
                            )
                        }
                    }
                    items(s.queue, key = { "q${it.id}" }) { e ->
                        val isCalled = e.status == QueueStatus.CALLED
                        val isRidden = e.status == QueueStatus.RIDDEN
                        val tone = when {
                            isCalled -> ChipTone.Success
                            isRidden -> ChipTone.Neutral
                            else -> ChipTone.Info
                        }
                        TicketPassCard(
                            accentStripeColor = tone.resolveColors().content,
                            upperContent = {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "VÉ LƯỢT TRÒ CHƠI • #${e.id}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatusChip(
                                        text = when {
                                            isCalled -> "Sẵn sàng vào chơi"
                                            isRidden -> "Đã chơi"
                                            else -> "Đang chờ"
                                        },
                                        tone = tone,
                                    )
                                }
                                Text(e.rideName+" • ${e.partySize} khách"+if(e.isPriority)" VIP" else "", style = MaterialTheme.typography.titleLarge)
                                if (isCalled) {
                                    Text(
                                        "Hợp lệ cả ngày hôm nay — mở mã QR khi tới cổng trò chơi.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tone.resolveColors().content,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            },
                            stubContent = {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    if (isCalled) {
                                        Button(
                                            onClick = { onQueueQr(e.id) },
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Filled.QrCode2, null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Mở QR vào trò chơi", fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        Text(
                                            if (isRidden) "Vé lượt này đã được sử dụng" else "Vé lượt không còn hiệu lực",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (isCalled || e.status == QueueStatus.WAITING) {
                                        TextButton(
                                            onClick = { vm.leaveQueue(e.id) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text("Huỷ & hoàn tiền", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            },
                        )
                    }
                } else {
                    if (s.bookings.isEmpty() && !s.isLoading) {
                        item {
                            EmptyState(
                                title = "Chưa có lượt đặt trước",
                                message = "Chọn khung giờ trong trang chi tiết trò chơi để giữ chỗ trước.",
                                icon = Icons.AutoMirrored.Filled.EventNote,
                            )
                        }
                    }
                    items(s.bookings, key = { "b${it.id}" }) { b ->
                        val (label, tone) = when (b.status) {
                            BookingStatus.BOOKED -> "Đã đặt chỗ" to ChipTone.Info
                            BookingStatus.USED -> "Đã tham gia" to ChipTone.Success
                            BookingStatus.CANCELLED -> "Đã huỷ" to ChipTone.Neutral
                        }
                        val canUse = b.status == BookingStatus.BOOKED && b.endAt.isAfter(Instant.now())
                        SectionCard {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(b.rideName+" • ${b.partySize} khách"+if(b.isPriority)" VIP" else "", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                StatusChip(label, tone)
                            }
                            Text(
                                "Khung giờ: ${b.startAt.displayDateTime()} – ${b.endAt.displayTime()}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (canUse) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Button(
                                        onClick = { onBookingQr(b.id) },
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Filled.QrCode2, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Mở QR lượt chơi", fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(
                                        onClick = { vm.cancelBooking(b.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("Huỷ lượt", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
