package vn.atbm.park.feature.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import vn.atbm.park.core.data.WalletRepository
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.displayDateTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.model.TransactionType
import vn.atbm.park.core.model.WalletTransaction
import java.util.UUID
import javax.inject.Inject

@Serializable data object WalletDestination

internal val TOPUP_PRESETS = listOf(50_000L, 100_000L, 200_000L, 500_000L, 1_000_000L)

data class WalletUiState(
    val balance: Long? = null,
    val transactions: List<WalletTransaction> = emptyList(),
    val topupAmount: Long = TOPUP_PRESETS[1],
    val isLoading: Boolean = true,
    val isToppingUp: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
internal class WalletViewModel @Inject constructor(private val repository: WalletRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(WalletUiState())
    val uiState: StateFlow<WalletUiState> = _uiState.asStateFlow()
    private var topupKey = UUID.randomUUID().toString()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val balance = repository.balance()
            val txs = repository.transactions()
            _uiState.update {
                it.copy(
                    balance = balance.getOrNull() ?: it.balance, transactions = txs.getOrDefault(it.transactions),
                    isLoading = false, error = (balance.exceptionOrNull() ?: txs.exceptionOrNull())?.message,
                )
            }
        }
    }

    fun selectAmount(amount: Long) {
        topupKey = UUID.randomUUID().toString()
        _uiState.update { it.copy(topupAmount = amount, error = null) }
    }

    fun topup() {
        val amount = _uiState.value.topupAmount
        _uiState.update { it.copy(isToppingUp = true, error = null) }
        viewModelScope.launch {
            repository.topup(amount, topupKey)
                .onSuccess {
                    topupKey = UUID.randomUUID().toString()
                    _uiState.update { s -> s.copy(message = "Đã nạp ${formatVnd(amount)}") }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
            _uiState.update { it.copy(isToppingUp = false) }
        }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }
}

@Composable
internal fun WalletRoute(onBack: () -> Unit) {
    val vm: WalletViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }
    ParkScaffold("Ví của tôi", onBack = onBack, snackbarHostState = snackbar) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item {
                SectionCard(containerColor = MaterialTheme.colorScheme.primary) {
                    Text("Số dư khả dụng", color = MaterialTheme.colorScheme.onPrimary)
                    Text(s.balance?.let(::formatVnd) ?: "—", style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            item {
                SectionCard {
                    Text("Nạp tiền (giả lập)", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TOPUP_PRESETS) { amount ->
                            FilterChip(selected = amount == s.topupAmount, onClick = { vm.selectAmount(amount) },
                                label = { Text(formatVnd(amount)) })
                        }
                    }
                    PrimaryButton("Nạp ${formatVnd(s.topupAmount)}", vm::topup, loading = s.isToppingUp)
                }
            }
            item { ErrorBanner(s.error, onRetry = vm::refresh) }
            item { Text("Lịch sử giao dịch", style = MaterialTheme.typography.titleMedium) }
            items(s.transactions, key = { it.id }) { tx -> TransactionRow(tx) }
        }
    }
}

@Composable
internal fun TransactionRow(tx: WalletTransaction, modifier: Modifier = Modifier) {
    val color = if (tx.amount >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    val label = when (tx.type) {
        TransactionType.TOPUP -> "Nạp tiền"
        TransactionType.PAYMENT -> "Thanh toán"
        TransactionType.REFUND -> "Hoàn tiền"
    }
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text("$label • ${tx.description}", style = MaterialTheme.typography.bodyMedium)
            Text(tx.createdAt.displayDateTime(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text((if (tx.amount > 0) "+" else "") + formatVnd(tx.amount), color = color,
            style = MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider()
}

fun NavGraphBuilder.walletScreen(navController: NavController) {
    composable<WalletDestination> { WalletRoute(onBack = navController::popBackStack) }
}
