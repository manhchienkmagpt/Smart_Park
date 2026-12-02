package vn.atbm.park.feature.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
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
            _uiState.update {
                MyRidesUiState(
                    bookings = b.getOrDefault(emptyList()), queue = q.getOrDefault(emptyList()), isLoading = false,
                    error = (b.exceptionOrNull() ?: q.exceptionOrNull())?.message,
                )
            }
        }
    }

    fun cancelBooking(id: Long) = act { repository.cancelBooking(id).map { } }
    fun leaveQueue(id: Long) = act { repository.leaveQueue(id) }

    private fun act(block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            block().onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            refresh()
        }
    }
}

@Composable
internal fun MyRidesRoute(onBack: () -> Unit, onBookingQr: (Long) -> Unit, onQueueQr: (Long) -> Unit) {
    val vm: MyRidesViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    ParkScaffold("Lượt chơi của tôi", onBack = onBack,
        actions = { IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") } }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }
            item { Text("Hàng chờ ảo", style = MaterialTheme.typography.titleMedium) }
            if (s.queue.isEmpty()) item { Text("Bạn chưa xếp hàng trò chơi nào", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(s.queue, key = { "q${it.id}" }) { e ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.rideName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (e.status == QueueStatus.CALLED) StatusChip("Đến lượt!", ChipTone.Success)
                        else StatusChip("Vị trí #${e.position ?: "-"}", ChipTone.Info)
                    }
                    if (e.status == QueueStatus.WAITING) Text("Ước tính ~${e.estimatedWaitMinutes ?: 0} phút")
                    e.calledAt?.let { Text("Được gọi lúc ${it.displayTime()} — vào cổng trò chơi trong 10 phút") }
                    Row {
                        if (e.status == QueueStatus.CALLED) Button(onClick = { onQueueQr(e.id) }) { Text("Mở QR vào trò chơi") }
                        TextButton(onClick = { vm.leaveQueue(e.id) }) { Text("Rời hàng") }
                    }
                }
            }
            item { Text("Lượt đã đặt", style = MaterialTheme.typography.titleMedium) }
            if (s.bookings.isEmpty()) item { Text("Chưa có lượt đặt nào", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(s.bookings, key = { "b${it.id}" }) { b ->
                val (label, tone) = when (b.status) {
                    BookingStatus.BOOKED -> "Đã đặt" to ChipTone.Info
                    BookingStatus.USED -> "Đã chơi" to ChipTone.Success
                    BookingStatus.CANCELLED -> "Đã huỷ" to ChipTone.Neutral
                }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(b.rideName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusChip(label, tone)
                    }
                    Text("${b.startAt.displayDateTime()} – ${b.endAt.displayTime()}")
                    if (b.status == BookingStatus.BOOKED && b.endAt.isAfter(Instant.now())) {
                        Row {
                            Button(onClick = { onBookingQr(b.id) }) { Text("Mở QR") }
                            TextButton(onClick = { vm.cancelBooking(b.id) }) { Text("Huỷ lượt") }
                        }
                    }
                }
            }
        }
    }
}
