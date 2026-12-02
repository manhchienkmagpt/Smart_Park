package vn.atbm.park.feature.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideSlot
import vn.atbm.park.core.model.RideStatus
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class RideDetailUiState(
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
internal class RideDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RideRepository,
) : ViewModel() {
    private val rideId = savedStateHandle.toRoute<RideDetailDestination>().rideId
    private val _uiState = MutableStateFlow(RideDetailUiState())
    val uiState: StateFlow<RideDetailUiState> = _uiState.asStateFlow()
    private val bookingKeys = mutableMapOf<Long, String>()

    init {
        viewModelScope.launch {
            repository.ride(rideId)
                .onSuccess { ride -> _uiState.update { it.copy(ride = ride) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
        }
        loadSlots(parkToday())
    }

    private var slotsJob: Job? = null

    fun loadSlots(day: LocalDate) {
        // Huỷ request của ngày trước: kết quả cũ về muộn không được ghi đè ngày đang chọn
        slotsJob?.cancel()
        _uiState.update { it.copy(day = day, slots = emptyList(), loadingSlots = true, error = null) }
        slotsJob = viewModelScope.launch {
            val result = repository.slots(rideId, day)
            _uiState.update {
                if (it.day != day) it
                else it.copy(loadingSlots = false, slots = result.getOrDefault(emptyList()), error = result.exceptionOrNull()?.message)
            }
        }
    }

    fun book(slot: RideSlot) {
        val key = bookingKeys.getOrPut(slot.id) { UUID.randomUUID().toString() }
        _uiState.update { it.copy(busySlotId = slot.id, error = null) }
        viewModelScope.launch {
            repository.book(slot.id, key)
                .onSuccess {
                    bookingKeys.remove(slot.id)
                    _uiState.update { s -> s.copy(message = "Đã đặt lượt ${it.startAt.displayTime()} — xem tại Lượt chơi của tôi") }
                    loadSlots(_uiState.value.day)
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(busySlotId = null) }
        }
    }

    fun joinQueue() {
        _uiState.update { it.copy(joiningQueue = true, error = null) }
        viewModelScope.launch {
            repository.joinQueue(rideId)
                .onSuccess { e -> _uiState.update { it.copy(message = "Đã vào hàng chờ, vị trí #${e.position ?: "-"}") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(joiningQueue = false) }
        }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }
}

@Composable
internal fun RideDetailRoute(onBack: () -> Unit) {
    val vm: RideDetailViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }
    val ride = s.ride
    ParkScaffold(ride?.name ?: "Trò chơi", onBack = onBack, snackbarHostState = snackbar) { padding ->
        if (ride == null) {
            if (s.error != null) ErrorBanner(s.error, Modifier.padding(padding).padding(16.dp)) else LoadingBox(Modifier.padding(padding))
            return@ParkScaffold
        }
        val open = ride.status == RideStatus.OPEN
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AsyncImage(ride.imageUrl, ride.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large))
            }
            item {
                SectionCard {
                    Text(ride.description)
                    Text("Khu vực: ${ride.zone}")
                    ride.minHeightCm?.let { Text("Chiều cao tối thiểu: $it cm") }
                    Text("Thời lượng ${ride.durationMinutes} phút • ${ride.capacityPerRun} người/lượt")
                    Text("Phí: ${if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price)}", style = MaterialTheme.typography.titleMedium)
                }
            }
            item {
                SectionCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text("Xếp hàng ảo", style = MaterialTheme.typography.titleMedium)
                    Text("${ride.waitingCount} người đang chờ • ~${ride.estimatedWaitMinutes} phút. Cần check-in cổng trước.")
                    PrimaryButton("Vào hàng chờ", vm::joinQueue, enabled = open, loading = s.joiningQueue)
                }
            }
            item {
                Text("Đặt lịch theo khung giờ", style = MaterialTheme.typography.titleMedium)
                val today = parkToday()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items((0L..6L).map { today.plusDays(it) }) { day ->
                        FilterChip(selected = day == s.day, onClick = { vm.loadSlots(day) },
                            label = { Text(if (day == today) "Hôm nay" else day.display().take(5)) })
                    }
                }
            }
            item { ErrorBanner(s.error) }
            if (s.loadingSlots) item { LoadingBox(Modifier.fillMaxWidth().padding(24.dp)) }
            else if (s.slots.isEmpty()) item { Text("Không còn khung giờ trong ngày này", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(s.slots, key = { it.id }) { slot ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${slot.startAt.displayTime()} – ${slot.endAt.displayTime()}",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("Còn ${slot.available}/${slot.capacity}")
                    }
                    OutlinedButton(
                        onClick = { vm.book(slot) },
                        enabled = open && slot.available > 0 && s.busySlotId == null,
                    ) { Text(if (s.busySlotId == slot.id) "Đang đặt..." else "Đặt lượt này") }
                }
            }
        }
    }
}
