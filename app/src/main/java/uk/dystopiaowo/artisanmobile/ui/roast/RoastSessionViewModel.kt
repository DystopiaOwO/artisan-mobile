package uk.dystopiaowo.artisanmobile.ui.roast

import androidx.lifecycle.ViewModel
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Session holder for the legacy monitor; active recording is owned by RoastRuntime. */
class RoastSessionViewModel : ViewModel() {
    @Volatile
    private var currentSession = RoastSession()

    val session: RoastSession get() = currentSession

    @Synchronized
    fun newSession(): RoastSession {
        check(currentSession.snapshot().status != RoastSessionStatus.RUNNING) {
            "cannot replace a RUNNING roast session"
        }
        return RoastSession().also { currentSession = it }
    }
}
