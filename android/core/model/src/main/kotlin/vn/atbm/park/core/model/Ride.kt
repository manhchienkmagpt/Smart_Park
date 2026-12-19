package vn.atbm.park.core.model

import java.time.Instant

enum class RideStatus { OPEN, CLOSED, MAINTENANCE }

data class Ride(
    val id: Long,
    val name: String,
    val description: String,
    val imageUrl: String?,
    val zone: String,
    val minHeightCm: Int?,
    val durationMinutes: Int,
    val capacityPerRun: Int,
    val price: Long,
    val status: RideStatus,
    val waitingCount: Int,
    val estimatedWaitMinutes: Int,
    val walkUpAvailable:Boolean=false,
)

data class RideSlot(
    val id: Long,
    val rideId: Long,
    val startAt: Instant,
    val endAt: Instant,
    val capacity: Int,
    val available: Int,
)

enum class BookingStatus { BOOKED, USED, CANCELLED }

data class Booking(
    val id: Long,
    val rideId: Long,
    val rideName: String,
    val startAt: Instant,
    val endAt: Instant,
    val status: BookingStatus,
    val pricePaid: Long,
    val partySize: Int = 1,
    val vipPassUsed: Int = 0,
    val isPriority: Boolean = false,
)

enum class QueueStatus { WAITING, CALLED, RIDDEN, CANCELLED, EXPIRED }

data class QueueEntry(
    val id: Long,
    val rideId: Long,
    val rideName: String,
    val status: QueueStatus,
    val joinedAt: Instant,
    val calledAt: Instant?,
    val position: Int?,
    val estimatedWaitMinutes: Int?,
    val partySize: Int = 1,
    val vipPassUsed: Int = 0,
    val isPriority: Boolean = false,
    val pricePaid: Long = 0,
)

data class RideQueueSummary(val rideId: Long, val waiting: Int, val called: Int, val estimatedWaitMinutes: Int)
