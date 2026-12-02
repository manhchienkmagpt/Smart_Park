package vn.atbm.park.core.data

import vn.atbm.park.core.model.WalletTransaction
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.TopupRequest
import javax.inject.Inject

interface WalletRepository {
    suspend fun balance(): Result<Long>
    suspend fun topup(amount: Long, idempotencyKey: String): Result<WalletTransaction>
    suspend fun transactions(): Result<List<WalletTransaction>>
}

internal class DefaultWalletRepository @Inject constructor(private val api: ParkApi) : WalletRepository {
    override suspend fun balance() = apiCall { api.wallet().balance }
    override suspend fun topup(amount: Long, idempotencyKey: String) =
        apiCall { api.topup(idempotencyKey, TopupRequest(amount)).toModel() }
    override suspend fun transactions() = apiCall { api.transactions().map { it.toModel() } }
}
