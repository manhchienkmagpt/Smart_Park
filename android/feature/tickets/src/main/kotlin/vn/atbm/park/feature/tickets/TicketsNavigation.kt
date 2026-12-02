package vn.atbm.park.feature.tickets

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.Serializable
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.designsystem.component.DynamicQr
import vn.atbm.park.core.designsystem.component.ParkScaffold
import javax.inject.Inject

@Serializable data object TicketsDestination
@Serializable internal data object BuyTicketDestination
@Serializable internal data class TicketQrDestination(val ticketId: Long)

@HiltViewModel
internal class TicketQrViewModel @Inject constructor(val repository: TicketRepository) : ViewModel()

fun NavGraphBuilder.ticketsGraph(navController: NavController, onMessage: (String) -> Unit) {
    composable<TicketsDestination> {
        TicketsRoute(
            onBack = navController::popBackStack,
            onBuy = { navController.navigate(BuyTicketDestination) },
            onShowQr = { navController.navigate(TicketQrDestination(it)) },
        )
    }
    composable<BuyTicketDestination> {
        BuyTicketRoute(onBack = navController::popBackStack) { msg ->
            onMessage(msg)
            navController.popBackStack()
        }
    }
    composable<TicketQrDestination> { entry ->
        val id = entry.toRoute<TicketQrDestination>().ticketId
        val vm: TicketQrViewModel = hiltViewModel()
        ParkScaffold("Vé điện tử", onBack = navController::popBackStack) { padding ->
            DynamicQr(
                title = "Vé #$id",
                subtitle = "Đưa mã này cho nhân viên tại cổng để check-in / check-out",
                fetch = { vm.repository.qr(id) },
                modifier = Modifier.padding(padding),
            )
        }
    }
}
