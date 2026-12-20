package vn.atbm.park.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import vn.atbm.park.core.data.local.ParkDatabase
import vn.atbm.park.core.network.ServerConfigStore
import vn.atbm.park.core.network.ServerConnectionTester
import vn.atbm.park.core.network.ServerUrlParser
import javax.inject.Inject
import javax.inject.Singleton

interface ServerConnectionRepository {
    val currentUrl: StateFlow<String>
    val defaultUrl: String
    val pinnedCaFingerprint: String

    fun parseDisplayUrl(rawInput: String): Result<String>
    suspend fun connect(rawInput: String): Result<String>
    suspend fun resetToDefault(): Result<String>
}

@Singleton
internal class DefaultServerConnectionRepository @Inject constructor(
    private val store: ServerConfigStore,
    private val tester: ServerConnectionTester,
    private val database: ParkDatabase,
) : ServerConnectionRepository {

    override val currentUrl: StateFlow<String> = store.baseUrl
    override val defaultUrl: String get() = store.defaultBaseUrl
    override val pinnedCaFingerprint: String get() = store.pinnedCaSha256()

    override fun parseDisplayUrl(rawInput: String): Result<String> =
        ServerUrlParser.parse(rawInput).map { it.baseUrl }

    override suspend fun connect(rawInput: String): Result<String> {
        val verifiedUrl = tester.verify(rawInput).getOrElse { return Result.failure(it) }
        val previous = store.currentBaseUrl()
        store.save(verifiedUrl)
        if (previous != verifiedUrl) {
            withContext(Dispatchers.IO) { database.clearAllTables() }
        }
        return Result.success(verifiedUrl)
    }

    override suspend fun resetToDefault(): Result<String> {
        val previous = store.currentBaseUrl()
        store.resetToDefault()
        if (previous != store.defaultBaseUrl) {
            withContext(Dispatchers.IO) { database.clearAllTables() }
        }
        return Result.success(store.defaultBaseUrl)
    }
}
