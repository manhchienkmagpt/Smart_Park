package vn.atbm.park.core.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton

data class AuthTokens(val accessToken: String, val refreshToken: String)

interface TokenStore {
    /** Đọc đồng bộ — gọi từ OkHttp interceptor (luồng nền). */
    fun current(): AuthTokens?
    suspend fun save(tokens: AuthTokens)
    suspend fun clear()
}

private val Context.secureDataStore: DataStore<Preferences> by preferencesDataStore("secure_session")

/**
 * Token chỉ được ghi xuống đĩa ở dạng ciphertext AES-GCM (khoá Keystore); bản rõ chỉ nằm trong
 * bộ nhớ (skill token-storage). Không bao giờ log token.
 */
@Singleton
internal class EncryptedTokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: SecretCipher,
) : TokenStore {

    @Volatile private var cache: AuthTokens? = null
    @Volatile private var loaded = false

    // Tuần tự hoá load/save/clear: một lần load chậm không được ghi đè token vừa lưu
    private val mutex = Mutex()

    override fun current(): AuthTokens? {
        if (!loaded) runBlocking { mutex.withLock { if (!loaded) load() } }
        return cache
    }

    private suspend fun load() {
        val prefs = context.secureDataStore.data.first()
        cache = try {
            val access = prefs[KEY_ACCESS]?.let(::decrypt)
            val refresh = prefs[KEY_REFRESH]?.let(::decrypt)
            if (access != null && refresh != null) AuthTokens(access, refresh) else null
        } catch (e: GeneralSecurityException) {
            // Khoá Keystore bị mất/đổi (vd. khôi phục backup sang máy khác) → bỏ phiên cũ
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        loaded = true
    }

    override suspend fun save(tokens: AuthTokens) = mutex.withLock {
        // Ghi refresh token mới trước khi dùng access token mới (rotation an toàn)
        context.secureDataStore.edit {
            it[KEY_ACCESS] = encrypt(tokens.accessToken)
            it[KEY_REFRESH] = encrypt(tokens.refreshToken)
        }
        cache = tokens
        loaded = true
    }

    override suspend fun clear() = mutex.withLock {
        context.secureDataStore.edit { it.clear() }
        cache = null
        loaded = true
    }

    private fun encrypt(value: String): String =
        Base64.encodeToString(cipher.encrypt(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

    private fun decrypt(value: String): String =
        String(cipher.decrypt(Base64.decode(value, Base64.NO_WRAP)), Charsets.UTF_8)

    private companion object {
        val KEY_ACCESS = stringPreferencesKey("access_enc")
        val KEY_REFRESH = stringPreferencesKey("refresh_enc")
    }
}
