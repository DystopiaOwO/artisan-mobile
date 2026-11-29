package uk.dystopiaowo.artisanmobile.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

/** Synthetic navigation and service ownership states; no Android service is started. */
class RoastStartGuardTest {
    @Test
    fun runningSavingAndPendingEachReturnToExistingSession() {
        val fixture = Fixture()
        assertFalse(fixture.guard.returnToExistingSession)
        fixture.guard.checkCanReplaceSession()

        fixture.status = RoastSessionStatus.RUNNING
        assertTrue(fixture.guard.returnToExistingSession)
        assertThrows(IllegalStateException::class.java) { fixture.guard.checkCanReplaceSession() }
        fixture.status = RoastSessionStatus.STOPPED
        fixture.saving = true
        assertTrue(fixture.guard.returnToExistingSession)
        assertThrows(IllegalStateException::class.java) { fixture.guard.checkCanReplaceSession() }
        fixture.saving = false
        fixture.pending = true
        assertTrue(fixture.guard.returnToExistingSession)
        assertThrows(IllegalStateException::class.java) { fixture.guard.checkCanReplaceSession() }
        fixture.pending = false
        assertFalse(fixture.guard.returnToExistingSession)
        fixture.guard.checkCanReplaceSession()
    }

    @Test
    fun failedNewStartDoesNotStopAServiceAlreadyActiveOrStarting() {
        val fixture = Fixture()
        fixture.serviceInUse = true
        val wasAlreadyInUse = fixture.guard.foregroundAlreadyInUse()
        fixture.guard.stopForegroundAfterFailedStart(wasAlreadyInUse)
        assertTrue(fixture.serviceInUse)
        assertEquals(0, fixture.stops)
    }

    @Test
    fun failedNewStartKeepsNewServiceIfPreviousSessionAppearsDuringAttempt() {
        val fixture = Fixture()
        val wasAlreadyInUse = fixture.guard.foregroundAlreadyInUse()
        fixture.serviceInUse = true
        fixture.status = RoastSessionStatus.STOPPED
        fixture.pending = true
        fixture.guard.stopForegroundAfterFailedStart(wasAlreadyInUse)
        assertTrue(fixture.serviceInUse)
        assertEquals(0, fixture.stops)
    }

    @Test
    fun failedNewStartStopsItsOwnServiceWhenNoSessionNeedsIt() {
        val fixture = Fixture()
        val wasAlreadyInUse = fixture.guard.foregroundAlreadyInUse()
        fixture.serviceInUse = true
        fixture.guard.stopForegroundAfterFailedStart(wasAlreadyInUse)
        assertFalse(fixture.serviceInUse)
        assertEquals(1, fixture.stops)
    }

    private class Fixture {
        var status = RoastSessionStatus.IDLE
        var saving = false
        var pending = false
        var serviceInUse = false
        var stops = 0
        val guard = RoastStartGuard(
            sessionStatus = { status },
            completionInProgress = { saving },
            completionPending = { pending },
            foregroundInUse = { serviceInUse },
            stopForeground = { serviceInUse = false; stops++ },
        )
    }
}
