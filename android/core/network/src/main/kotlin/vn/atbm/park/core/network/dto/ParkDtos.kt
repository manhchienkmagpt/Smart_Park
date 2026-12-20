package vn.atbm.park.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable data class WalletDto(val balance: Long)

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
    @SerialName("fast_pass_quota") val fastPassQuota: Int = 0,
    @SerialName("min_height_cm") val minHeightCm: Int? = null,
    @SerialName("max_height_cm") val maxHeightCm: Int? = null,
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
    @SerialName("order_id") val orderId: Long? = null,
    @SerialName("fast_pass_remaining") val fastPassRemaining: Int = 0,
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
    val available: Int = 0,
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
    @SerialName("walk_up_available") val walkUpAvailable: Boolean = false,
    @SerialName("requires_booking") val requiresBooking: Boolean = false,
    @SerialName("crowd_level") val crowdLevel: String = "LOW",
)

@Serializable
data class CrowdLevelRequest(
    @SerialName("crowd_level") val crowdLevel: String,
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
data class BookingRequest(
    @SerialName("slot_id") val slotId: Long,
    @SerialName("party_size") val size: Int,
    @SerialName("use_vip_pass") val vip: Boolean,
)

@Serializable
data class BookingDto(
    val id: Long,
    @SerialName("ride_id") val rideId: Long,
    @SerialName("ride_name") val rideName: String,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String,
    val status: String,
    @SerialName("price_paid") val pricePaid: Long,
    @SerialName("party_size") val partySize: Int = 1,
    @SerialName("vip_pass_used") val vipPassUsed: Int = 0,
    @SerialName("is_priority") val isPriority: Boolean = false,
)

@Serializable
data class QueueJoinRequest(
    @SerialName("ride_id") val rideId: Long,
    @SerialName("party_size") val size: Int,
    @SerialName("use_vip_pass") val vip: Boolean,
)

@Serializable
data class QueueEntryDto(
    @SerialName("sample_code") val sampleCode: String? = null,
    val id: Long,
    @SerialName("ride_id") val rideId: Long,
    @SerialName("ride_name") val rideName: String,
    val status: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("called_at") val calledAt: String? = null,
    val position: Int? = null,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int? = null,
    @SerialName("party_size") val partySize: Int = 1,
    @SerialName("vip_pass_used") val vipPassUsed: Int = 0,
    @SerialName("is_priority") val isPriority: Boolean = false,
    @SerialName("price_paid") val pricePaid: Long = 0,
    @SerialName("entry_mode") val entryMode: String = "QUEUE",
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

@Serializable data class Cart(val visit_date: String, val items: List<Line>)

@Serializable data class Line(val ticket_type_id: Long, val quantity: Int)

@Serializable
data class TicketOrder(
    val id: Long,
    val visit_date: String,
    val total_amount: Long,
    val payment_method: String,
)

@Serializable
data class BoardDto(
    val summary: RideQueueDto,
    val bookings: List<BookingDto>,
    val entries: List<QueueEntryDto>,
)

@Serializable
data class PaymentOptionsDto(val wallet: Boolean, val linked: Boolean)

@Serializable
data class ChannelDto(
    val id: Long,
    val display_name: String,
    val provider: String,
    val bank_name: String? = null,
    val account_name: String? = null,
    val account_number: String? = null,
    val simulation_enabled: Boolean = false,
)

@Serializable
data class LinkedDto(
    val id: Long,
    val provider_name: String,
    val masked_account: String,
    val status: String,
    val is_default: Boolean = false,
)

@Serializable
data class IntentRequest(
    val purpose: String,
    val channel_id: Long,
    val amount: Long?,
    val order: Cart?,
    val linked_method_id: Long?,
)

@Serializable
data class IntentDto(
    val id: Long,
    val reference_code: String,
    val status: String,
    val amount: Long,
    val expires_at: String,
    val qr_payload: String? = null,
    val checkout_url: String? = null,
    val simulated: Boolean = false,
    val otp_expires_at: String? = null,
)
