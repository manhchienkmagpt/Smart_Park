package vn.atbm.park.feature.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.AdminRepository
import vn.atbm.park.core.data.NewRide
import vn.atbm.park.core.model.AdminUser
import vn.atbm.park.core.model.AuditEntry
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.ParkStats
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role
import vn.atbm.park.core.model.TicketType
import java.time.LocalDate
import javax.inject.Inject

/** Trạng thái chung của các màn quản trị dạng danh sách. */
data class AdminListState<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
)

internal abstract class AdminListViewModel<T> : ViewModel() {
    protected val _state = MutableStateFlow(AdminListState<T>())
    val state: StateFlow<AdminListState<T>> = _state.asStateFlow()

    protected abstract suspend fun load(): Result<List<T>>

    fun refresh() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val r = load()
            _state.update { it.copy(items = r.getOrDefault(it.items), isLoading = false, error = r.exceptionOrNull()?.message) }
        }
    }

    protected fun mutate(success: String, block: suspend () -> Result<*>) {
        viewModelScope.launch {
            block()
                .onSuccess { _state.update { it.copy(message = success) }; refresh() }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}

@HiltViewModel
internal class AdminDashboardViewModel @Inject constructor(private val repo: AdminRepository) : ViewModel() {
    private val _stats = MutableStateFlow<Result<ParkStats>?>(null)
    val stats: StateFlow<Result<ParkStats>?> = _stats.asStateFlow()

    fun refresh() {
        viewModelScope.launch { _stats.value = repo.stats() }
    }
}

@HiltViewModel
internal class AdminUsersViewModel @Inject constructor(private val repo: AdminRepository) : AdminListViewModel<AdminUser>() {
    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    init { refresh() }

    override suspend fun load() = repo.users(_search.value)
    fun onSearch(value: String) { _search.value = value.take(100) }
    fun setRole(user: AdminUser, role: Role) = mutate("Đã đổi vai trò ${user.email} → $role") { repo.setRole(user.id, role) }
    fun toggleActive(user: AdminUser) =
        mutate(if (user.isActive) "Đã khoá ${user.email}" else "Đã mở khoá ${user.email}") { repo.setActive(user.id, !user.isActive) }
    fun unlock(user: AdminUser) = mutate("Đã gỡ khoá đăng nhập") { repo.unlock(user.id) }
}

@HiltViewModel
internal class AdminRidesViewModel @Inject constructor(private val repo: AdminRepository) : AdminListViewModel<Ride>() {
    init { refresh() }

    override suspend fun load() = repo.rides()
    fun setStatus(ride: Ride, status: RideStatus) = mutate("Đã cập nhật ${ride.name}") { repo.setRideStatus(ride.id, status) }
    fun create(ride: NewRide) = mutate("Đã thêm ${ride.name}") { repo.createRide(ride) }
    fun generateSlots(ride: Ride, day: LocalDate) =
        mutate("Đã tạo khung giờ ngày $day cho ${ride.name}") {
            repo.generateSlots(ride.id, day, "09:00", "21:00", 30, ride.capacityPerRun)
        }
}

@HiltViewModel
internal class AdminTicketTypesViewModel @Inject constructor(private val repo: AdminRepository) : AdminListViewModel<TicketType>() {
    init { refresh() }

    override suspend fun load() = repo.ticketTypes()
    fun toggle(type: TicketType) = mutate("Đã cập nhật ${type.name}") { repo.updateTicketType(type.id, null, !type.isActive) }
    fun setPrice(type: TicketType, price: Long) = mutate("Đã đổi giá ${type.name}") { repo.updateTicketType(type.id, price, null) }
    fun create(code: String, name: String, price: Long) =
        mutate("Đã thêm loại vé $name") { repo.createTicketType(code, name, "", price) }
}

@HiltViewModel
internal class AdminSchedulesViewModel @Inject constructor(private val repo: AdminRepository) : AdminListViewModel<ParkSchedule>() {
    init { refresh() }

    override suspend fun load() = repo.schedules()
    fun save(day: LocalDate, open: String, close: String, closed: Boolean) =
        mutate("Đã lưu lịch ngày $day") { repo.saveSchedule(day, open, close, closed, if (closed) "Đóng cửa" else "") }
}

@HiltViewModel
internal class AdminAuditViewModel @Inject constructor(private val repo: AdminRepository) : AdminListViewModel<AuditEntry>() {
    private val _filter = MutableStateFlow<String?>(null)
    val filter: StateFlow<String?> = _filter.asStateFlow()

    init { refresh() }

    override suspend fun load() = repo.auditLogs(_filter.value)
    fun setFilter(action: String?) {
        _filter.value = action
        refresh()
    }
}
