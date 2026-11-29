package uk.dystopiaowo.artisanmobile.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.roast.*

/** Synthetic failure injection against the production writer and continuity recorder. */
class PendingJournalWritesTest {
    private val channels = listOf(RoastSessionChannelSnapshot("bt", "°C"))
    private val debug = RoastSampleDebugSnapshot(txHex = "01", rxHex = "02")

    @Test
    fun syntheticCompletionFailureCanReturnFromHomeAndRetryAfterWritesRecover() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        val completion = RoastCompletionRetryState()
        var saving = false
        var foregroundActive = true
        var serviceStops = 0
        val guard = RoastStartGuard(
            sessionStatus = { session.snapshot().status },
            completionInProgress = { saving },
            completionPending = { completion.isPending },
            foregroundInUse = { foregroundActive },
            stopForeground = { foregroundActive = false; serviceStops++ },
        )
        val sample = session.accept(input(1_000, 150.0)).latestSample!!
        val event = RoastEventStore().addEvent(session.snapshot(), RoastEventTypes.CHARGE, 1_000)
        repo.failSamples = true
        assertFalse(writes.append(sample, debug).saved)
        assertFalse(writes.upsert(event).saved)
        saving = true
        val stopped = session.stop(2_000)
        assertTrue(guard.returnToExistingSession)
        assertFalse(writes.finish(stopped, listOf(event)).saved)
        completion.markFailed(stopped)
        saving = false

        // Synthetic navigation: leave the workspace, then use its home entry again.
        var screen = "HOME"
        assertEquals("HOME", screen)
        screen = if (guard.returnToExistingSession) "ROAST_WORKSPACE" else "ROAST_PREP"
        assertEquals("ROAST_WORKSPACE", screen)
        assertThrows(IllegalStateException::class.java) { guard.checkCanReplaceSession() }
        assertTrue(foregroundActive)
        assertEquals(0, serviceStops)
        assertEquals("synthetic", completion.snapshotForAttempt(session.snapshot())!!.sessionId)

        repo.failSamples = false
        assertTrue(writes.flush().saved)
        assertTrue(guard.returnToExistingSession) // A drained queue is not a completed transaction.
        val retry = requireNotNull(completion.snapshotForAttempt(session.snapshot()))
        assertTrue(writes.finish(retry, listOf(event)).saved)
        completion.markCompleted()
        assertFalse(guard.returnToExistingSession)
        guard.checkCanReplaceSession()
        assertEquals(listOf(sample), repo.current.snapshot.samples)
        assertEquals(listOf(event), repo.current.events)
        assertEquals(1, repo.finishCalls)
        assertEquals(0, serviceStops)
    }

    @Test
    fun syntheticRejectedNewJournalPreservesExistingForegroundAndPendingSession() {
        val original = newSession()
        val repo = MemoryJournal(persisted(original))
        var observedStatus = RoastSessionStatus.IDLE // A restore is still in flight.
        val completion = RoastCompletionRetryState()
        var foregroundActive = true
        var serviceStops = 0
        val guard = RoastStartGuard(
            sessionStatus = { observedStatus },
            completionInProgress = { false },
            completionPending = { completion.isPending },
            foregroundInUse = { foregroundActive },
            stopForeground = { foregroundActive = false; serviceStops++ },
        )
        assertFalse(guard.returnToExistingSession)
        val foregroundWasAlreadyInUse = guard.foregroundAlreadyInUse()
        val candidate = RoastSession().start(RoastProfileMetadata("synthetic", "1"), 10, "new", "新烘焙")
        val newJournal = persisted(original).copy(sessionId = "new", beanName = "新烘焙", snapshot = candidate)
        assertFalse(repo.begin(newJournal).saved) // The original journal is still RUNNING.
        val originalStopped = original.stop(2_000)
        observedStatus = RoastSessionStatus.STOPPED
        completion.markFailed(originalStopped)

        guard.stopForegroundAfterFailedStart(foregroundWasAlreadyInUse)
        assertTrue(foregroundActive)
        assertEquals(0, serviceStops)
        assertTrue(guard.returnToExistingSession)
        assertThrows(IllegalStateException::class.java) { guard.checkCanReplaceSession() }
        assertEquals("synthetic", completion.snapshotForAttempt(originalStopped)!!.sessionId)
        assertEquals("synthetic", repo.current.sessionId)
        assertEquals(RoastSessionStatus.RUNNING, repo.current.snapshot.status)
    }

    @Test
    fun failedBackgroundWritesSurviveObserverReplacementAndFinishRetryInOrder() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        val errors = mutableListOf<String>()
        val recorder = RecordingContinuity(session, channels, 3_000, { sample, metadata ->
            val result = writes.append(sample, metadata)
            if (!result.saved) errors += requireNotNull(result.errorMessage)
        }, {})
        val originalObserver = session.observe(RoastSessionObserver {})
        originalObserver.close() // Activity detached while recording continues.
        repo.failSamples = true
        recorder.record(input(1_000, 150.0), debug)
        recorder.record(input(4_000, 151.0), debug)
        val event = RoastEventStore().addEvent(session.snapshot(), RoastEventTypes.CHARGE, 4_000)
        assertFalse(writes.upsert(event).saved)
        assertTrue(writes.hasPending)
        assertTrue(errors.isNotEmpty())
        assertTrue(repo.current.snapshot.samples.isEmpty())
        assertTrue(repo.current.events.isEmpty())

        val replacementObserver = session.observe(RoastSessionObserver {})
        val stopped = session.stop(5_000)
        val completion = RoastCompletionRetryState()
        assertFalse(writes.finish(stopped, listOf(event)).saved)
        completion.markFailed(stopped)
        assertEquals(0, repo.finishCalls)
        replacementObserver.close()

        repo.failSamples = false
        val retrySnapshot = requireNotNull(completion.snapshotForAttempt(session.snapshot()))
        assertTrue(writes.finish(retrySnapshot, listOf(event)).saved)
        completion.markCompleted()
        assertFalse(completion.isPending)
        assertFalse(writes.hasPending)
        assertEquals(stopped.samples, repo.current.snapshot.samples)
        assertEquals(listOf(event), repo.current.events)
        assertEquals(1, repo.finishCalls)
        assertTrue(writes.flush().saved)
        assertEquals(2, repo.current.snapshot.samples.size)
        assertEquals(1, repo.current.events.size)
    }

    @Test
    fun ambiguousCommittedSampleAndEventAreNotDuplicatedOnRetry() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        val first = session.accept(input(1_000, 150.0)).latestSample!!
        repo.failSampleAfterCommit = true
        assertFalse(writes.append(first, debug).saved)
        assertEquals(listOf(first), repo.current.snapshot.samples)
        repo.failNextLoad = true
        assertFalse(writes.flush().saved)
        assertTrue(writes.hasPending)
        assertTrue(writes.flush().saved)
        assertEquals(1, repo.appendCalls)
        assertEquals(listOf(first), repo.current.snapshot.samples)

        val event = RoastEventStore().addEvent(session.snapshot(), RoastEventTypes.CHARGE, 1_000)
        repo.failEventAfterCommit = true
        assertFalse(writes.upsert(event).saved)
        assertTrue(writes.flush().saved)
        assertEquals(listOf(event), repo.current.events)

        val second = session.accept(input(4_000, 151.0)).latestSample!!
        assertTrue(writes.append(second, debug).saved)
        assertEquals(listOf(first, second), repo.current.snapshot.samples)
        assertEquals(listOf(debug, debug), repo.current.sampleDebug.toSortedMap().values.toList())
    }

    @Test
    fun uncertainOrdinalMismatchStaysPendingInsteadOfDuplicatingOrOverwriting() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        repo.failSamples = true
        assertFalse(writes.append(session.accept(input(1_000, 150.0)).latestSample!!, debug).saved)
        repo.failSamples = false
        val other = RoastSessionSample(2_000, 2_000, listOf(RoastChannelReading("bt", 999.0, "°C")))
        repo.appendSample("synthetic", other, debug)
        val result = writes.flush()
        assertFalse(result.saved)
        assertTrue(result.errorMessage!!.contains("不一致"))
        assertTrue(writes.hasPending)
        assertEquals(listOf(other), repo.current.snapshot.samples)
    }

    @Test
    fun restoredSessionUsesExistingSampleCountForRetryOrdinal() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val first = session.accept(input(1_000, 150.0)).latestSample!!
        repo.appendSample("synthetic", first, debug)
        val writes = PendingJournalWrites(repo, "synthetic", repo.current.snapshot.samples.size)
        val second = session.accept(input(4_000, 151.0)).latestSample!!
        repo.failSampleAfterCommit = true
        assertFalse(writes.append(second, debug).saved)
        assertTrue(writes.flush().saved)
        assertEquals(listOf(first, second), repo.current.snapshot.samples)
    }

    @Test
    fun ambiguousFinishCommitIsRecognizedAfterReadRetry() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        val sample = session.accept(input(1_000, 150.0)).latestSample!!
        assertTrue(writes.append(sample, debug).saved)
        val event = RoastEventStore().addEvent(session.snapshot(), RoastEventTypes.CHARGE, 1_000)
        assertTrue(writes.upsert(event).saved)
        val stopped = session.stop(2_000)
        repo.failFinishAfterCommit = true
        assertFalse(writes.finish(stopped, listOf(event)).saved)
        assertEquals(RoastSessionStatus.STOPPED, repo.current.snapshot.status)
        repo.failNextLoad = true
        assertFalse(writes.finish(stopped, listOf(event)).saved)
        assertTrue(writes.finish(stopped, listOf(event)).saved)
        assertTrue(writes.finish(stopped, listOf(event)).saved)
        assertEquals(1, repo.finishCalls)
        assertEquals(listOf(sample), repo.current.snapshot.samples)
        assertEquals(listOf(event), repo.current.events)
    }

    @Test
    fun successfulFinishCanBeReadAgainWithoutSecondCommitAndRejectsChangedData() {
        val session = newSession()
        val repo = MemoryJournal(persisted(session))
        val writes = PendingJournalWrites(repo, "synthetic", 0)
        val event = RoastEventStore().addEvent(session.snapshot(), RoastEventTypes.CHARGE, 1_000)
        assertTrue(writes.upsert(event).saved)
        val stopped = session.stop(2_000)
        assertTrue(writes.finish(stopped, listOf(event)).saved)
        repo.failNextLoad = true
        // Simulate a transient read failure after the finish transaction committed.
        assertThrows(IllegalStateException::class.java) { repo.load("synthetic") }
        assertTrue(writes.finish(stopped, listOf(event)).saved)
        assertEquals(stopped, repo.load("synthetic")!!.snapshot)
        assertFalse(writes.finish(stopped, emptyList()).saved)
        assertEquals(1, repo.finishCalls)
        assertEquals(listOf(event), repo.current.events)
    }

    private fun newSession() = RoastSession().apply {
        start(RoastProfileMetadata("synthetic", "1"), 0, "synthetic", "測試")
    }

    private fun persisted(session: RoastSession) = RoastPersistedSession(
        sessionId = "synthetic", beanName = "測試", snapshot = session.snapshot(),
        device = RoastDeviceSnapshot(null, null), profileSnapshotJson = "{}", channels = channels,
    )

    private fun input(time: Long, value: Double) = RoastSample(time, listOf(RoastChannelReading("bt", value, "°C")))

    private class MemoryJournal(var current: RoastPersistedSession) : RoastJournalRepository {
        var failSamples = false
        var failSampleAfterCommit = false
        var failEventAfterCommit = false
        var failFinishAfterCommit = false
        var failNextLoad = false
        var appendCalls = 0
        var finishCalls = 0

        override fun begin(session: RoastPersistedSession): RoastSessionSaveResult {
            if (current.snapshot.status == RoastSessionStatus.RUNNING) return failure(session.sessionId)
            current = session
            return success(session.sessionId)
        }
        override fun appendSample(sessionId: String, sample: RoastSessionSample, debug: RoastSampleDebugSnapshot?): RoastSessionSaveResult {
            appendCalls++
            if (failSamples) return failure(sessionId)
            val index = current.snapshot.samples.size
            current = current.copy(
                snapshot = current.snapshot.copy(samples = current.snapshot.samples + sample, elapsedMillis = sample.elapsedMillis),
                sampleDebug = current.sampleDebug + (index to requireNotNull(debug)),
            )
            if (failSampleAfterCommit) {
                failSampleAfterCommit = false
                return failure(sessionId)
            }
            return success(sessionId)
        }

        override fun upsertEvent(sessionId: String, event: RoastEvent): RoastSessionSaveResult {
            current = current.copy(events = current.events.filterNot { it.id == event.id } + event)
            if (failEventAfterCommit) {
                failEventAfterCommit = false
                return failure(sessionId)
            }
            return success(sessionId)
        }

        override fun finish(sessionId: String, stoppedSnapshot: RoastSessionSnapshot, expectedEvents: List<RoastEvent>): RoastSessionSaveResult {
            finishCalls++
            if (current.snapshot.samples.size != stoppedSnapshot.samples.size) return failure(sessionId)
            current = current.copy(snapshot = stoppedSnapshot, events = expectedEvents)
            if (failFinishAfterCommit) {
                failFinishAfterCommit = false
                return failure(sessionId)
            }
            return success(sessionId)
        }

        override fun load(sessionId: String): RoastPersistedSession? {
            if (failNextLoad) {
                failNextLoad = false
                error("synthetic load failure")
            }
            return current
        }

        override fun loadRunning() = current.takeIf { it.snapshot.status == RoastSessionStatus.RUNNING }
        override fun listCompleted() = listOf(current).filter { it.snapshot.status == RoastSessionStatus.STOPPED }
        private fun success(id: String) = RoastSessionSaveResult(id, true)
        private fun failure(id: String) = RoastSessionSaveResult(id, false, "synthetic storage failure")
    }
}
