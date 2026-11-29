package uk.dystopiaowo.artisanmobile.recording

import uk.dystopiaowo.artisanmobile.transport.SppConnectionState

/** Keeps service lifetime separate from the configured recording. */
internal class ForegroundRecordingLifecycle(
    private val connection: () -> SppConnectionState?,
    private val reconnectEnabled: () -> Boolean,
    private val startPolling: () -> Unit,
    private val stopPolling: () -> Unit,
    private val scheduleReconnect: () -> Unit,
    private val cancelReconnect: () -> Unit,
) {
    var foregroundActive = false
        private set
    var recordingConfigured = false
        private set

    fun foregroundStarted() {
        if (foregroundActive) return
        foregroundActive = true
        resumeTransport()
    }

    fun foregroundStopped() {
        if (!foregroundActive) return
        foregroundActive = false
        if (recordingConfigured) {
            stopPolling()
            cancelReconnect()
        }
    }

    fun recordingStarted() {
        if (recordingConfigured) return
        recordingConfigured = true
        resumeTransport()
    }

    fun recordingFinished() {
        recordingConfigured = false
        cancelReconnect()
    }

    private fun resumeTransport() {
        if (!foregroundActive || !recordingConfigured) return
        when (connection()) {
            SppConnectionState.CONNECTED -> startPolling()
            SppConnectionState.DISCONNECTED, SppConnectionState.ERROR -> {
                if (reconnectEnabled()) scheduleReconnect()
            }
            SppConnectionState.CONNECTING, null -> Unit
        }
    }
}
