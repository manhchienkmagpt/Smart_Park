package vn.atbm.park.feature.tickets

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
import java.io.IOException
import java.time.LocalDate

private class FakeTickets : TicketRepository {
    val keys = mutableListOf<String>()
    var nextResult: Result<List<Ticket>> = Result.success(emptyList())
    override val tickets = emptyFlow<List<Ticket>>()
    override suspend fun refreshTickets() = Result.success(Unit)
    override suspend fun ticketTypes() = Result.success(listOf(TicketType(1, "ADULT", "Người lớn", "", 250_000, true)))
    override suspend fun schedule(day: LocalDate?): Result<ParkSchedule> = error("unused")
    override suspend fun purchase(typeId: Long, visitDate: LocalDate, quantity: Int, idempotencyKey: String): Result<List<Ticket>> {
        keys += idempotencyKey
        return nextResult
    }
    override suspend fun cancel(ticketId: Long): Result<Ticket> = error("unused")
    override suspend fun qr(ticketId: Long): Result<QrCode> = error("unused")
}

private class FakeWallet : WalletRepository {
    override suspend fun balance() = Result.success(1_000_000L)
    override suspend fun topup(amount: Long, idempotencyKey: String): Result<WalletTransaction> = error("unused")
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
        assertEquals(500_000L, vm.uiState.value.copy(quantity = 2).total)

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
        vm.changeQuantity(+1)
        vm.purchase()
        assertNotEquals(repo.keys[0], repo.keys[1])
        assertEquals(2, vm.uiState.value.quantity)
    }

    @Test
    fun `quantity is clamped between 1 and 10`() {
        val vm = BuyTicketViewModel(FakeTickets(), FakeWallet())
        repeat(15) { vm.changeQuantity(+1) }
        assertEquals(10, vm.uiState.value.quantity)
        repeat(15) { vm.changeQuantity(-1) }
        assertEquals(1, vm.uiState.value.quantity)
    }
}
