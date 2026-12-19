package delta2.system.delta2system

import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorStateTest {
    @Test fun noFramesStopsEvenIfCameraNeverOpens() {
        assertEquals(MonitorState.STARTING, monitorState(14001, 1000, 0, false))
        assertEquals(MonitorState.STOP, monitorState(16000, 1000, 0, true))
    }

    @Test fun onlyRecentHealthyFramesKeepMonitoringLive() {
        assertEquals(MonitorState.LIVE, monitorState(30000, 1000, 29900, false))
        assertEquals(MonitorState.STARTING, monitorState(30000, 1000, 29900, true))
        assertEquals(MonitorState.STARTING, monitorState(35000, 1000, 29900, false))
        assertEquals(MonitorState.STOP, monitorState(45000, 1000, 29900, false))
    }
}
