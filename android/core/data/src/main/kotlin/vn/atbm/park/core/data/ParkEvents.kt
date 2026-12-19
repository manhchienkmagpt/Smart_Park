package vn.atbm.park.core.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object ParkEvents {
    private val changes = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events = changes.asSharedFlow()

    suspend fun publish(kind: String) = changes.emit(kind)
}
