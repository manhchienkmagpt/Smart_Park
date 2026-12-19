package vn.atbm.park.feature.rides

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
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.designsystem.component.DynamicQr
import vn.atbm.park.core.designsystem.component.ParkScaffold
import javax.inject.Inject

@Serializable data object RidesDestination
@Serializable data object MyRidesDestination
@Serializable data class RideDetailDestination(val rideId: Long)
@Serializable internal data class RideQrDestination(val kind: String, val id: Long)

@HiltViewModel
internal class RideQrViewModel @Inject constructor(val repository: RideRepository) : ViewModel()

fun NavGraphBuilder.ridesGraph(navController: NavController,visitor:Boolean) {
    composable<RidesDestination> {
        RidesRoute(
            visitor=visitor,
            onBack = navController::popBackStack,
            onOpen = { navController.navigate(RideDetailDestination(it)) },
            onMyRides = { navController.navigate(MyRidesDestination) },
        )
    }
    composable<RideDetailDestination> {
        RideDetailRoute(
            onWalkQr={navController.navigate(RideQrDestination("QUEUE",it))},
            onBack = navController::popBackStack,
            onOpenMyRides = { navController.navigate(MyRidesDestination) },
        )
    }
    composable<MyRidesDestination> {
        MyRidesRoute(
            onBack = navController::popBackStack,
            onBookingQr = { navController.navigate(RideQrDestination("BOOKING", it)) },
            onQueueQr = { navController.navigate(RideQrDestination("QUEUE", it)) },
        )
    }
    composable<RideQrDestination> { entry ->
        val route = entry.toRoute<RideQrDestination>()
        val vm: RideQrViewModel = hiltViewModel()
        val isBooking = route.kind == "BOOKING"
        ParkScaffold("QR lượt chơi", onBack = navController::popBackStack) { padding ->
            DynamicQr(
                title = if (isBooking) "Lượt đặt #${route.id}" else "Lượt xếp hàng #${route.id}",
                subtitle = "Đưa mã cho nhân viên tại cổng trò chơi",
                fetch = { if (isBooking) vm.repository.bookingQr(route.id) else vm.repository.queueQr(route.id) },
                modifier = Modifier.padding(padding),
            )
        }
    }
}
