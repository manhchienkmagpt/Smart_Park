package vn.atbm.park.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class WalletDto(val balance: Long)

@Serializable
data class TopupRequest(val amount: Long)

@Serializable
data class TransactionDto(
    val id: Long,
    val type: String,
    val amount: Long,
    @SerialName("balance_after") val balanceAfter: Long,
    val description: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("user_id") val userId: Long? = null,
)

@Serializable
data class TicketTypeDto(
    val id: Long,
    val code: String,
    val name: String,
    val description: String = "",
    val price: Long,
    @SerialName("is_active") val isActive: Boolean = true,
)

@Serializable
data class PurchaseRequest(
    @SerialName("ticket_type_id") val ticketTypeId: Long,
    @SerialName("visit_date") val visitDate: String,
    val quantity: Int,
)

@Serializable
data class TicketDto(
    val id: Long,
    @SerialName("ticket_type_name") val ticketTypeName: String,
    @SerialName("visit_date") val visitDate: String,
    val status: String,
    @SerialName("price_paid") val pricePaid: Long,
    @SerialName("checked_in_at") val checkedInAt: String? = null,
    @SerialName("checked_out_at") val checkedOutAt: String? = null,
    @SerialName("user_id") val userId: Long? = null,
)

@Serializable
data class QrDto(
    @SerialName("qr_token") val qrToken: String,
    @SerialName("expires_at") val expiresAt: Long,
    @SerialName("ttl_seconds") val ttlSeconds: Int,
)

@Serializable
data class ScheduleDto(
    val day: String,
    @SerialName("open_time") val openTime: String,
    @SerialName("close_time") val closeTime: String,
    @SerialName("is_closed") val isClosed: Boolean,
    val note: String = "",
    @SerialName("is_default") val isDefault: Boolean = false,
)

@Serializable
data class ScheduleRequest(
    @SerialName("open_time") val openTime: String,
    @SerialName("close_time") val closeTime: String,
    @SerialName("is_closed") val isClosed: Boolean,
    val note: String = "",
)

@Serializable
data class RideDto(
    val id: Long,
    val name: String,
    val description: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    val zone: String = "",
    @SerialName("min_height_cm") val minHeightCm: Int? = null,
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("capacity_per_run") val capacityPerRun: Int,
    val price: Long,
    val status: String,
    @SerialName("waiting_count") val waitingCount: Int = 0,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int = 0,
)

@Serializable
data class SlotDto(
    val id: Long,
    @SerialName("ride_id") val rideId: Long,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String,
    val capacity: Int,
    val available: Int,
)

@Serializable
data class BookingRequest(@SerialName("slot_id") val slotId: Long)

@Serializable
data class BookingDto(
    val id: Long,
    @SerialName("ride_id") val rideId: Long,
    @SerialName("ride_name") val rideName: String,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String,
    val status: String,
    @SerialName("price_paid") val pricePaid: Long,
)

@Serializable
data class QueueJoinRequest(@SerialName("ride_id") val rideId: Long)

@Serializable
data class QueueEntryDto(
    val id: Long,
    @SerialName("ride_id") val rideId: Long,
    @SerialName("ride_name") val rideName: String,
    val status: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("called_at") val calledAt: String? = null,
    val position: Int? = null,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int? = null,
)

@Serializable
data class ScanRequest(
    @SerialName("qr_token") val qrToken: String,
    val action: String,
    @SerialName("ride_id") val rideId: Long? = null,
)

@Serializable
data class ScanResponse(
    val accepted: Boolean,
    val code: String,
    val message: String,
    val action: String,
    @SerialName("holder_name") val holderName: String? = null,
    val detail: JsonObject? = null,
)

@Serializable
data class RideQueueDto(
    @SerialName("ride_id") val rideId: Long,
    @SerialName("waiting_count") val waitingCount: Int,
    @SerialName("called_count") val calledCount: Int,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int,
)

@Serializable
data class QueueCallDto(
    @SerialName("ride_id") val rideId: Long,
    val called: List<QueueEntryDto>,
    @SerialName("waiting_count") val waitingCount: Int,
)
