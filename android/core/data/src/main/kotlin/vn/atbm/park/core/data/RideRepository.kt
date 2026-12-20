package vn.atbm.park.core.data

import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import vn.atbm.park.core.data.local.RideDao
import vn.atbm.park.core.data.local.RideEntity
import vn.atbm.park.core.model.Booking
import vn.atbm.park.core.model.CrowdLevel
import vn.atbm.park.core.model.QrCode
import vn.atbm.park.core.model.QueueEntry
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideSlot
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.BookingRequest
import vn.atbm.park.core.network.dto.QueueJoinRequest
import vn.atbm.park.core.network.dto.RideDto

interface RideRepository {
    val rides: Flow<List<Ride>>

    suspend fun refreshRides(): Result<Unit>

    suspend fun ride(id: Long): Result<Ride>

    suspend fun slots(rideId: Long, day: LocalDate): Result<List<RideSlot>>

    suspend fun book(slotId: Long, idempotencyKey: String, size: Int, vip: Boolean): Result<Booking>

    suspend fun bookings(): Result<List<Booking>>

    suspend fun cancelBooking(id: Long): Result<Booking>

    suspend fun bookingQr(id: Long): Result<QrCode>

    suspend fun joinQueue(
        rideId: Long,
        key: String,
        size: Int,
        vip: Boolean,
        walk: Boolean,
    ): Result<QueueEntry>

    suspend fun myQueue(): Result<List<QueueEntry>>

    suspend fun leaveQueue(id: Long): Result<Unit>

    suspend fun queueQr(id: Long): Result<QrCode>
}

internal class DefaultRideRepository
@Inject
constructor(private val api: ParkApi, private val dao: RideDao) : RideRepository {

    override val rides: Flow<List<Ride>> =
        dao.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun refreshRides() = apiCall {
        dao.replaceAll(api.rides().map { it.toEntity() })
    }

    override suspend fun ride(id: Long) = apiCall { api.ride(id).toModel() }

    override suspend fun slots(rideId: Long, day: LocalDate) = apiCall {
        api.slots(rideId, day.toString()).map { it.toModel() }
    }

    override suspend fun book(slotId: Long, idempotencyKey: String, size: Int, vip: Boolean) =
        apiCall {
            api.book(idempotencyKey, BookingRequest(slotId, size, vip)).toModel()
        }

    override suspend fun bookings() = apiCall { api.bookings().map { it.toModel() } }

    override suspend fun cancelBooking(id: Long) = apiCall { api.cancelBooking(id).toModel() }

    override suspend fun bookingQr(id: Long) = apiCall { api.bookingQr(id).toModel() }

    override suspend fun joinQueue(
        rideId: Long,
        key: String,
        size: Int,
        vip: Boolean,
        walk: Boolean,
    ) = apiCall {
        val body = QueueJoinRequest(rideId, size, vip)
        (if (walk) api.walk(rideId, key, body) else api.joinQueue(key, body)).toModel()
    }

    override suspend fun myQueue() = apiCall { api.myQueue().map { it.toModel() } }

    override suspend fun leaveQueue(id: Long) = apiCall { api.leaveQueue(id) }

    override suspend fun queueQr(id: Long) = apiCall { api.queueQr(id).toModel() }
}

private fun RideDto.toEntity() =
    RideEntity(
        id = id,
        name = name,
        description = description,
        imageUrl = imageUrl,
        zone = zone,
        minHeightCm = minHeightCm,
        durationMinutes = durationMinutes,
        capacityPerRun = capacityPerRun,
        price = price,
        status = status,
        waitingCount = waitingCount,
        estimatedWaitMinutes = estimatedWaitMinutes,
        walkUpAvailable = walkUpAvailable,
        requiresBooking = requiresBooking,
        crowdLevel = crowdLevel,
    )

private fun RideEntity.toModel() =
    Ride(
        id = id,
        name = name,
        description = description,
        imageUrl = imageUrl,
        zone = zone,
        minHeightCm = minHeightCm,
        durationMinutes = durationMinutes,
        capacityPerRun = capacityPerRun,
        price = price,
        status = RideStatus.entries.firstOrNull { it.name == status } ?: RideStatus.CLOSED,
        waitingCount = waitingCount,
        estimatedWaitMinutes = estimatedWaitMinutes,
        walkUpAvailable = walkUpAvailable,
        requiresBooking = requiresBooking,
        crowdLevel = CrowdLevel.entries.firstOrNull { it.name == crowdLevel } ?: CrowdLevel.LOW,
    )
