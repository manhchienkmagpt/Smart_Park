package vn.atbm.park.feature.admin

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

@Serializable data object AdminDestination
@Serializable internal data object AdminUsersDestination
@Serializable internal data object AdminRidesDestination
@Serializable internal data object AdminTicketTypesDestination
@Serializable internal data object AdminSchedulesDestination
@Serializable internal data object AdminAuditDestination

fun NavGraphBuilder.adminGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    composable<AdminDestination> {
        AdminDashboardRoute(onBack = back) { section ->
            navController.navigate(
                when (section) {
                    AdminSection.Users -> AdminUsersDestination
                    AdminSection.Rides -> AdminRidesDestination
                    AdminSection.TicketTypes -> AdminTicketTypesDestination
                    AdminSection.Schedules -> AdminSchedulesDestination
                    AdminSection.Audit -> AdminAuditDestination
                },
            )
        }
    }
    composable<AdminUsersDestination> { AdminUsersRoute(back) }
    composable<AdminRidesDestination> { AdminRidesRoute(back) }
    composable<AdminTicketTypesDestination> { AdminTicketTypesRoute(back) }
    composable<AdminSchedulesDestination> { AdminSchedulesRoute(back) }
    composable<AdminAuditDestination> { AdminAuditRoute(back) }
}
