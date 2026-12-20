/* Lucian UX/UI Prompt #242 (Category chip bar) · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#242
 * Horizontal zone & status filter chip bar with rich media ride cards adapted for Smart Park ATBM.
 */
package vn.atbm.park.feature.rides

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.RideBannerImage
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.CrowdLevel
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

internal fun CrowdLevel.chip(): Pair<String, ChipTone> = when (this) {
    CrowdLevel.LOW -> label to ChipTone.Success
    CrowdLevel.MEDIUM -> label to ChipTone.Warning
    CrowdLevel.HIGH -> label to ChipTone.Danger
}

@Composable
internal fun RidesRoute(visitor:Boolean,onBack: () -> Unit, onOpen: (Long) -> Unit, onMyRides: () -> Unit) {
    val vm: RidesViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(vm) { vn.atbm.park.core.data.ParkEvents.events.collect { vm.refresh() } }
    val s by vm.uiState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("ALL") }

    val zones = remember(s.rides) {
        s.rides.map { it.zone.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    val filteredRides = remember(s.rides, query, selectedFilter) {
        s.rides.filter { ride ->
            val matchesQuery = query.isBlank() ||
                ride.name.contains(query, ignoreCase = true) ||
                ride.zone.contains(query, ignoreCase = true)
            val matchesChip = when (selectedFilter) {
                "ALL" -> true
                "OPEN" -> ride.status == RideStatus.OPEN
                "LOW_CROWD" -> ride.status == RideStatus.OPEN && ride.crowdLevel == CrowdLevel.LOW
                else -> ride.zone.equals(selectedFilter, ignoreCase = true)
            }
            matchesQuery && matchesChip
        }
    }

    val openCount = remember(s.rides) { s.rides.count { it.status == RideStatus.OPEN } }

    ParkScaffold(
        title = "Trò chơi",
        subtitle = "$openCount/${s.rides.size} trò chơi đang mở cửa",
        onBack = onBack,
        actions = {
            if(visitor) IconButton(onClick = onMyRides) { Icon(Icons.AutoMirrored.Filled.EventNote, "Lượt chơi của tôi") }
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (s.isRefreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }

            if (s.rides.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ParkTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = "Tìm trò chơi hoặc khu vực",
                            leadingIcon = Icons.Filled.Search,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedFilter == "ALL",
                                    onClick = { selectedFilter = "ALL" },
                                    label = { Text("Tất cả (${s.rides.size})") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = selectedFilter == "OPEN",
                                    onClick = { selectedFilter = "OPEN" },
                                    label = { Text("Đang mở ($openCount)") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = selectedFilter == "LOW_CROWD",
                                    onClick = { selectedFilter = "LOW_CROWD" },
                                    label = { Text("Đang vắng") },
                                )
                            }
                            items(zones) { zone ->
                                FilterChip(
                                    selected = selectedFilter == zone,
                                    onClick = { selectedFilter = zone },
                                    label = { Text(zone) },
                                )
                            }
                        }
                    }
                }
            }

            if (filteredRides.isEmpty() && !s.isRefreshing) {
                item {
                    EmptyState(
                        title = if (s.rides.isEmpty()) "Chưa có trò chơi" else "Không tìm thấy trò chơi phù hợp",
                        message = if (s.rides.isEmpty()) "Nhấn làm mới để tải danh sách trò chơi từ máy chủ."
                        else "Hãy thử xoá từ khoá tìm kiếm hoặc đổi bộ lọc khu vực.",
                        icon = Icons.Filled.Attractions,
                    )
                }
            }

            items(filteredRides, key = { it.id }) { ride ->
                RideCard(ride, onClick = { onOpen(ride.id) })
            }
        }
    }
}

@Composable
internal fun RideCard(ride: Ride, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (label, tone) = ride.status.label()
    val ext = ParkTheme.colors
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Brush.linearGradient(listOf(ext.heroStart.copy(alpha = 0.85f), ext.heroEnd.copy(alpha = 0.85f)))),
            ) {
                RideBannerImage(
                    rideName = ride.name,
                    imageUrl = ride.imageUrl,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    StatusChip(label, tone)
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                val crowdBg = when {
                    ride.status != RideStatus.OPEN -> Color(0xCC334155)
                    ride.crowdLevel == CrowdLevel.LOW -> Color(0xE6065F46)
                    ride.crowdLevel == CrowdLevel.MEDIUM -> Color(0xE6B45309)
                    else -> Color(0xE6991B1B)
                }
                Surface(
                    color = crowdBg,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Filled.AccessTime, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(
                            if (ride.status != RideStatus.OPEN) label else ride.crowdLevel.label,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (ride.requiresBooking) {
                    Surface(
                        color = Color(0xD91D4ED8),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    ) {
                        Text(
                            "Đặt khung giờ",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ride.name, style = MaterialTheme.typography.titleLarge)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Filled.Place, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(ride.zone, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${ride.durationMinutes} phút/lượt", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ride.minHeightCm?.let { cm ->
                        Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(Icons.Filled.Straighten, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("≥${cm}cm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
