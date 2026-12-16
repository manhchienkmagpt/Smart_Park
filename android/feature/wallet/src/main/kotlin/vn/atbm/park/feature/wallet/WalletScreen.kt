/* Lucian UX/UI Prompt #035 (Money transfer amount) · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#035
 * Per-digit spring pop-up currency animation & quick-amount preset chips adapted for Smart Park ATBM Wallet.
 */
package vn.atbm.park.feature.wallet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.EmptyState
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.HeroBannerCard
import vn.atbm.park.core.designsystem.component.IconBadge
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.designsystem.displayDateTime
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.theme.ParkTheme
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

/**
 * Hiệu ứng chỉ những chữ số thay đổi mới nảy từ dưới lên theo lò xo —
 * chuyển thể trực tiếp từ Lucian #035 (.u035-num span.new).
 */
@Composable
private fun LucianAnimatedMoney(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        val len = text.length
        text.forEachIndexed { index, ch ->
            // Căn từ phải sang trái để hàng đơn vị/nghìn giữ vị trí khi đổi mệnh giá
            val slotFromRight = len - 1 - index
            androidx.compose.runtime.key(slotFromRight) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(
                            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
                        ) { (it * 0.65f).toInt() } + fadeIn()).togetherWith(
                            slideOutVertically { -(it * 0.45f).toInt() } + fadeOut(),
                        )
                    },
                    label = "u035_digit_$slotFromRight",
                ) { targetChar ->
                    Text(
                        text = targetChar.toString(),
                        style = style,
                        color = if (targetChar == '.') color.copy(alpha = 0.65f) else color,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WalletRoute(onBack: () -> Unit) {
    val vm: WalletViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var txFilter by rememberSaveable { mutableStateOf<TransactionType?>(null) }

    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }

    val filteredTxs = remember(s.transactions, txFilter) {
        if (txFilter == null) s.transactions else s.transactions.filter { it.type == txFilter }
    }

    ParkScaffold(
        title = "Ví của tôi",
        subtitle = "Chi tiêu nhanh gọn trong công viên",
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (s.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }

            item {
                val onHero = ParkTheme.colors.onHero
                HeroBannerCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("SỐ DƯ HIỆN CÓ", style = MaterialTheme.typography.labelSmall, color = onHero.copy(alpha = 0.88f))
                        Surface(color = Color.White.copy(alpha = 0.18f), shape = RoundedCornerShape(999.dp)) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Filled.AccountBalanceWallet, null, tint = onHero, modifier = Modifier.size(14.dp))
                                Text("Smart Park Pay", style = MaterialTheme.typography.labelSmall, color = onHero)
                            }
                        }
                    }
                    LucianAnimatedMoney(
                        text = s.balance?.let(::formatVnd) ?: "—",
                        style = MaterialTheme.typography.headlineLarge,
                        color = onHero,
                    )
                    Text(
                        "Dùng để mua vé tham quan, đặt trò chơi và nhận tiền hoàn tự động",
                        style = MaterialTheme.typography.bodySmall,
                        color = onHero.copy(alpha = 0.88f),
                    )
                }
            }

            item {
                SectionCard {
                    Text("Nạp thêm tiền vào ví", style = MaterialTheme.typography.titleMedium)
                    LucianAnimatedMoney(
                        text = "+" + formatVnd(s.topupAmount),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TOPUP_PRESETS.forEach { amount ->
                            val selected = amount == s.topupAmount
                            val chipInteraction = remember { MutableInteractionSource() }
                            val pressed by chipInteraction.collectIsPressedAsState()
                            val chipScale by animateFloatAsState(
                                targetValue = if (pressed) 0.92f else 1f,
                                animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                                label = "u035_chip_scale",
                            )
                            Surface(
                                onClick = { vm.selectAmount(amount) },
                                interactionSource = chipInteraction,
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.scale(chipScale),
                            ) {
                                Text(
                                    formatVnd(amount),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    PrimaryButton(
                        text = "Nạp ${formatVnd(s.topupAmount)} vào ví",
                        onClick = vm::topup,
                        loading = s.isToppingUp,
                        leadingIcon = Icons.Filled.AddCard,
                    )
                }
            }

            item { ErrorBanner(s.error, onRetry = vm::refresh) }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Lịch sử giao dịch", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = txFilter == null,
                                onClick = { txFilter = null },
                                label = { Text("Tất cả (${s.transactions.size})") },
                            )
                        }
                        item {
                            FilterChip(
                                selected = txFilter == TransactionType.TOPUP,
                                onClick = { txFilter = TransactionType.TOPUP },
                                label = { Text("Nạp tiền") },
                            )
                        }
                        item {
                            FilterChip(
                                selected = txFilter == TransactionType.PAYMENT,
                                onClick = { txFilter = TransactionType.PAYMENT },
                                label = { Text("Chi tiêu") },
                            )
                        }
                        item {
                            FilterChip(
                                selected = txFilter == TransactionType.REFUND,
                                onClick = { txFilter = TransactionType.REFUND },
                                label = { Text("Hoàn tiền") },
                            )
                        }
                    }
                }
            }

            if (filteredTxs.isEmpty() && !s.isLoading) {
                item {
                    EmptyState(
                        title = "Chưa có giao dịch nào",
                        message = "Các khoản nạp tiền, mua vé và hoàn tiền của bạn sẽ hiển thị rõ ràng tại đây.",
                        icon = Icons.Filled.ReceiptLong,
                    )
                }
            }

            items(filteredTxs, key = { it.id }) { tx ->
                TransactionRow(tx)
            }
        }
    }
}

@Composable
internal fun TransactionRow(tx: WalletTransaction, modifier: Modifier = Modifier) {
    val (label, icon, tone) = when (tx.type) {
        TransactionType.TOPUP -> Triple("Nạp tiền", Icons.Filled.AddCard, ChipTone.Success)
        TransactionType.PAYMENT -> Triple("Thanh toán", Icons.Filled.ShoppingBag, ChipTone.Danger)
        TransactionType.REFUND -> Triple("Hoàn tiền", Icons.Filled.Autorenew, ChipTone.Info)
    }
    val palette = tone.resolveColors()
    val amountColor = if (tx.amount >= 0) ParkTheme.colors.success.content else MaterialTheme.colorScheme.onSurface

    SectionCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(
                icon = icon,
                containerColor = palette.container,
                contentColor = palette.content,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tx.description.ifBlank { label },
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "$label • ${tx.createdAt.displayDateTime()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    (if (tx.amount > 0) "+" else "") + formatVnd(tx.amount),
                    color = amountColor,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Còn lại: ${formatVnd(tx.balanceAfter)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

fun NavGraphBuilder.walletScreen(navController: NavController) {
    composable<WalletDestination> { WalletRoute(onBack = navController::popBackStack) }
}
