package vn.atbm.park.core.model

import java.time.Instant

enum class TransactionType { TOPUP, PAYMENT, REFUND }

data class WalletTransaction(
    val id: Long,
    val type: TransactionType,
    val amount: Long,
    val balanceAfter: Long,
    val description: String,
    val createdAt: Instant,
    val userId: Long? = null,
)
