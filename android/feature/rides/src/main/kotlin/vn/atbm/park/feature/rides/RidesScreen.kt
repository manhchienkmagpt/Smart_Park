package vn.atbm.park.feature.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideStatus
import javax.inject.Inject

data class RidesUiState(val rides: List<Ride> = emptyList(), val isRefreshing: Boolean = false, val error: String? = null)

@HiltViewModel
internal class RidesViewModel @Inject constructor(private val repository: RideRepository) : ViewModel() {
    private val status = MutableStateFlow(false to (null as String?))

    val uiState: StateFlow<RidesUiState> = combine(repository.rides, status) { rides, (refreshing, error) ->
        RidesUiState(rides, refreshing, error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RidesUiState(isRefreshing = true))

    init { refresh() }

    fun refresh() {
        status.value = true to null
        viewModelScope.launch {
            val error = repository.refreshRides().exceptionOrNull()?.message
            status.update { false to error }
        }
    }
}

internal fun RideStatus.label(): Pair<String, ChipTone> = when (this) {
    RideStatus.OPEN -> "Đang mở" to ChipTone.Success
    RideStatus.CLOSED -> "Tạm đóng" to ChipTone.Neutral
    RideStatus.MAINTENANCE -> "Bảo trì" to ChipTone.Warning
}

@Composable
internal fun RidesRoute(onBack: () -> Unit, onOpen: (Long) -> Unit, onMyRides: () -> Unit) {
    val vm: RidesViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    ParkScaffold(
        "Trò chơi", onBack = onBack,
        actions = {
            IconButton(onClick = onMyRides) { Icon(Icons.AutoMirrored.Filled.EventNote, "Lượt chơi của tôi") }
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.isRefreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }
            if (s.rides.isEmpty() && !s.isRefreshing) {
                item { EmptyState("Chưa có trò chơi", "Kéo làm mới để tải danh sách", Icons.Filled.Attractions) }
            }
            items(s.rides, key = { it.id }) { ride -> RideCard(ride, onClick = { onOpen(ride.id) }) }
        }
    }
}

@Composable
internal fun RideCard(ride: Ride, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (label, tone) = ride.status.label()
    SectionCard(modifier, onClick = onClick) {
        AsyncImage(
            model = ride.imageUrl,
            contentDescription = ride.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ride.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            StatusChip(label, tone)
        }
        Text("${ride.zone} • ${ride.durationMinutes} phút • ${if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price)}",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (ride.waitingCount == 0) "Không phải chờ"
            else "${ride.waitingCount} người đang chờ • ~${ride.estimatedWaitMinutes} phút",
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
}
