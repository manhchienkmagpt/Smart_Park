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
import javax.inject.Inject
import kotlinx.serialization.Serializable
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.designsystem.component.DynamicQr
import vn.atbm.park.core.designsystem.component.ParkScaffold

@Serializable data object TicketsDestination

@Serializable data object BuyTicketDestination

@Serializable internal data class TicketQrDestination(val ids: String)

@HiltViewModel
internal class TicketQrViewModel @Inject constructor(val repository: TicketRepository) :
    ViewModel()

fun NavGraphBuilder.ticketsGraph(navController: NavController, onMessage: (String) -> Unit) {
    composable<TicketsDestination> {
        TicketsRoute(
            onBack = navController::popBackStack,
            onBuy = { navController.navigate(BuyTicketDestination) },
            onShowQr = { navController.navigate(TicketQrDestination(it.joinToString(","))) },
        )
    }
    composable<BuyTicketDestination> {
        BuyTicketRoute(onBack = navController::popBackStack) { msg ->
            onMessage(msg)
            navController.popBackStack()
            if (navController.currentDestination?.route != TicketsDestination::class.qualifiedName)
                navController.navigate(TicketsDestination) { launchSingleTop = true }
        }
    }
    composable<TicketQrDestination> { entry ->
        val ids = entry.toRoute<TicketQrDestination>().ids.split(",").map(String::toLong)
        val vm: TicketQrViewModel = hiltViewModel()
        ParkScaffold("Vé điện tử", onBack = navController::popBackStack) { padding ->
            DynamicQr(
                title = if (ids.size == 1) "Vé #${ids.first()}" else "QR nhóm • ${ids.size} vé",
                subtitle = "Đưa mã này cho nhân viên tại cổng để vào hoặc ra công viên",
                fetch = {
                    if (ids.size == 1) vm.repository.qr(ids.first()) else vm.repository.batchQr(ids)
                },
                modifier = Modifier.padding(padding),
            )
        }
    }
}
