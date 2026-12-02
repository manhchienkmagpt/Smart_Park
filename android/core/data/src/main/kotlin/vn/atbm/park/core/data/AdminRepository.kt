package vn.atbm.park.core.data

import vn.atbm.park.core.model.AdminUser
import vn.atbm.park.core.model.AuditEntry
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.ParkStats
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketType
import vn.atbm.park.core.model.WalletTransaction
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.AdminUserPatch
import vn.atbm.park.core.network.dto.RidePatch
import vn.atbm.park.core.network.dto.RideRequest
import vn.atbm.park.core.network.dto.ScheduleRequest
import vn.atbm.park.core.network.dto.SlotGenerateRequest
import vn.atbm.park.core.network.dto.TicketTypePatch
import vn.atbm.park.core.network.dto.TicketTypeRequest
import java.time.LocalDate
import javax.inject.Inject

data class NewRide(
    val name: String,
    val description: String,
    val zone: String,
    val durationMinutes: Int,
    val capacityPerRun: Int,
    val price: Long,
    val minHeightCm: Int?,
)

interface AdminRepository {
    suspend fun stats(): Result<ParkStats>
    suspend fun users(search: String?): Result<List<AdminUser>>
    suspend fun setRole(userId: Long, role: Role): Result<AdminUser>
    suspend fun setActive(userId: Long, active: Boolean): Result<AdminUser>
    suspend fun unlock(userId: Long): Result<AdminUser>
    suspend fun ticketTypes(): Result<List<TicketType>>
    suspend fun createTicketType(code: String, name: String, description: String, price: Long): Result<TicketType>
    suspend fun updateTicketType(id: Long, price: Long?, active: Boolean?): Result<TicketType>
    suspend fun rides(): Result<List<Ride>>
    suspend fun createRide(ride: NewRide): Result<Ride>
    suspend fun setRideStatus(id: Long, status: RideStatus): Result<Ride>
    suspend fun generateSlots(rideId: Long, day: LocalDate, start: String, end: String, interval: Int, capacity: Int): Result<Int>
    suspend fun schedules(): Result<List<ParkSchedule>>
    suspend fun saveSchedule(day: LocalDate, open: String, close: String, closed: Boolean, note: String): Result<ParkSchedule>
    suspend fun tickets(): Result<List<Ticket>>
    suspend fun transactions(): Result<List<WalletTransaction>>
    suspend fun auditLogs(action: String?): Result<List<AuditEntry>>
}

internal class DefaultAdminRepository @Inject constructor(private val api: ParkApi) : AdminRepository {
    override suspend fun stats() = apiCall { api.stats().toModel() }
    override suspend fun users(search: String?) =
        apiCall { api.users(search?.ifBlank { null }).map { it.toAdminModel() } }
    override suspend fun setRole(userId: Long, role: Role) =
        apiCall { api.patchUser(userId, AdminUserPatch(role = role.name)).toAdminModel() }
    override suspend fun setActive(userId: Long, active: Boolean) =
        apiCall { api.patchUser(userId, AdminUserPatch(isActive = active)).toAdminModel() }
    override suspend fun unlock(userId: Long) =
        apiCall { api.patchUser(userId, AdminUserPatch(unlock = true)).toAdminModel() }
    override suspend fun ticketTypes() = apiCall { api.allTicketTypes().map { it.toModel() } }
    override suspend fun createTicketType(code: String, name: String, description: String, price: Long) =
        apiCall { api.createTicketType(TicketTypeRequest(code, name, description, price)).toModel() }
    override suspend fun updateTicketType(id: Long, price: Long?, active: Boolean?) =
        apiCall { api.patchTicketType(id, TicketTypePatch(price = price, isActive = active)).toModel() }
    override suspend fun rides() = apiCall { api.rides().map { it.toModel() } }
    override suspend fun createRide(ride: NewRide) = apiCall {
        api.createRide(
            RideRequest(
                name = ride.name, description = ride.description, zone = ride.zone,
                durationMinutes = ride.durationMinutes, capacityPerRun = ride.capacityPerRun,
                price = ride.price, minHeightCm = ride.minHeightCm,
            ),
        ).toModel()
    }
    override suspend fun setRideStatus(id: Long, status: RideStatus) =
        apiCall { api.patchRide(id, RidePatch(status = status.name)).toModel() }
    override suspend fun generateSlots(rideId: Long, day: LocalDate, start: String, end: String, interval: Int, capacity: Int) =
        apiCall { api.generateSlots(rideId, SlotGenerateRequest(day.toString(), start, end, interval, capacity)).size }
    override suspend fun schedules() = apiCall { api.schedules().map { it.toModel() } }
    override suspend fun saveSchedule(day: LocalDate, open: String, close: String, closed: Boolean, note: String) =
        apiCall { api.putSchedule(day.toString(), ScheduleRequest(open, close, closed, note)).toModel() }
    override suspend fun tickets() = apiCall { api.allTickets().map { it.toModel() } }
    override suspend fun transactions() = apiCall { api.allTransactions().map { it.toModel() } }
    override suspend fun auditLogs(action: String?) =
        apiCall { api.auditLogs(action?.ifBlank { null }).map { it.toModel() } }
}
