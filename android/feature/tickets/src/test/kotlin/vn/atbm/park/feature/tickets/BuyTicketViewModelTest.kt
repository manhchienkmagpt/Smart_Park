package vn.atbm.park.feature.tickets

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import vn.atbm.park.core.data.DataError
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.data.WalletRepository
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.QrCode
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketType
import vn.atbm.park.core.model.WalletTransaction

private class FakeTickets : TicketRepository {
    val keys = mutableListOf<String>()
    var nextResult: Result<List<Ticket>> = Result.success(emptyList())
    override val tickets = emptyFlow<List<Ticket>>()

    override suspend fun refreshTickets() = Result.success(Unit)

    override suspend fun ticketTypes() =
        Result.success(listOf(TicketType(1, "ADULT", "Người lớn", "", 250_000, true)))

    override suspend fun schedule(day: LocalDate?): Result<ParkSchedule> =
        Result.success(ParkSchedule(day!!, "08:00", "22:00", false, "", true, 2000))

    override suspend fun purchase(
        typeId: Long,
        visitDate: LocalDate,
        quantity: Int,
        idempotencyKey: String,
    ): Result<List<Ticket>> {
        keys += idempotencyKey
        return nextResult
    }

    override suspend fun purchaseCart(items: Map<Long, Int>, date: LocalDate, key: String) =
        purchase(1, date, items.values.sum(), key)

    override suspend fun batchQr(ids: List<Long>): Result<QrCode> = error("unused")

    override suspend fun cancel(ticketId: Long): Result<Ticket> = error("unused")

    override suspend fun qr(ticketId: Long): Result<QrCode> = error("unused")
}

private class FakeWallet : WalletRepository {
    override suspend fun balance() = Result.success(1_000_000L)

    override suspend fun transactions() = Result.success(emptyList<WalletTransaction>())
}

@OptIn(ExperimentalCoroutinesApi::class)
class BuyTicketViewModelTest {
    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `retry after network error reuses the idempotency key so the wallet is charged once`() {
        val repo = FakeTickets()
        val vm = BuyTicketViewModel(repo, FakeWallet())
        assertEquals(500_000L, vm.uiState.value.copy(items = mapOf(1L to 2)).total)

        repo.nextResult = Result.failure(DataError.Network(IOException("timeout")))
        vm.purchase()
        repo.nextResult = Result.success(emptyList())
        vm.purchase()

        assertEquals(2, repo.keys.size)
        assertEquals(repo.keys[0], repo.keys[1])
    }

    @Test
    fun `changing the order produces a new idempotency key`() {
        val repo = FakeTickets()
        val vm = BuyTicketViewModel(repo, FakeWallet())
        repo.nextResult = Result.failure(DataError.Network(IOException("timeout")))
        vm.purchase()
        vm.changeQuantity(1L, +1)
        vm.purchase()
        assertNotEquals(repo.keys[0], repo.keys[1])
        assertEquals(2, vm.uiState.value.quantity)
    }

    @Test
    fun `quantity is clamped between 0 and 10`() {
        val vm = BuyTicketViewModel(FakeTickets(), FakeWallet())
        repeat(15) { vm.changeQuantity(1L, +1) }
        assertEquals(10, vm.uiState.value.quantity)
        repeat(15) { vm.changeQuantity(1L, -1) }
        assertEquals(0, vm.uiState.value.quantity)
    }

    @Test
    fun mixedCartCapsTotalAcrossTypes() {
        val vm = BuyTicketViewModel(FakeTickets(), FakeWallet())
        vm.changeQuantity(2L, 12)
        assertEquals(9, vm.uiState.value.items[2L])
        assertEquals(10, vm.uiState.value.quantity)
        vm.changeQuantity(1L, -1)
        assertEquals(false, vm.uiState.value.items.containsKey(1L))
    }

    @Test
    fun groupSelectionOnlyAllowsIssuedTickets() {
        val issued1 =
            Ticket(
                1,
                "Vé",
                LocalDate.now(),
                vn.atbm.park.core.model.TicketStatus.ISSUED,
                100,
                null,
                null,
            )
        val inside = issued1.copy(id = 2, status = vn.atbm.park.core.model.TicketStatus.CHECKED_IN)
        val issued2 = issued1.copy(id = 3, status = vn.atbm.park.core.model.TicketStatus.ISSUED)
        val list = listOf(issued1, inside, issued2)
        assertEquals(false, batchEligible(listOf(1), list, inside))
        assertEquals(true, batchEligible(listOf(1), list, issued2))
        assertEquals(false, batchEligible(listOf(1, 4, 5, 6, 7, 8, 9, 10, 11, 12), list, issued2))
    }
}
