package vn.atbm.park.feature.tickets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketStatus

internal fun TicketStatus.label(): Pair<String, ChipTone> = when (this) {
    TicketStatus.ISSUED -> "Chưa sử dụng" to ChipTone.Info
    TicketStatus.CHECKED_IN -> "Đang trong công viên" to ChipTone.Success
    TicketStatus.CHECKED_OUT -> "Đã ra về" to ChipTone.Neutral
    TicketStatus.CANCELLED -> "Đã huỷ" to ChipTone.Danger
    TicketStatus.EXPIRED -> "Hết hạn" to ChipTone.Warning
}

@Composable
internal fun TicketsRoute(onBack: () -> Unit, onBuy: () -> Unit, onShowQr: (Long) -> Unit) {
    val vm: TicketsViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    ParkScaffold(
        "Vé của tôi", onBack = onBack, snackbarHostState = snackbar,
        actions = { IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") } },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onBuy, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Mua vé") })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.isRefreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }
            if (s.tickets.isEmpty() && !s.isRefreshing) {
                item { EmptyState("Chưa có vé", "Mua vé để bắt đầu hành trình vui chơi", Icons.Filled.ConfirmationNumber) }
            }
            items(s.tickets, key = { it.id }) { ticket ->
                TicketCard(ticket, onShowQr = { onShowQr(ticket.id) }, onCancel = { vm.cancel(ticket.id) })
            }
        }
    }
}

@Composable
internal fun TicketCard(ticket: Ticket, onShowQr: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val (label, tone) = ticket.status.label()
    val today = parkToday()
    SectionCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ticket.ticketTypeName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusChip(label, tone)
        }
        Text("Ngày tham quan: ${ticket.visitDate.display()}  •  Mã vé #${ticket.id}")
        Text(formatVnd(ticket.pricePaid), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ticket.checkedInAt?.let { Text("Vào cổng lúc ${it.displayTime()}", style = MaterialTheme.typography.bodySmall) }
        ticket.checkedOutAt?.let { Text("Ra cổng lúc ${it.displayTime()}", style = MaterialTheme.typography.bodySmall) }
        Row {
            val qrAvailable = ticket.visitDate == today &&
                ticket.status in setOf(TicketStatus.ISSUED, TicketStatus.CHECKED_IN)
            if (qrAvailable) {
                Button(onClick = onShowQr) {
                    Icon(Icons.Filled.QrCode2, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (ticket.status == TicketStatus.ISSUED) "QR vào cổng" else "QR ra cổng")
                }
            }
            if (ticket.status == TicketStatus.ISSUED && ticket.visitDate.isAfter(today)) {
                TextButton(onClick = onCancel) { Text("Huỷ & hoàn tiền") }
            }
        }
    }
}
