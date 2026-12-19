package vn.atbm.park.feature.tickets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.data.WalletRepository
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.CollectEffects
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.TicketType

data class BuyTicketUiState(
    val isLoading: Boolean = true,
    val types: List<TicketType> = emptyList(),
    val items: Map<Long, Int> = emptyMap(),
    val schedule: vn.atbm.park.core.model.ParkSchedule? = null,
    val visitDate: LocalDate = parkToday(),
    val balance: Long? = null,
    val isPurchasing: Boolean = false,
    val error: String? = null,
) {
    val quantity
        get() = items.values.sum()

    val total: Long
        get() = types.sumOf { it.price * (items[it.id] ?: 0) }

    val canPurchase
        get() =
            quantity in 1..10 &&
                !isPurchasing &&
                schedule?.isClosed == false &&
                quantity <= (schedule?.available ?: 0)
}

@HiltViewModel
internal class BuyTicketViewModel
@Inject
constructor(private val tickets: TicketRepository, private val wallet: WalletRepository) :
    ViewModel() {
    private val _uiState = MutableStateFlow(BuyTicketUiState())
    val uiState: StateFlow<BuyTicketUiState> = _uiState.asStateFlow()
    private val _done = Channel<String>(Channel.BUFFERED)
    val done = _done.receiveAsFlow()

    // Một khoá cho một ý định mua: bấm lại sau lỗi mạng không bị trừ tiền hai lần
    private var idempotencyKey = UUID.randomUUID().toString()

    init {
        viewModelScope.launch {
            loadDay(parkToday())
            val types = tickets.ticketTypes()
            val balance = wallet.balance().getOrNull()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    types = types.getOrDefault(emptyList()),
                    items =
                        types.getOrNull()?.firstOrNull()?.let { t -> mapOf(t.id to 1) }.orEmpty(),
                    balance = balance,
                    error = types.exceptionOrNull()?.message,
                )
            }
        }
    }

    private fun edit(transform: BuyTicketUiState.() -> BuyTicketUiState) {
        idempotencyKey = UUID.randomUUID().toString() // đổi nội dung đơn → giao dịch mới
        _uiState.update { it.transform().copy(error = null) }
    }

    private fun loadDay(date: LocalDate) {
        viewModelScope.launch {
            val result = tickets.schedule(date)
            _uiState.update {
                if (it.visitDate == date)
                    it.copy(
                        schedule = result.getOrNull(),
                        error = result.exceptionOrNull()?.message,
                    )
                else it
            }
        }
    }

    fun selectDate(date: LocalDate) {
        edit { copy(visitDate = date, schedule = null) }
        loadDay(date)
    }

    fun changeQuantity(id: Long, delta: Int) = edit {
        val old = items[id] ?: 0
        val count = (old + delta).coerceIn(0, 10 - quantity + old)
        copy(items = if (count == 0) items - id else items + (id to count))
    }

    fun purchase() {
        val s = _uiState.value
        if (!s.canPurchase) return
        _uiState.update { it.copy(isPurchasing = true, error = null) }
        viewModelScope.launch {
            tickets
                .purchaseCart(s.items, s.visitDate, idempotencyKey)
                .onSuccess {
                    idempotencyKey = UUID.randomUUID().toString()
                    _done.send("Đã mua ${it.size} vé")
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isPurchasing = false) }
        }
    }
}

private fun DayOfWeek.shortVi(): String =
    when (this) {
        DayOfWeek.MONDAY -> "T2"
        DayOfWeek.TUESDAY -> "T3"
        DayOfWeek.WEDNESDAY -> "T4"
        DayOfWeek.THURSDAY -> "T5"
        DayOfWeek.FRIDAY -> "T6"
        DayOfWeek.SATURDAY -> "T7"
        DayOfWeek.SUNDAY -> "CN"
    }

@Composable
internal fun BuyTicketRoute(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: BuyTicketViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    CollectEffects(vm.done) { onDone(it) }
    val payment =
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (payment.value)
        vn.atbm.park.feature.wallet.PaymentFlow(
            s.total,
            vn.atbm.park.core.network.dto.Cart(
                s.visitDate.toString(),
                s.items.map { vn.atbm.park.core.network.dto.Line(it.key, it.value) },
            ),
            wallet = {
                payment.value = false
                vm.purchase()
            },
            close = { payment.value = false },
            success = {
                payment.value = false
                onDone("Đã thanh toán giỏ vé")
            },
        )
    val insufficientBalance = s.balance != null && s.balance!! < s.total

    ParkScaffold(
        title = "Mua vé tham quan",
        subtitle = "Thanh toán tức thì qua ví nội bộ",
        onBack = onBack,
        bottomBar = {
            if (!s.isLoading) {
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        "Tổng thanh toán (${s.quantity} vé)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        formatVnd(s.total),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                s.balance?.let { bal ->
                                    StatusChip(
                                        text = "Ví: ${formatVnd(bal)}",
                                        tone =
                                            if (insufficientBalance) ChipTone.Danger
                                            else ChipTone.Success,
                                    )
                                }
                            }
                            if (insufficientBalance) {
                                Text(
                                    "Số dư ví chưa đủ cho đơn này — hãy nạp thêm trong mục Ví nếu thanh toán bị từ chối.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            PrimaryButton(
                                text = "Thanh toán • ${formatVnd(s.total)}",
                                onClick = { payment.value = true },
                                enabled = s.canPurchase,
                                loading = s.isPurchasing,
                                leadingIcon = Icons.Filled.AccountBalanceWallet,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (s.isLoading) {
            LoadingBox(Modifier.padding(padding))
            return@ParkScaffold
        }
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("1. Chọn hạng vé", style = MaterialTheme.typography.titleMedium)
            s.types.forEach { type ->
                val count = s.items[type.id] ?: 0
                SectionCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(type.name, style = MaterialTheme.typography.titleMedium)
                            Text(formatVnd(type.price), color = MaterialTheme.colorScheme.primary)
                            if (type.fastPassQuota > 0) Text("${type.fastPassQuota} lượt Fast-Pass")
                            if (type.minHeightCm != null)
                                Text(
                                    "Từ ${type.minHeightCm} cm" +
                                        (type.maxHeightCm?.let { " đến $it cm" } ?: "")
                                )
                        }
                        FilledTonalIconButton(
                            { vm.changeQuantity(type.id, -1) },
                            enabled = count > 0,
                        ) {
                            Icon(Icons.Filled.Remove, "Giảm")
                        }
                        Text("$count")
                        FilledTonalIconButton(
                            { vm.changeQuantity(type.id, 1) },
                            enabled = s.quantity < 10,
                        ) {
                            Icon(Icons.Filled.Add, "Tăng")
                        }
                    }
                }
            }

            Text("2. Chọn ngày tham quan", style = MaterialTheme.typography.titleMedium)
            val today = parkToday()
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items((0L..60L).map { today.plusDays(it) }) { day ->
                    val selected = day == s.visitDate
                    Surface(
                        onClick = { vm.selectDate(day) },
                        shape = RoundedCornerShape(14.dp),
                        color =
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface,
                        border =
                            BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                    ) {
                        Column(
                            Modifier.width(76.dp).padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                if (day == today) "Hôm nay" else day.dayOfWeek.shortVi(),
                                style = MaterialTheme.typography.labelSmall,
                                color =
                                    if (selected)
                                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                day.display().take(5),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color =
                                    if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            Text(
                when {
                    s.schedule == null -> "Đang kiểm tra lịch…"
                    s.schedule?.isClosed == true -> "Ngày nghỉ"
                    else -> "Còn ${s.schedule?.available} vé • Tối đa 10 vé mỗi đơn"
                }
            )
            ErrorBanner(s.error)
            Spacer(Modifier.height(8.dp))
        }
    }
}
