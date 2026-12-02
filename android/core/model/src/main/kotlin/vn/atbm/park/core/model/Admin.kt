package vn.atbm.park.core.model

import java.time.Instant

data class AdminUser(
    val id: Long,
    val email: String,
    val fullName: String,
    val role: Role,
    val isActive: Boolean,
    val lockedUntil: Instant?,
)

data class ParkStats(
    val users: Int,
    val visitorsToday: Int,
    val ticketsSoldToday: Int,
    val revenueToday: Long,
    val ridesOpen: Int,
    val waitingInQueues: Int,
)

data class AuditEntry(
    val id: Long,
    val userId: Long?,
    val action: String,
    val ip: String?,
    val detail: String,
    val createdAt: Instant,
)
