package vn.atbm.park.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.SessionRepository
import vn.atbm.park.core.data.SessionState
import vn.atbm.park.core.security.DeviceIntegrity
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    private val session: SessionRepository,
    integrity: DeviceIntegrity,
) : ViewModel() {
    val sessionState: StateFlow<SessionState> = session.state

    val integrityWarning: String? =
        if (integrity.looksRooted()) "Thiết bị có dấu hiệu đã root — dữ liệu trên máy có thể không an toàn." else null

    init {
        retry()
    }

    fun retry() {
        viewModelScope.launch { session.restore() }
    }

    fun signOut() {
        viewModelScope.launch { session.logout() }
    }
}
