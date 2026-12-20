package vn.atbm.park.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.ServerConnectionRepository
import vn.atbm.park.core.data.SessionRepository
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.security.DeviceIntegrity
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    private val session: SessionRepository,
    private val serverConnection: ServerConnectionRepository,
    val client: vn.atbm.park.core.network.ParkEventClient,
    integrity: DeviceIntegrity,
) : ViewModel() {
    val sessionState: StateFlow<SessionState> = session.state
    val currentServerUrl: StateFlow<String> = serverConnection.currentUrl

    val integrityWarning: String? =
        if (integrity.looksRooted()) "Thiết bị này đã can thiệp hệ thống — hãy cẩn thận khi đăng nhập trên máy lạ." else null

    init {
        retry()
    }

    fun retry() {
        viewModelScope.launch { session.restore() }
    }

    fun signOut() {
        viewModelScope.launch { session.logout() }
    }

    fun parseConnectPreview(raw: String): Result<String> =
        serverConnection.parseDisplayUrl(raw)

    fun connectFromDeepLink(raw: String, onComplete: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val result = serverConnection.connect(raw)
            if (result.isSuccess && sessionState.value !is SessionState.SignedOut) {
                session.restore()
            }
            onComplete(result)
        }
    }
}
