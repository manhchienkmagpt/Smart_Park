package vn.atbm.park.core.data

import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import vn.atbm.park.core.data.local.TicketDao
import vn.atbm.park.core.data.local.TicketEntity
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.QrCode
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketStatus
import vn.atbm.park.core.model.TicketType
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.PurchaseRequest
import vn.atbm.park.core.network.dto.TicketDto

interface TicketRepository {
    val tickets: Flow<List<Ticket>>

    suspend fun refreshTickets(): Result<Unit>

    suspend fun ticketTypes(): Result<List<TicketType>>

    suspend fun schedule(day: LocalDate? = null): Result<ParkSchedule>

    /** [idempotencyKey] giữ nguyên khi người dùng bấm thử lại cùng một giao dịch. */
    suspend fun purchase(
        typeId: Long,
        visitDate: LocalDate,
        quantity: Int,
        idempotencyKey: String,
    ): Result<List<Ticket>>

    suspend fun purchaseCart(
        items: Map<Long, Int>,
        date: LocalDate,
        key: String,
    ): Result<List<Ticket>>

    suspend fun batchQr(ids: List<Long>): Result<QrCode>

    suspend fun cancel(ticketId: Long): Result<Ticket>

    suspend fun qr(ticketId: Long): Result<QrCode>
}

internal class DefaultTicketRepository
@Inject
constructor(private val api: ParkApi, private val dao: TicketDao) : TicketRepository {

    override val tickets: Flow<List<Ticket>> =
        dao.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun refreshTickets() = apiCall {
        val all = mutableListOf<TicketDto>()
        var offset = 0
        do {
            val page = api.tickets(limit = PAGE_SIZE, offset = offset)
            all += page
            offset += PAGE_SIZE
        } while (page.size == PAGE_SIZE && offset < MAX_TICKETS)
        dao.replaceAll(all.map { it.toEntity() })
    }

    override suspend fun ticketTypes() = apiCall { api.ticketTypes().map { it.toModel() } }

    override suspend fun schedule(day: LocalDate?) = apiCall {
        api.schedule(day?.toString()).toModel()
    }

    override suspend fun purchase(
        typeId: Long,
        visitDate: LocalDate,
        quantity: Int,
        idempotencyKey: String,
    ) = apiCall {
        val bought =
            api.purchase(idempotencyKey, PurchaseRequest(typeId, visitDate.toString(), quantity))
        dao.upsertAll(bought.map { it.toEntity() })
        bought.map { it.toModel() }
    }

    override suspend fun purchaseCart(items: Map<Long, Int>, date: LocalDate, key: String) =
        apiCall {
            val bought =
                api.cart(
                    key,
                    vn.atbm.park.core.network.dto.Cart(
                        date.toString(),
                        items.map { vn.atbm.park.core.network.dto.Line(it.key, it.value) },
                    ),
                )
            dao.upsertAll(bought.map { it.toEntity() })
            bought.map { it.toModel() }
        }

    override suspend fun batchQr(ids: List<Long>) = apiCall {
        api.batch(mapOf("ticket_ids" to ids)).toModel()
    }

    override suspend fun cancel(ticketId: Long) = apiCall {
        api.cancelTicket(ticketId).also { dao.upsertAll(listOf(it.toEntity())) }.toModel()
    }

    override suspend fun qr(ticketId: Long) = apiCall { api.ticketQr(ticketId).toModel() }
}

private const val PAGE_SIZE = 100
private const val MAX_TICKETS = 2_000

private fun TicketDto.toEntity() =
    TicketEntity(
        id,
        ticketTypeName,
        visitDate,
        status,
        pricePaid,
        checkedInAt,
        checkedOutAt,
        orderId,
        fastPassRemaining,
    )

private fun TicketEntity.toModel() =
    Ticket(
        id = id,
        ticketTypeName = ticketTypeName,
        visitDate = LocalDate.parse(visitDate),
        status = TicketStatus.entries.firstOrNull { it.name == status } ?: TicketStatus.ISSUED,
        orderId = orderId,
        fastPassRemaining = fastPassRemaining,
        pricePaid = pricePaid,
        checkedInAt = checkedInAt?.toInstant(),
        checkedOutAt = checkedOutAt?.toInstant(),
    )
