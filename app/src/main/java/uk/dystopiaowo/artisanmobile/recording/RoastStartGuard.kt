package uk.dystopiaowo.artisanmobile.recording

import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Protects the current process-owned session and its foreground service during a new start. */
internal class RoastStartGuard(
    private val sessionStatus: () -> RoastSessionStatus,
    private val completionInProgress: () -> Boolean,
    private val completionPending: () -> Boolean,
    private val foregroundInUse: () -> Boolean,
    private val stopForeground: () -> Unit,
) {
    val returnToExistingSession: Boolean
        get() = sessionStatus() == RoastSessionStatus.RUNNING || completionInProgress() || completionPending()

    fun checkCanReplaceSession() {
        check(!returnToExistingSession) { "cannot replace an unfinished roast session" }
    }

    fun foregroundAlreadyInUse(): Boolean = foregroundInUse()

    fun stopForegroundAfterFailedStart(wasAlreadyInUse: Boolean) {
        if (!wasAlreadyInUse && !returnToExistingSession) stopForeground()
    }
}
