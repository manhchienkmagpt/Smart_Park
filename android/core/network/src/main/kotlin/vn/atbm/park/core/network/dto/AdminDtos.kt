package vn.atbm.park.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class StatsDto(
    val users: Int,
    @SerialName("visitors_today") val visitorsToday: Int,
    @SerialName("tickets_sold_today") val ticketsSoldToday: Int,
    @SerialName("revenue_today") val revenueToday: Long,
    @SerialName("rides_open") val ridesOpen: Int,
    @SerialName("waiting_in_queues") val waitingInQueues: Int,
)

@Serializable
data class AdminUserPatch(
    val role: String? = null,
    @SerialName("is_active") val isActive: Boolean? = null,
    val unlock: Boolean? = null,
)

@Serializable
data class TicketTypeRequest(
    val code: String,
    val name: String,
    val description: String = "",
    val price: Long,
    @SerialName("is_active") val isActive: Boolean = true,
)

@Serializable
data class TicketTypePatch(
    val name: String? = null,
    val price: Long? = null,
    @SerialName("is_active") val isActive: Boolean? = null,
)

@Serializable
data class RideRequest(
    val name: String,
    val description: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    val zone: String = "",
    @SerialName("min_height_cm") val minHeightCm: Int? = null,
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("capacity_per_run") val capacityPerRun: Int,
    val price: Long = 0,
    val status: String = "OPEN",
)

@Serializable
data class RidePatch(val status: String? = null, val price: Long? = null)

@Serializable
data class SlotGenerateRequest(
    val day: String,
    @SerialName("start_time") val startTime: String,
    @SerialName("end_time") val endTime: String,
    @SerialName("interval_minutes") val intervalMinutes: Int,
    val capacity: Int,
)

@Serializable
data class AuditLogDto(
    val id: Long,
    @SerialName("user_id") val userId: Long? = null,
    val action: String,
    val ip: String? = null,
    val detail: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: String,
)
