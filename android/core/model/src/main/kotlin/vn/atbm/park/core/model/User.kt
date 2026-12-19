package vn.atbm.park.core.model

import java.time.Instant

enum class Role { VISITOR, STAFF, ADMIN }

data class User(
    val id: Long,
    val email: String,
    val fullName: String,
    val phone: String?,
    val role: Role,
    val createdAt: Instant,
    val permissions: Set<String> = emptySet(),
    val assignedStationType: String? = null,
    val assignedRideId: Long? = null,
) {
    fun can(permission: String): Boolean = permission in permissions
}

object Permissions {
    const val TICKET_PURCHASE = "tickets:purchase"
    const val WALLET_OWN = "wallet:own"
    const val SCAN_GATE = "scan:gate"
    const val QUEUE_MANAGE = "queue:manage"
    const val USER_MANAGE = "users:manage"
    const val CATALOG_MANAGE = "catalog:manage"
    const val AUDIT_READ = "audit:read"
}
