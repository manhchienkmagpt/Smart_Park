package vn.atbm.park.feature.tickets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.data.WalletRepository
import vn.atbm.park.core.designsystem.component.CollectEffects
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.LoadingBox
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.model.TicketType
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class BuyTicketUiState(
    val isLoading: Boolean = true,
    val types: List<TicketType> = emptyList(),
    val selectedTypeId: Long? = null,
    val visitDate: LocalDate = parkToday(),
    val quantity: Int = 1,
    val balance: Long? = null,
    val isPurchasing: Boolean = false,
    val error: String? = null,
) {
    val selectedType: TicketType? get() = types.firstOrNull { it.id == selectedTypeId }
    val total: Long get() = (selectedType?.price ?: 0) * quantity
    val canPurchase: Boolean get() = selectedType != null && !isPurchasing
}

@HiltViewModel
internal class BuyTicketViewModel @Inject constructor(
    private val tickets: TicketRepository,
    private val wallet: WalletRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BuyTicketUiState())
    val uiState: StateFlow<BuyTicketUiState> = _uiState.asStateFlow()
    private val _done = Channel<String>(Channel.BUFFERED)
    val done = _done.receiveAsFlow()

    // Một khoá cho một ý định mua: bấm lại sau lỗi mạng không bị trừ tiền hai lần
    private var idempotencyKey = UUID.randomUUID().toString()

    init {
        viewModelScope.launch {
            val types = tickets.ticketTypes()
            val balance = wallet.balance().getOrNull()
            _uiState.update {
                it.copy(
                    isLoading = false, types = types.getOrDefault(emptyList()),
                    selectedTypeId = types.getOrNull()?.firstOrNull()?.id, balance = balance,
                    error = types.exceptionOrNull()?.message,
                )
            }
        }
    }

    private fun edit(transform: BuyTicketUiState.() -> BuyTicketUiState) {
        idempotencyKey = UUID.randomUUID().toString() // đổi nội dung đơn → giao dịch mới
        _uiState.update { it.transform().copy(error = null) }
    }

    fun selectType(id: Long) = edit { copy(selectedTypeId = id) }
    fun selectDate(date: LocalDate) = edit { copy(visitDate = date) }
    fun changeQuantity(delta: Int) = edit { copy(quantity = (quantity + delta).coerceIn(1, 10)) }

    fun purchase() {
        val s = _uiState.value
        val type = s.selectedType ?: return
        _uiState.update { it.copy(isPurchasing = true, error = null) }
        viewModelScope.launch {
            tickets.purchase(type.id, s.visitDate, s.quantity, idempotencyKey)
                .onSuccess {
                    idempotencyKey = UUID.randomUUID().toString()
                    _done.send("Đã mua ${it.size} vé ${type.name}")
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isPurchasing = false) }
        }
    }
}

@Composable
internal fun BuyTicketRoute(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: BuyTicketViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    CollectEffects(vm.done) { onDone(it) }
    ParkScaffold("Mua vé tham quan", onBack = onBack) { padding ->
        if (s.isLoading) {
            LoadingBox(Modifier.padding(padding))
            return@ParkScaffold
        }
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("1. Chọn loại vé", style = MaterialTheme.typography.titleMedium)
            s.types.forEach { type ->
                SectionCard(
                    Modifier.selectable(selected = type.id == s.selectedTypeId, role = Role.RadioButton) { vm.selectType(type.id) },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = type.id == s.selectedTypeId, onClick = null)
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(type.name, style = MaterialTheme.typography.titleMedium)
                            Text(type.description, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(formatVnd(type.price), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Text("2. Ngày tham quan", style = MaterialTheme.typography.titleMedium)
            val today = parkToday()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((0L..13L).map { today.plusDays(it) }) { day ->
                    FilterChip(
                        selected = day == s.visitDate,
                        onClick = { vm.selectDate(day) },
                        label = { Text(if (day == today) "Hôm nay" else day.display().take(5)) },
                    )
                }
            }
            Text("3. Số lượng", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FilledTonalIconButton(onClick = { vm.changeQuantity(-1) }, enabled = s.quantity > 1) {
                    Icon(Icons.Filled.Remove, "Giảm")
                }
                Text("${s.quantity}", style = MaterialTheme.typography.headlineMedium)
                FilledTonalIconButton(onClick = { vm.changeQuantity(1) }, enabled = s.quantity < 10) {
                    Icon(Icons.Filled.Add, "Tăng")
                }
            }
            SectionCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                Text("Tổng thanh toán: ${formatVnd(s.total)}", style = MaterialTheme.typography.titleLarge)
                s.balance?.let { Text("Số dư ví hiện tại: ${formatVnd(it)}") }
                Text("Ngày ${s.visitDate.display()} • thanh toán bằng ví nội bộ", style = MaterialTheme.typography.bodySmall)
            }
            ErrorBanner(s.error)
            PrimaryButton("Thanh toán", vm::purchase, enabled = s.canPurchase, loading = s.isPurchasing)
        }
    }
}
