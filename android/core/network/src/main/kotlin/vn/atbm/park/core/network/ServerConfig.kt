package vn.atbm.park.core.network

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URLDecoder
import javax.inject.Inject
import javax.inject.Singleton

data class ParsedServerEndpoint(
    val baseUrl: String,
    val caFingerprint: String? = null,
)

/**
 * Phân tích & kiểm định địa chỉ máy chủ từ mã QR hoặc nhập tay.
 * Chỉ chấp nhận HTTPS hợp lệ (không HTTP, không thông tin đăng nhập trong URL).
 */
object ServerUrlParser {
    private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")
    private val HOST_ONLY_HINT = Regex("^[A-Za-z0-9.-]+(:[0-9]{1,5})?(/.*)?$")

    fun parse(rawInput: String): Result<ParsedServerEndpoint> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Vui lòng quét mã QR hoặc nhập địa chỉ máy chủ."))
        }
        if (trimmed.startsWith("smartpark://", ignoreCase = true)) {
            return parseDeepLink(trimmed)
        }
        return parseHttpsCandidate(trimmed, allowImplicitHttps = true)
    }

    private fun parseDeepLink(raw: String): Result<ParsedServerEndpoint> {
        val uri = runCatching { URI(raw) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Mã QR liên kết máy chủ không hợp lệ."))
        if (!uri.host.equals("connect", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Mã QR không phải mã kết nối máy chủ Smart Park."))
        }
        val params = parseQueryParams(uri.rawQuery.orEmpty())
        val targetUrl = params["url"]
            ?: return Result.failure(IllegalArgumentException("Mã QR thiếu địa chỉ máy chủ (url)."))
        val fpRaw = params["fp"]
        val fp = parseFingerprint(fpRaw).getOrElse { return Result.failure(it) }
        val base = parseHttpsCandidate(targetUrl, allowImplicitHttps = false)
            .getOrElse { return Result.failure(it) }
        return Result.success(base.copy(caFingerprint = fp ?: base.caFingerprint))
    }

    private fun parseHttpsCandidate(raw: String, allowImplicitHttps: Boolean): Result<ParsedServerEndpoint> {
        val trimmed = raw.trim()
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) ->
                return Result.failure(IllegalArgumentException("Chỉ chấp nhận kết nối HTTPS bảo mật (không hỗ trợ HTTP)."))
            trimmed.contains("://") ->
                return Result.failure(IllegalArgumentException("Định dạng mã QR hoặc địa chỉ máy chủ không hợp lệ."))
            allowImplicitHttps && HOST_ONLY_HINT.matches(trimmed) -> "https://$trimmed"
            else ->
                return Result.failure(IllegalArgumentException("Địa chỉ máy chủ không hợp lệ (vd. 192.168.1.20 hoặc https://192.168.1.20/)."))
        }

        val httpUrl = withScheme.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Địa chỉ HTTPS không đúng định dạng."))
        if (httpUrl.scheme != "https") {
            return Result.failure(IllegalArgumentException("Chỉ chấp nhận kết nối HTTPS bảo mật."))
        }
        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) {
            return Result.failure(IllegalArgumentException("Địa chỉ máy chủ không được chứa thông tin đăng nhập."))
        }
        if (httpUrl.host.isBlank()) {
            return Result.failure(IllegalArgumentException("Thiếu địa chỉ IP hoặc tên miền máy chủ."))
        }
        val fp = parseFingerprint(httpUrl.queryParameter("fp")).getOrElse { return Result.failure(it) }
        val origin = if (httpUrl.port == 443) {
            "https://${httpUrl.host}/"
        } else {
            "https://${httpUrl.host}:${httpUrl.port}/"
        }
        return Result.success(ParsedServerEndpoint(baseUrl = origin, caFingerprint = fp))
    }

    private fun parseFingerprint(raw: String?): Result<String?> {
        if (raw.isNullOrBlank()) return Result.success(null)
        val clean = raw.trim()
        return if (HEX_64.matches(clean)) {
            Result.success(clean.lowercase())
        } else {
            Result.failure(IllegalArgumentException("Dấu vân tay chứng chỉ CA trong mã QR không hợp lệ."))
        }
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedValue = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            map[decodedKey] = decodedValue
        }
        return map
    }
}

interface ServerConfigStore {
    val defaultBaseUrl: String
    val baseUrl: StateFlow<String>
    fun currentBaseUrl(): String
    fun currentHttpUrl(): HttpUrl
    fun pinnedCaSha256(): String
    suspend fun save(normalizedBaseUrl: String)
    suspend fun resetToDefault()
}

private val Context.serverConfigDataStore: DataStore<Preferences> by preferencesDataStore("server_config")

@Singleton
internal class DataStoreServerConfigStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : ServerConfigStore {

    override val defaultBaseUrl: String = BuildConfig.BASE_URL.let {
        if (it.endsWith("/")) it else "$it/"
    }

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var cachedUrl: String = defaultBaseUrl
    @Volatile private var loaded: Boolean = false

    private val _baseUrl = MutableStateFlow(defaultBaseUrl)
    override val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private val caFingerprint: String by lazy { ParkTrust.caSha256(context) }

    init {
        scope.launch { ensureLoaded() }
    }

    override fun currentBaseUrl(): String {
        if (!loaded) runBlocking { ensureLoaded() }
        return cachedUrl
    }

    override fun currentHttpUrl(): HttpUrl = currentBaseUrl().toHttpUrl()

    override fun pinnedCaSha256(): String = caFingerprint

    override suspend fun save(normalizedBaseUrl: String) = mutex.withLock {
        val parsed = ServerUrlParser.parse(normalizedBaseUrl).getOrThrow()
        context.serverConfigDataStore.edit { it[KEY_BASE_URL] = parsed.baseUrl }
        cachedUrl = parsed.baseUrl
        loaded = true
        _baseUrl.value = parsed.baseUrl
    }

    override suspend fun resetToDefault() = mutex.withLock {
        context.serverConfigDataStore.edit { it.remove(KEY_BASE_URL) }
        cachedUrl = defaultBaseUrl
        loaded = true
        _baseUrl.value = defaultBaseUrl
    }

    private suspend fun ensureLoaded() = mutex.withLock {
        if (loaded) return
        val stored = runCatching {
            context.serverConfigDataStore.data.first()[KEY_BASE_URL]
        }.getOrNull()
        val valid = stored?.let { ServerUrlParser.parse(it).getOrNull()?.baseUrl } ?: defaultBaseUrl
        cachedUrl = valid
        loaded = true
        _baseUrl.value = valid
    }

    private companion object {
        val KEY_BASE_URL = stringPreferencesKey("base_url")
    }
}
