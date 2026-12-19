package vn.atbm.park.core.data

import javax.inject.Inject
import vn.atbm.park.core.model.WalletTransaction
import vn.atbm.park.core.network.ParkApi

interface WalletRepository {
    suspend fun balance(): Result<Long>

    suspend fun transactions(): Result<List<WalletTransaction>>
}

internal class DefaultWalletRepository @Inject constructor(private val api: ParkApi) :
    WalletRepository {
    override suspend fun balance() = apiCall { api.wallet().balance }

    override suspend fun transactions() = apiCall { api.transactions().map { it.toModel() } }
}
