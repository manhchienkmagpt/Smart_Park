/* Lucian UX/UI Prompt #461 (Boarding pass) & #298 (Tear-off discount coupon)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#461
 * Event boarding-pass card layout with perforated stub adapted for Smart Park ATBM tickets.
 */
package vn.atbm.park.feature.tickets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.SmartParkLogoMark
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.component.TicketPassCard
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.displayTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketStatus

internal fun batchEligible(selected:List<Long>,tickets:List<Ticket>,ticket:Ticket):Boolean {
    if(ticket.id in selected)return true
    val inside=selected.firstOrNull()?.let{ id->tickets.firstOrNull{it.id==id}?.status==TicketStatus.CHECKED_IN }
    return selected.size<10 && (inside==null || inside==(ticket.status==TicketStatus.CHECKED_IN))
}

internal fun TicketStatus.label(): Pair<String, ChipTone> = when (this) {
    TicketStatus.ISSUED -> "Chưa sử dụng" to ChipTone.Info
    TicketStatus.TEMP_OUT -> "Tạm ra ngoài" to ChipTone.Warning
    TicketStatus.CHECKED_IN -> "Đang trong công viên" to ChipTone.Success
    TicketStatus.CHECKED_OUT -> "Đã ra về" to ChipTone.Neutral
    TicketStatus.CANCELLED -> "Đã huỷ" to ChipTone.Danger
    TicketStatus.EXPIRED -> "Hết hạn" to ChipTone.Warning
}

private enum class TicketFilter(val title: String) {
    ALL("Tất cả"),
    ACTIVE("Khả dụng"),
    HISTORY("Lịch sử"),
}

@Composable
internal fun TicketsRoute(onBack: () -> Unit, onBuy: () -> Unit, onShowQr: (List<Long>) -> Unit) {
    val vm: TicketsViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(vm) { vn.atbm.park.core.data.ParkEvents.events.collect { vm.refresh() } }
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selection by remember(s.tickets) { mutableStateOf(emptyList<Long>()) }
    var filter by rememberSaveable { mutableStateOf(TicketFilter.ALL) }
    var pendingCancelTicket by remember { mutableStateOf<Ticket?>(null) }

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    pendingCancelTicket?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingCancelTicket = null },
            title = { Text("Huỷ vé #${target.id}?") },
            text = {
                Text("Vé ${target.ticketTypeName} ngày ${target.visitDate.display()} sẽ được huỷ và hoàn ${formatVnd(target.pricePaid)} về ví nội bộ.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        pendingCancelTicket = null
                        vm.cancel(id)
                    },
                ) {
                    Text("Xác nhận huỷ", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCancelTicket = null }) { Text("Giữ vé") }
            },
        )
    }

    val activeTickets = remember(s.tickets) {
        s.tickets.filter { it.status in setOf(TicketStatus.ISSUED, TicketStatus.TEMP_OUT, TicketStatus.CHECKED_IN) }
    }
    val filteredTickets = remember(s.tickets, filter) {
        when (filter) {
            TicketFilter.ALL -> s.tickets
            TicketFilter.ACTIVE -> activeTickets
            TicketFilter.HISTORY -> s.tickets.filterNot { it.status in setOf(TicketStatus.ISSUED, TicketStatus.TEMP_OUT, TicketStatus.CHECKED_IN) }
        }
    }

    ParkScaffold(
        title = "Vé của tôi",
        subtitle = "${activeTickets.size} vé khả dụng",
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if(selection.isEmpty()) onBuy() else onShowQr(selection) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(if(selection.isEmpty()) "Mua vé" else "Xuất QR nhóm (${selection.size} vé)", fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (s.isRefreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }

            if (s.tickets.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TicketFilter.entries) { item ->
                            val count = when (item) {
                                TicketFilter.ALL -> s.tickets.size
                                TicketFilter.ACTIVE -> activeTickets.size
                                TicketFilter.HISTORY -> s.tickets.size - activeTickets.size
                            }
                            FilterChip(
                                selected = filter == item,
                                onClick = { filter = item },
                                label = { Text("${item.title} ($count)") },
                            )
                        }
                    }
                }
            }

            if (filteredTickets.isEmpty() && !s.isRefreshing) {
                item {
                    EmptyState(
                        title = if (s.tickets.isEmpty()) "Chưa có vé tham quan" else "Không có vé trong mục này",
                        message = if (s.tickets.isEmpty()) "Mua vé điện tử để qua cổng nhanh chóng chỉ với một lần quét."
                        else "Thử chuyển sang bộ lọc khác để xem các vé còn lại.",
                        icon = Icons.Filled.ConfirmationNumber,
                        action = if (s.tickets.isEmpty()) {
                            {
                                Button(onClick = onBuy, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Icon(Icons.Filled.Add, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mua vé ngay")
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }

            items(filteredTickets.sortedByDescending { it.orderId ?: 0L }, key = { it.id }) { ticket ->
                if(ticket.visitDate==parkToday() && ticket in activeTickets){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        androidx.compose.material3.Checkbox(ticket.id in selection,{ selected->
                            selection=if(selected)selection+ticket.id else selection-ticket.id
                        },enabled=batchEligible(selection,s.tickets,ticket))
                        Text("Chọn vé #${ticket.id} • Đơn ${ticket.orderId ?: "cũ"}")
                    }
                }
                TicketCard(
                    ticket = ticket,
                    onShowQr = { onShowQr(listOf(ticket.id)) },
                    onCancel = { pendingCancelTicket = ticket },
                )
            }
        }
    }
}

@Composable
internal fun TicketCard(ticket: Ticket, onShowQr: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val (label, tone) = ticket.status.label()
    val palette = tone.resolveColors()
    val today = parkToday()
    val qrAvailable = ticket.visitDate == today && ticket.status in setOf(TicketStatus.ISSUED, TicketStatus.TEMP_OUT, TicketStatus.CHECKED_IN)
    val canCancel = ticket.status == TicketStatus.ISSUED && !ticket.visitDate.isBefore(today)

    TicketPassCard(
        modifier = modifier,
        accentStripeColor = palette.content,
        upperContent = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SmartParkLogoMark(size = 18.dp, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    "SMART PARK • Mã vé #${ticket.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(label, tone)
            }
            if(ticket.fastPassRemaining>0)Text("Còn ${ticket.fastPassRemaining} lượt Fast-Pass")
            Text(ticket.ticketTypeName, style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("NGÀY THAM QUAN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (ticket.visitDate == today) "Hôm nay (${ticket.visitDate.display()})" else ticket.visitDate.display(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("GIÁ ĐÃ THANH TOÁN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        formatVnd(ticket.pricePaid),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (ticket.checkedInAt != null || ticket.checkedOutAt != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                    ticket.checkedInAt?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Login, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Vào: ${it.displayTime()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    ticket.checkedOutAt?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Logout, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Ra: ${it.displayTime()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        stubContent = {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (qrAvailable) {
                    Button(
                        onClick = onShowQr,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.QrCode2, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if(ticket.status==TicketStatus.CHECKED_IN) "QR ra cổng" else "QR vào cổng",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    Text(
                        when {
                            ticket.status == TicketStatus.ISSUED && !ticket.visitDate.isBefore(today) ->
                                "Mã QR tự kích hoạt vào ngày ${ticket.visitDate.display()}"
                            ticket.status == TicketStatus.CHECKED_OUT -> "Chuyến tham quan đã hoàn tất"
                            ticket.status == TicketStatus.CANCELLED -> "Vé đã được hoàn tiền vào ví"
                            else -> "Vé không còn hiệu lực quét cổng"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (canCancel) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Huỷ & hoàn tiền", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
    )
}
