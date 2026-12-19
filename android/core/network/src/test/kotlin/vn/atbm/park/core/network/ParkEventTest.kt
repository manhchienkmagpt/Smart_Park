package vn.atbm.park.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParkEventTest {
    @Test
    fun decodesOnlyEventData() {
        assertNull(parseEvent(": heartbeat"))
        assertNull(parseEvent("data: broken"))
        assertEquals("QUEUE_CALLED", parseEvent("""data: {"type":"QUEUE_CALLED","ride_id":2}"""))
    }
}
