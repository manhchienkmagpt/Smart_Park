package vn.atbm.park.core.model

import java.time.Instant
import java.time.LocalDate

data class TicketType(
    val id: Long,
    val code: String,
    val name: String,
    val description: String,
    val price: Long,
    val isActive: Boolean,
)

enum class TicketStatus { ISSUED, CHECKED_IN, CHECKED_OUT, CANCELLED, EXPIRED }

data class Ticket(
    val id: Long,
    val ticketTypeName: String,
    val visitDate: LocalDate,
    val status: TicketStatus,
    val pricePaid: Long,
    val checkedInAt: Instant?,
    val checkedOutAt: Instant?,
    val ownerId: Long? = null,
)

/** [ttlSeconds] do server cấp — app đếm ngược theo đồng hồ đơn điệu, không dựa vào giờ máy. */
data class QrCode(val token: String, val expiresAt: Instant, val ttlSeconds: Int)

data class ParkSchedule(
    val day: LocalDate,
    val openTime: String,
    val closeTime: String,
    val isClosed: Boolean,
    val note: String,
    val isDefault: Boolean,
)
