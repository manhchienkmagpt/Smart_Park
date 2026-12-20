package vn.atbm.park.feature.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.data.StaffRepository
import vn.atbm.park.core.model.CrowdLevel
import vn.atbm.park.core.model.QueueEntry
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideQueueSummary
import vn.atbm.park.core.model.ScanAction
import vn.atbm.park.core.model.ScanResult

data class ScannerUiState(
    val action: ScanAction = ScanAction.CHECK_IN,
    val rides: List<Ride> = emptyList(),
    val selectedRideId: Long? = null,
    val manualToken: String = "",
    val isScanning: Boolean = true,
    val isSubmitting: Boolean = false,
    val result: ScanResult? = null,
    val error: String? = null,
    val crowdBusy: Boolean = false,
    val crowdNote: String? = null,
) {
    val needsRide: Boolean
        get() = action == ScanAction.RIDE

    val ready: Boolean
        get() = !needsRide || selectedRideId != null
}

@HiltViewModel
internal class ScannerViewModel
@Inject
constructor(
    session: vn.atbm.park.core.data.SessionRepository,
    val api: vn.atbm.park.core.network.ParkApi,
    private val staff: StaffRepository,
    private val rides: RideRepository,
) : ViewModel() {
    val user = (session.state.value as? vn.atbm.park.core.data.SessionState.SignedIn)?.user
    val assigned = user?.assignedRideId
    private val _uiState =
        MutableStateFlow(
            ScannerUiState(
                action = if (assigned == null) ScanAction.CHECK_IN else ScanAction.RIDE,
                selectedRideId = assigned,
            )
        )
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            rides.refreshRides()
            rides.rides.collect { list -> _uiState.update { it.copy(rides = list) } }
        }
    }

    fun selectAction(action: ScanAction) =
        _uiState.update { it.copy(action = action, result = null, isScanning = true) }

    fun selectRide(id: Long) =
        _uiState.update { it.copy(selectedRideId = id, result = null, isScanning = true) }

    fun updateManual(token: String) = _uiState.update { it.copy(manualToken = token.take(1024)) }

    fun submitManual() = onScanned(_uiState.value.manualToken)

    fun scanNext() =
        _uiState.update {
            it.copy(result = null, error = null, isScanning = true, manualToken = "")
        }

    fun updateCrowdLevel(rideId: Long, level: CrowdLevel) {
        _uiState.update { it.copy(crowdBusy = true, error = null, crowdNote = null) }
        viewModelScope.launch {
            staff
                .updateCrowdLevel(rideId, level)
                .onSuccess {
                    rides.refreshRides()
                    _uiState.update { it.copy(crowdNote = "Đã cập nhật: ${level.label}") }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(crowdBusy = false) }
        }
    }

    fun onScanned(token: String) {
        val s = _uiState.value
        if (!s.isScanning || s.isSubmitting || !s.ready || token.isBlank()) return
        // Dừng nhận khung hình mới cho tới khi nhân viên bấm "Quét tiếp" → tránh gửi trùng
        _uiState.update { it.copy(isScanning = false, isSubmitting = true, error = null) }
        viewModelScope.launch {
            staff
                .scan(token, s.action, if (s.needsRide) s.selectedRideId else null)
                .onSuccess { r -> _uiState.update { it.copy(result = r) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }
}

data class QueueControlUiState(
    val rides: List<Ride> = emptyList(),
    val selectedRideId: Long? = null,
    val summary: RideQueueSummary? = null,
    val lastCalled: List<QueueEntry> = emptyList(),
    val isBusy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val isWarningMessage: Boolean = false,
)

@HiltViewModel
internal class QueueControlViewModel
@Inject
constructor(private val staff: StaffRepository, private val rides: RideRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(QueueControlUiState())
    val uiState: StateFlow<QueueControlUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            rides.refreshRides()
            rides.rides.collect { list -> _uiState.update { it.copy(rides = list) } }
        }
    }

    fun select(id: Long) {
        _uiState.update { it.copy(selectedRideId = id, lastCalled = emptyList()) }
        refresh()
    }

    fun refresh() {
        val id = _uiState.value.selectedRideId ?: return
        viewModelScope.launch {
            staff
                .rideQueue(id)
                .onSuccess { s -> _uiState.update { it.copy(summary = s, error = null) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
        }
    }

    fun callNext() {
        val id = _uiState.value.selectedRideId ?: return
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            staff
                .callNext(id)
                .onSuccess { called ->
                    _uiState.update {
                        it.copy(
                            lastCalled = called,
                            message =
                                if (called.isEmpty()) "Chưa có khách nào đang chờ"
                                else "Đã mời ${called.size} khách vào lượt tiếp theo",
                            isWarningMessage = called.isEmpty(),
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isBusy = false) }
            refresh()
        }
    }

    fun updateCrowdLevel(level: CrowdLevel) {
        val id = _uiState.value.selectedRideId ?: return
        _uiState.update { it.copy(isBusy = true, error = null) }
        viewModelScope.launch {
            staff
                .updateCrowdLevel(id, level)
                .onSuccess {
                    rides.refreshRides()
                    _uiState.update {
                        it.copy(
                            message = "Đã cập nhật mật độ khách: ${level.label}",
                            isWarningMessage = false,
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }
}
