package vn.atbm.park.core.data

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.serialization.json.JsonPrimitive
import vn.atbm.park.core.model.AdminUser
import vn.atbm.park.core.model.AuditEntry
import vn.atbm.park.core.model.Booking
import vn.atbm.park.core.model.BookingStatus
import vn.atbm.park.core.model.CrowdLevel
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.ParkStats
import vn.atbm.park.core.model.QrCode
import vn.atbm.park.core.model.QueueEntry
import vn.atbm.park.core.model.QueueStatus
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideQueueSummary
import vn.atbm.park.core.model.RideSlot
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role
import vn.atbm.park.core.model.ScanResult
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketStatus
import vn.atbm.park.core.model.TicketType
import vn.atbm.park.core.model.TransactionType
import vn.atbm.park.core.model.User
import vn.atbm.park.core.model.WalletTransaction
import vn.atbm.park.core.network.dto.AuditLogDto
import vn.atbm.park.core.network.dto.BookingDto
import vn.atbm.park.core.network.dto.QrDto
import vn.atbm.park.core.network.dto.QueueEntryDto
import vn.atbm.park.core.network.dto.RideDto
import vn.atbm.park.core.network.dto.RideQueueDto
import vn.atbm.park.core.network.dto.ScanResponse
import vn.atbm.park.core.network.dto.ScheduleDto
import vn.atbm.park.core.network.dto.SlotDto
import vn.atbm.park.core.network.dto.StatsDto
import vn.atbm.park.core.network.dto.TicketDto
import vn.atbm.park.core.network.dto.TicketTypeDto
import vn.atbm.park.core.network.dto.TransactionDto
import vn.atbm.park.core.network.dto.UserDto

/** Server trả ISO-8601 có múi giờ ("Z" hoặc "+00:00"); OffsetDateTime đọc được cả hai. */
internal fun String.toInstant(): Instant = OffsetDateTime.parse(this).toInstant()

private inline fun <reified E : Enum<E>> enumOr(value: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == value } ?: fallback

internal fun UserDto.toModel() =
    User(
        id = id,
        email = email,
        fullName = fullName,
        phone = phone,
        role = enumOr(role, Role.VISITOR),
        createdAt = createdAt.toInstant(),
        permissions = permissions.toSet(),
        assignedStationType = assignedStationType,
        assignedRideId = assignedRideId,
    )

internal fun UserDto.toAdminModel() =
    AdminUser(
        id = id,
        email = email,
        fullName = fullName,
        role = enumOr(role, Role.VISITOR),
        isActive = isActive,
        lockedUntil = lockedUntil?.toInstant(),
    )

internal fun TicketTypeDto.toModel() =
    TicketType(
        id,
        code,
        name,
        description,
        price,
        isActive,
        fastPassQuota,
        minHeightCm,
        maxHeightCm,
    )

internal fun TicketDto.toModel() =
    Ticket(
        id = id,
        ticketTypeName = ticketTypeName,
        visitDate = LocalDate.parse(visitDate),
        status = enumOr(status, TicketStatus.ISSUED),
        pricePaid = pricePaid,
        checkedInAt = checkedInAt?.toInstant(),
        checkedOutAt = checkedOutAt?.toInstant(),
        ownerId = userId,
        orderId = orderId,
        fastPassRemaining = fastPassRemaining,
    )

internal fun QrDto.toModel() = QrCode(qrToken, Instant.ofEpochSecond(expiresAt), ttlSeconds)

internal fun ScheduleDto.toModel() =
    ParkSchedule(
        day = LocalDate.parse(day),
        openTime = openTime.take(5),
        closeTime = closeTime.take(5),
        isClosed = isClosed,
        note = note,
        isDefault = isDefault,
        available = available,
    )

internal fun RideDto.toModel() =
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
        status = enumOr(status, RideStatus.CLOSED),
        walkUpAvailable = walkUpAvailable,
        requiresBooking = requiresBooking,
        crowdLevel = enumOr(crowdLevel, CrowdLevel.LOW),
        waitingCount = waitingCount,
        estimatedWaitMinutes = estimatedWaitMinutes,
    )

internal fun SlotDto.toModel() =
    RideSlot(id, rideId, startAt.toInstant(), endAt.toInstant(), capacity, available)

internal fun BookingDto.toModel() =
    Booking(
        id = id,
        rideId = rideId,
        rideName = rideName,
        startAt = startAt.toInstant(),
        endAt = endAt.toInstant(),
        status = enumOr(status, BookingStatus.CANCELLED),
        pricePaid = pricePaid,
        partySize = partySize,
        vipPassUsed = vipPassUsed,
        isPriority = isPriority,
    )

internal fun QueueEntryDto.toModel() =
    QueueEntry(
        id = id,
        rideId = rideId,
        rideName = rideName,
        status = enumOr(status, QueueStatus.EXPIRED),
        joinedAt = joinedAt.toInstant(),
        calledAt = calledAt?.toInstant(),
        position = position,
        estimatedWaitMinutes = estimatedWaitMinutes,
        partySize = partySize,
        vipPassUsed = vipPassUsed,
        isPriority = isPriority,
        pricePaid = pricePaid,
        entryMode = entryMode,
    )

internal fun RideQueueDto.toModel() =
    RideQueueSummary(rideId, waitingCount, calledCount, estimatedWaitMinutes)

internal fun TransactionDto.toModel() =
    WalletTransaction(
        id = id,
        type = enumOr(type, TransactionType.PAYMENT),
        amount = amount,
        balanceAfter = balanceAfter,
        description = description,
        createdAt = createdAt.toInstant(),
        userId = userId,
    )

internal fun ScanResponse.toModel() =
    ScanResult(
        accepted = accepted,
        code = code,
        message = message,
        holderName = holderName,
        detail =
            detail?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content ?: v.toString() }.orEmpty(),
    )

internal fun StatsDto.toModel() =
    ParkStats(users, visitorsToday, ticketsSoldToday, revenueToday, ridesOpen, waitingInQueues)

internal fun AuditLogDto.toModel() =
    AuditEntry(
        id = id,
        userId = userId,
        action = action,
        ip = ip,
        detail =
            detail.entries.joinToString { (k, v) -> "$k=${(v as? JsonPrimitive)?.content ?: v}" },
        createdAt = createdAt.toInstant(),
    )
