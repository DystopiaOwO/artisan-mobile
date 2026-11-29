package uk.dystopiaowo.artisanmobile.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.transport.SppConnectionState

/** Synthetic lifecycle and transport states; no Android service or Bluetooth device is started. */
class ForegroundRecordingLifecycleTest {
    @Test
    fun restartingDisconnectedServiceSchedulesReconnectOnceAndRetainsRecording() {
        val fixture = Fixture(SppConnectionState.DISCONNECTED)
        fixture.lifecycle.foregroundStarted()
        fixture.lifecycle.recordingStarted()
        assertEquals(1, fixture.reconnects)
        fixture.lifecycle.foregroundStopped()
        assertFalse(fixture.lifecycle.foregroundActive)
        assertTrue(fixture.lifecycle.recordingConfigured)
        assertEquals(1, fixture.stops)
        assertEquals(1, fixture.cancels)

        fixture.lifecycle.foregroundStarted()
        fixture.lifecycle.foregroundStarted()
        assertTrue(fixture.lifecycle.foregroundActive)
        assertTrue(fixture.lifecycle.recordingConfigured)
        assertEquals(2, fixture.reconnects)
        assertEquals(0, fixture.starts)
    }

    @Test
    fun restartingConnectedServiceResumesPollingAndFinishPreventsRestart() {
        val fixture = Fixture(SppConnectionState.CONNECTED)
        fixture.lifecycle.foregroundStarted()
        fixture.lifecycle.recordingStarted()
        assertEquals(1, fixture.starts)
        fixture.lifecycle.foregroundStopped()
        fixture.lifecycle.foregroundStarted()
        assertEquals(2, fixture.starts)
        assertEquals(0, fixture.reconnects)
        fixture.lifecycle.recordingFinished()
        fixture.lifecycle.foregroundStopped()
        fixture.lifecycle.foregroundStarted()
        assertFalse(fixture.lifecycle.recordingConfigured)
        assertEquals(2, fixture.starts)
    }

    @Test
    fun manualDisconnectAndConnectingStateDoNotScheduleAutomaticReconnect() {
        val fixture = Fixture(SppConnectionState.ERROR)
        fixture.reconnectEnabled = false
        fixture.lifecycle.foregroundStarted()
        fixture.lifecycle.recordingStarted()
        fixture.lifecycle.foregroundStopped()
        fixture.lifecycle.foregroundStarted()
        assertEquals(0, fixture.reconnects)
        fixture.lifecycle.foregroundStopped()
        fixture.connection = SppConnectionState.CONNECTING
        fixture.reconnectEnabled = true
        fixture.lifecycle.foregroundStarted()
        assertEquals(0, fixture.reconnects)
        assertEquals(0, fixture.starts)
    }

    @Test
    fun serviceInterruptionAndResumeKeepOneGapMarkerAndRecordNewSample() {
        val fixture = Fixture(SppConnectionState.DISCONNECTED)
        val session = RoastSession().apply { start(RoastProfileMetadata("synthetic", "1"), 0, "synthetic", "測試") }
        val logs = mutableListOf<String>()
        val samples = mutableListOf<uk.dystopiaowo.artisanmobile.roast.RoastSessionSample>()
        val recorder = RecordingContinuity(
            session, listOf(RoastSessionChannelSnapshot("bt", "°C")), 3_000,
            { sample, _ -> samples += sample }, logs::add,
        )
        fixture.lifecycle.foregroundStarted()
        fixture.lifecycle.recordingStarted()
        recorder.record(RoastSample(1_000, listOf(RoastChannelReading("bt", 150.0, "°C"))), RoastSampleDebugSnapshot())
        recorder.interrupt(4_000, "烘焙前景服務已停止")
        fixture.lifecycle.foregroundStopped()
        fixture.lifecycle.foregroundStarted()
        recorder.record(RoastSample(13_000, listOf(RoastChannelReading("bt", 152.0, "°C"))), RoastSampleDebugSnapshot())

        assertEquals(2, fixture.reconnects)
        assertEquals(3, samples.size)
        assertEquals(1, samples.count { it.readings.all { reading -> reading.value == null } })
        assertEquals(152.0, samples.last().readings.single().value!!, 0.0)
        assertTrue(logs.any { it.contains("取樣恢復") && it.contains("烘焙前景服務已停止") })
    }

    private class Fixture(var connection: SppConnectionState) {
        var reconnectEnabled = true
        var starts = 0
        var stops = 0
        var reconnects = 0
        var cancels = 0
        val lifecycle = ForegroundRecordingLifecycle(
            connection = { connection },
            reconnectEnabled = { reconnectEnabled },
            startPolling = { starts++ },
            stopPolling = { stops++ },
            scheduleReconnect = { reconnects++ },
            cancelReconnect = { cancels++ },
        )
    }
}
