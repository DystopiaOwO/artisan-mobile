package uk.dystopiaowo.artisanmobile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import java.util.ArrayDeque
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.recording.AutomaticRoastEvents
import uk.dystopiaowo.artisanmobile.recording.PendingJournalWrites
import uk.dystopiaowo.artisanmobile.recording.RecordingContinuity
import uk.dystopiaowo.artisanmobile.recording.RoastStartGuard
import uk.dystopiaowo.artisanmobile.roast.ChargeTemperatureDropDetector
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastCompletionRetryState
import uk.dystopiaowo.artisanmobile.roast.RoastDeviceSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventStore
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventType
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastJournalRepository
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSaveResult
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.roast.RoastTimeSource

class RoastFinishReplayTest {
    @Test
    fun syntheticAutomaticEventsUseAcceptedSamplesAndPreserveNormalDetection() {
        val replay = SyntheticAutomaticReplay()
        replay.threshold = 210.0
        replay.record(2_000L, 200.0)
        replay.record(5_000L, 195.0)
        replay.replaceRecorder() // Replays the accepted samples without a screen owner.
        replay.record(8_000L, 194.0)
        val charge = replay.events.snapshot().single()
        assertEquals(RoastEventTypes.CHARGE, charge.type)
        assertEquals(5_000L, charge.timestampMillis)
        assertEquals(195.0, charge.temperatureSnapshot!!.values.getValue("bt"), 0.0)

        replay.threshold = 196.0
        replay.record(11_000L, 197.0)
        val dry = replay.events.snapshot().single { it.type == RoastEventTypes.DRY_END }
        assertEquals(11_000L, dry.timestampMillis)
        assertEquals(197.0, dry.temperatureSnapshot!!.values.getValue("bt"), 0.0)
        replay.record(14_000L, 198.0)
        replay.automatic.chargeDetected(replay.session.snapshot().latestSample!!)
        replay.automatic.sampleAccepted(replay.session.snapshot().latestSample!!)
        assertEquals(listOf(charge, dry), replay.events.snapshot())
        replay.io.runAll()
        assertEquals(listOf(charge, dry), replay.journal.record!!.events)
    }

    @Test
    fun syntheticRejectedSamplesCannotCreateDryUsingAnOlderAcceptedTemperature() {
        val replay = SyntheticAutomaticReplay()
        replay.threshold = null
        replay.addManual(RoastEventTypes.CHARGE, 1_500L)
        replay.record(4_000L, 151.0)
        replay.threshold = 150.0

        // Both inputs are rejected by the production recorder; the old latest BT must not be reused.
        replay.record(4_000L, 90.0)
        replay.record(3_000L, 90.0)
        assertEquals(listOf(RoastEventTypes.CHARGE), replay.events.snapshot().map { it.type })
        assertEquals(listOf(4_000L), replay.session.snapshot().samples.map { it.timestampMillis })

        replay.record(5_000L, 150.0)
        val dry = replay.events.snapshot().single { it.type == RoastEventTypes.DRY_END }
        assertEquals(5_000L, dry.timestampMillis)
        assertEquals(150.0, dry.temperatureSnapshot!!.values.getValue("bt"), 0.0)
        replay.io.runAll()
        assertEquals(2, replay.journal.record!!.snapshot.samples.size)
    }

    @Test
    fun syntheticDryRequiresChargeAndStopsAfterFirstCrack() {
        val replay = SyntheticAutomaticReplay()
        replay.record(2_000L, 151.0)
        assertTrue(replay.events.snapshot().isEmpty())
        replay.addManual(RoastEventTypes.CHARGE, 2_500L)
        replay.addManual(RoastEventTypes.FIRST_CRACK_START, 3_000L)
        replay.record(4_000L, 152.0)
        assertEquals(
            listOf(RoastEventTypes.CHARGE, RoastEventTypes.FIRST_CRACK_START),
            replay.events.snapshot().map { it.type },
        )
    }

    @Test
    fun syntheticDryRequiresAValidBtReadingAndPositiveThreshold() {
        val replay = SyntheticAutomaticReplay()
        replay.addManual(RoastEventTypes.CHARGE, 1_500L)
        replay.recordReadings(2_000L, listOf(RoastChannelReading("bt", 180.0, "°C", error = "模擬錯誤")))
        replay.recordReadings(3_000L, listOf(RoastChannelReading("et", 190.0, "°C")))
        replay.recordReadings(4_000L, listOf(RoastChannelReading("bt", null, "°C")))
        replay.threshold = 0.0
        replay.record(5_000L, 180.0)
        assertEquals(listOf(RoastEventTypes.CHARGE), replay.events.snapshot().map { it.type })
        replay.threshold = 150.0
        replay.record(6_000L, 150.0)
        assertEquals(listOf(RoastEventTypes.CHARGE, RoastEventTypes.DRY_END), replay.events.snapshot().map { it.type })
    }

    @Test
    fun syntheticChargeAndDryCanFollowTheSameAcceptedSample() {
        val replay = SyntheticAutomaticReplay()
        replay.record(2_000L, 200.0)
        replay.record(5_000L, 195.0)
        replay.record(8_000L, 194.0)
        val (charge, dry) = replay.events.snapshot()
        assertEquals(RoastEventTypes.CHARGE, charge.type)
        assertEquals(5_000L, charge.timestampMillis)
        assertEquals(RoastEventTypes.DRY_END, dry.type)
        assertEquals(8_000L, dry.timestampMillis)
    }

    @Test
    fun syntheticDropLifecycleBlocksAutomaticDryAcrossFailuresNavigationAndRetry() {
        listOf("drop-in-flight", "drop-persisted", "drop-write-failure", "queue-flush-failure", "finish-failure", "readback-failure")
            .forEach { mode ->
                val replay = SyntheticAutomaticReplay()
                val charge = replay.addManual(RoastEventTypes.CHARGE, 1_500L)
                replay.record(2_000L, 149.0)
                replay.io.runAll()
                if (mode == "queue-flush-failure") {
                    replay.journal.failSamples = true
                    replay.record(2_500L, 149.0)
                    replay.io.runAll()
                    assertTrue(replay.writes.hasPending)
                }
                if (mode == "drop-write-failure") replay.journal.failNextDropWrites = 1
                if (mode == "finish-failure") replay.journal.failNextFinish = true
                if (mode == "readback-failure") replay.journal.failNextLoadWithNull = true

                val oldStore = ViewModelStore()
                val oldScreen = replay.attach(oldStore)
                oldScreen.finish(3_000L, 149.0)
                oldScreen.finish(9_000L, 99.0) // Repeated taps while saving must not start another attempt.
                val drop = replay.events.snapshot().single { it.type == RoastEventTypes.DROP }
                assertEquals("event-2", drop.id)
                assertEquals(3_000L, drop.timestampMillis)
                assertEquals(149.0, drop.temperatureSnapshot!!.values.getValue("bt"), 0.0)
                oldStore.clear() // Host stand-in for a closed screen, not an Android Activity test.
                val newStore = ViewModelStore()
                val newScreen = replay.attach(newStore)
                assertTrue(oldScreen.cleared)
                assertEquals(drop, newScreen.events.single { it.type == RoastEventTypes.DROP })
                assertTrue(replay.guard.returnToExistingSession)
                assertThrows(IllegalStateException::class.java) { replay.guard.checkCanReplaceSession() }

                if (mode == "drop-in-flight") replay.record(4_000L, 151.0)
                replay.io.runNext() // Drop succeeds, or queue flush / Drop upsert fails.
                val dropFailed = mode == "drop-write-failure" || mode == "queue-flush-failure"
                if (dropFailed) {
                    replay.runMain()
                    assertTrue(newScreen.state is RoastFinishState.Failed)
                    assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
                    replay.record(4_000L, 151.0)
                } else if (mode != "drop-in-flight") {
                    assertTrue(replay.journal.record!!.events.any { it == drop })
                    replay.record(4_000L, 151.0) // Drop saved, but the main continuation has not frozen the session.
                }
                assertEquals(listOf(charge, drop), replay.events.snapshot())
                assertTrue(replay.foregroundActive)

                if (dropFailed) {
                    replay.io.runAll() // The later sample may itself remain queued.
                    if (mode == "queue-flush-failure") {
                        // Explicit manual milestones remain legal while RUNNING, even after a failed Drop.
                        replay.addManual(RoastEventTypes.FIRST_CRACK_START, 4_500L)
                        replay.addManual(RoastEventTypes.custom("synthetic-note", "模擬補記"), 4_600L)
                        replay.io.runAll()
                    }
                    replay.journal.failSamples = false
                    newScreen.finish(9_000L, 99.0)
                    newScreen.finish(10_000L, 98.0)
                    replay.io.runNext()
                }

                replay.runMain() // Drop has succeeded; freeze before finishing on the serial queue.
                assertEquals(RoastSessionStatus.STOPPED, replay.session.snapshot().status)
                val frozenSamples = replay.session.snapshot().samples
                replay.record(7_000L, 180.0) // STOPPED must not append or generate an event.
                replay.automatic.sampleAccepted(frozenSamples.last())
                replay.io.runAll()
                assertTrue(replay.foregroundActive) // Finish / readback continuation has not run yet.
                replay.runMain()

                if (mode == "finish-failure" || mode == "readback-failure") {
                    assertTrue(newScreen.state is RoastFinishState.Failed)
                    assertTrue(replay.guard.returnToExistingSession)
                    assertThrows(IllegalStateException::class.java) { replay.guard.checkCanReplaceSession() }
                    assertTrue(replay.foregroundActive)
                    newStore.clear()
                    val resumedStore = ViewModelStore()
                    val resumedScreen = replay.attach(resumedStore)
                    assertEquals(drop, resumedScreen.events.single { it.type == RoastEventTypes.DROP })
                    resumedScreen.finish(10_000L, 98.0)
                    resumedScreen.finish(11_000L, 97.0)
                    replay.io.runAll()
                    assertTrue(replay.foregroundActive)
                    replay.runMain()
                    assertTrue(resumedScreen.state is RoastFinishState.Completed)
                    resumedStore.clear()
                } else {
                    assertTrue(newScreen.state is RoastFinishState.Completed)
                    newStore.clear()
                }

                val saved = replay.journal.record!!
                assertEquals(frozenSamples, saved.snapshot.samples)
                assertEquals(frozenSamples.map { it.timestampMillis }.distinct(), saved.snapshot.samples.map { it.timestampMillis })
                assertEquals(drop, saved.events.single { it.type == RoastEventTypes.DROP })
                assertEquals(1, saved.events.count { it.type == RoastEventTypes.DROP })
                assertEquals(saved.events.size, saved.events.map { it.id }.distinct().size)
                assertEquals(saved.events.map { it.timestampMillis }.sorted(), saved.events.map { it.timestampMillis })
                assertTrue(saved.events.none { it.type == RoastEventTypes.DRY_END })
                assertEquals(if (mode == "drop-write-failure") 2 else 1, replay.journal.dropWriteCalls)
                assertEquals(if (mode == "finish-failure") 2 else 1, replay.journal.finishCalls)
                assertFalse(replay.writes.hasPending)
                assertFalse(replay.foregroundActive)
                assertFalse(replay.guard.returnToExistingSession)
                replay.guard.checkCanReplaceSession()
                assertEquals(listOf("recording-stopped", "service-stopped"), replay.lifecycle)
                assertTrue(replay.journal.operations.lastIndexOf("sample") < replay.journal.operations.indexOf("finish"))
                assertTrue(replay.journal.operations.indexOf("finish") < replay.journal.operations.lastIndexOf("load"))
                if (mode == "queue-flush-failure") {
                    assertEquals(1, saved.events.count { it.type == RoastEventTypes.FIRST_CRACK_START })
                    assertEquals(1, saved.events.count { it.type.id.startsWith("custom:") })
                }
            }
    }

    @Test
    fun syntheticManualChargeRemainsAvailableAfterFailedDropWithoutEnablingAutomaticDry() {
        val replay = SyntheticAutomaticReplay()
        replay.record(2_000L, 149.0)
        replay.io.runAll()
        replay.journal.failNextDropWrites = 1
        replay.finish(3_000L, 149.0)
        replay.io.runNext()
        replay.runMain()
        assertTrue(replay.state is RoastFinishState.Failed)
        val drop = replay.events.snapshot().single()
        // A late automatic callback still uses the same final Drop gate.
        replay.automatic.chargeDetected(replay.session.snapshot().latestSample!!)
        assertEquals(listOf(drop), replay.events.snapshot())
        val manualCharge = replay.addManual(RoastEventTypes.CHARGE, 3_500L)
        replay.record(4_000L, 151.0)
        replay.io.runAll()
        assertEquals(listOf(drop, manualCharge), replay.events.snapshot())
        replay.finish(8_000L, 151.0)
        replay.io.runNext()
        replay.runMain()
        replay.io.runAll()
        replay.runMain()
        assertEquals(listOf(drop, manualCharge), replay.journal.record!!.events)
        assertEquals(1, replay.journal.record!!.events.count { it.type == RoastEventTypes.DROP })
    }

    @Test
    fun syntheticRestoredDropBlocksBothAutomaticEventPathsAndRetriesOriginalDrop() {
        listOf(false, true).forEach { withCharge ->
            val original = SyntheticAutomaticReplay()
            original.threshold = 210.0
            if (withCharge) original.addManual(RoastEventTypes.CHARGE, 1_500L)
            original.record(2_000L, 200.0)
            original.io.runAll()
            original.finish(3_000L, 200.0)
            val drop = original.events.snapshot().single { it.type == RoastEventTypes.DROP }
            original.io.runNext() // Persist Drop without running the freeze continuation.
            val persisted = original.journal.record!!
            assertEquals(RoastSessionStatus.RUNNING, persisted.snapshot.status)

            // Synthetic restoration loads events before recreating the production recorder.
            val restored = SyntheticAutomaticReplay(persisted)
            restored.record(4_000L, 195.0)
            restored.record(7_000L, 194.0)
            restored.record(10_000L, 151.0)
            assertEquals(persisted.events, restored.events.snapshot())
            restored.io.runAll()
            restored.finish(11_000L, 151.0)
            restored.io.runNext()
            restored.runMain()
            restored.io.runAll()
            restored.runMain()
            val saved = restored.journal.record!!
            assertEquals(drop, saved.events.single { it.type == RoastEventTypes.DROP })
            assertEquals(if (withCharge) 1 else 0, saved.events.count { it.type == RoastEventTypes.CHARGE })
            assertTrue(saved.events.none { it.type == RoastEventTypes.DRY_END })
            assertEquals(listOf(2_000L, 4_000L, 7_000L, 10_000L), saved.snapshot.samples.map { it.timestampMillis })
        }
    }

    @Test
    fun syntheticCoolingAfterPendingOrPersistedDropNeverCreatesChargeAndRetryKeepsDrop() {
        listOf("drop-in-flight", "drop-write-failure", "queue-flush-failure", "drop-persisted").forEach { mode ->
            val sessionId = "synthetic-$mode"
            val session = RoastSession(RoastTimeSource { 9_000L })
            val initial = session.start(RoastProfileMetadata("synthetic", "1"), 1_000L, sessionId, "模擬烘焙")
            val channels = listOf(RoastSessionChannelSnapshot("bt", "°C", RoastChannelSemanticRole.BT))
            val journal = TestJournal()
            assertTrue(journal.begin(RoastPersistedSession(
                sessionId = sessionId, beanName = "模擬烘焙", snapshot = initial,
                device = RoastDeviceSnapshot(null, null), profileSnapshotJson = "{}", channels = channels,
            )).saved)
            val events = RoastEventStore()
            val writes = PendingJournalWrites(journal, sessionId, 0)
            val io = ControlledExecutor()
            val main = ArrayDeque<() -> Unit>()
            var state: RoastFinishState? = null
            val recorder = RecordingContinuity(
                session, channels, 3_000L,
                append = { sample, debug -> io.execute { writes.append(sample, debug) } },
                log = {},
                hasCharge = { events.snapshot().any { it.type == RoastEventTypes.CHARGE } },
                hasDrop = { events.snapshot().any { it.type == RoastEventTypes.DROP } },
                onCharge = { crossing ->
                    val event = events.addEvent(session.snapshot(), RoastEventTypes.CHARGE, crossing.timestampMillis)
                    io.execute { writes.upsert(event) }
                },
            )
            fun record(timestamp: Long, temperature: Double) {
                recorder.record(
                    RoastSample(timestamp, listOf(RoastChannelReading("bt", temperature, "°C"))),
                    RoastSampleDebugSnapshot(),
                )
            }
            val coordinator = RoastFinishCoordinator(
                session, events, journal, RoastCompletionRetryState(),
                executeInBackground = { io.execute(it) },
                executeOnMain = { main.addLast(it) },
                writeDrop = { _, event -> writes.writeDrop(event) },
                finishJournal = { _, snapshot, expected -> writes.finish(snapshot, expected) },
            )
            fun finish(timestamp: Long, temperature: Double) = coordinator.finish(
                timestamp, RoastEventTemperatureSnapshot(mapOf("bt" to temperature)), {}, { state = it },
            )

            record(2_000L, 200.0)
            if (mode == "queue-flush-failure") journal.failSamples = true
            io.runNext() // The sample is persisted or retained in the pending queue.
            if (mode == "drop-write-failure") journal.failNextDropWrites = 1
            finish(3_000L, 200.0)
            val originalDrop = events.snapshot().single { it.type == RoastEventTypes.DROP }
            assertEquals("event-1", originalDrop.id)
            assertEquals(3_000L, originalDrop.timestampMillis)
            assertEquals(200.0, originalDrop.temperatureSnapshot!!.values.getValue("bt"), 0.0)
            if (mode == "drop-in-flight") {
                record(4_000L, 195.0)
                record(7_000L, 194.0)
                assertEquals(listOf(originalDrop), events.snapshot())
            }
            io.runNext()
            if (mode == "drop-persisted" || mode == "drop-in-flight") {
                assertEquals(listOf(originalDrop), journal.record!!.events)
                assertTrue(state is RoastFinishState.Saving)
            } else {
                main.removeFirst().invoke()
                assertTrue(state is RoastFinishState.Failed)
                assertTrue(journal.record!!.events.isEmpty())
            }
            assertEquals(RoastSessionStatus.RUNNING, session.snapshot().status)

            // Synthetic cooling arrives while the original Drop is pending or already committed.
            if (mode != "drop-in-flight") {
                record(4_000L, 195.0)
                record(7_000L, 194.0)
            }
            assertEquals(listOf(originalDrop), events.snapshot())
            io.runNext()
            io.runNext()
            if (mode != "drop-persisted" && mode != "drop-in-flight") {
                journal.failSamples = false
                finish(8_000L, 194.0) // Retrying must ignore this newer time and temperature.
                io.runNext()
            }
            assertEquals(RoastSessionStatus.RUNNING, session.snapshot().status)
            main.removeFirst().invoke()
            io.runNext()
            main.removeFirst().invoke()

            val saved = (state as RoastFinishState.Completed).session
            assertEquals(listOf(originalDrop), saved.events)
            assertEquals(listOf(200.0, 195.0, 194.0), saved.snapshot.samples.map { it.readings.single().value })
            assertEquals(1, saved.events.count { it.type == RoastEventTypes.DROP })
            assertEquals(1, journal.finishCalls)
            assertFalse(writes.hasPending)
        }
    }

    @Test
    fun realAlogReplayFeedsChargeDetectorAndPreservesRecordedCharge() {
        val replay = Replay()
        val detectedCharges = replay.playSamples()
        val fixture = replay.fixture

        assertEquals("00000000-0000-4000-8000-000000000001", fixture.sessionId)
        assertEquals("OLOMO-TEST-DEVICE", fixture.deviceName)
        assertEquals(86, fixture.samples.size)
        assertEquals(4, fixture.events.size)
        assertTrue(detectedCharges.isEmpty())

        // The real BT trace rises through its recorded Charge time and has only one low sample at roast end.
        // It cannot confirm the detector's two-sample 5 C drop rule, so replay must preserve the recorded event.
        val charge = fixture.events.single { it.type == RoastEventTypes.CHARGE }
        assertEquals(43_697L, charge.elapsedMillis)
        assertEquals(147.2, charge.temperatureSnapshot!!.values.getValue("channel-1"), 0.001)
        assertEquals(listOf("charge", "dry_end", "first_crack_start", "drop"), fixture.events.map { it.type.id })
        replay.restoreRecordedEvents()
        assertEquals(charge, replay.events.snapshot().single { it.type == RoastEventTypes.CHARGE })

        val beforeGap = fixture.samples.single { it.elapsedMillis == 182_674L }
        val afterGap = fixture.samples.single { it.elapsedMillis == 310_789L }
        assertEquals(128_115L, afterGap.elapsedMillis - beforeGap.elapsedMillis)
        assertTrue(fixture.samples.none { it.elapsedMillis > beforeGap.elapsedMillis && it.elapsedMillis < afterGap.elapsedMillis })

        val drop = fixture.events.single { it.type == RoastEventTypes.DROP }
        val lastSample = fixture.samples.last()
        assertEquals(535_750L, drop.elapsedMillis)
        assertEquals(534_065L, lastSample.elapsedMillis)
        assertEquals(162.2, lastSample.readings.single { it.channelId == "channel-1" }.value!!, 0.001)
        assertTrue(
            lastSample.readings.single { it.channelId == "channel-1" }.value!! <
                fixture.samples[fixture.samples.lastIndex - 1].readings.single { it.channelId == "channel-1" }.value!! - 20.0,
        )
    }

    @Test
    fun failedDropWriteKeepsSessionRunningAndRetrySavesOriginal536SecondDrop() {
        val replay = Replay()
        val fixture = replay.fixture
        replay.playSamples()
        replay.restoreRecordedEvents(includeDrop = false)
        val drop = fixture.events.single { it.type == RoastEventTypes.DROP }
        replay.journal.failNextDropWrites = 1

        replay.finish(drop)
        replay.runBackground()
        replay.runMain()

        assertTrue((replay.state as RoastFinishState.Failed).message.contains("出豆事件保存失敗"))
        assertTrue((replay.state as RoastFinishState.Failed).message.contains("模擬寫入失敗"))
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        assertEquals(0, replay.journal.finishCalls)
        assertTrue(replay.journal.record!!.events.none { it.type == RoastEventTypes.DROP })
        assertEquals(drop, replay.visibleEvents.single { it.type == RoastEventTypes.DROP })

        // Retry the same recorded event; no replacement timestamp or sample is fabricated.
        replay.finish(drop)
        replay.runBackground()
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        replay.runMain()
        assertEquals(RoastSessionStatus.STOPPED, replay.session.snapshot().status)
        replay.runBackground()
        replay.runMain()

        val completed = (replay.state as RoastFinishState.Completed).session
        assertEquals(1, replay.journal.record!!.events.count { it.type == RoastEventTypes.DROP })
        assertEquals(drop, completed.events.single { it.type == RoastEventTypes.DROP })
        assertEquals(535_750L, completed.events.single { it.type == RoastEventTypes.DROP }.elapsedMillis)
        assertEquals(535_751L, completed.snapshot.elapsedMillis)
        assertEquals(2, replay.journal.dropWriteCalls)
        assertEquals(1, replay.journal.finishCalls)
    }

    @Test
    fun invalidDropCreationIsReportedWithoutStoppingTheRealSession() {
        val replay = Replay()
        replay.playSamples()
        replay.restoreRecordedEvents(includeDrop = false)

        replay.finishAt(replay.fixture.startTimeMillis - 1, null)

        assertTrue((replay.state as RoastFinishState.Failed).message.contains("無法記錄出豆"))
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        assertTrue(replay.events.snapshot().none { it.type == RoastEventTypes.DROP })
        assertEquals(0, replay.journal.dropWriteCalls)
        assertEquals(0, replay.journal.finishCalls)
        assertFalse(replay.hasPendingBackgroundWork())
    }

    @Test
    fun thrownDropWriteIsSurfacedAndDoesNotStopSession() {
        val replay = Replay()
        replay.playSamples()
        replay.restoreRecordedEvents()
        val drop = replay.fixture.events.single { it.type == RoastEventTypes.DROP }
        replay.journal.throwNextDropWrite = true

        replay.finish(drop)
        replay.runBackground()
        replay.runMain()

        assertTrue((replay.state as RoastFinishState.Failed).message.contains("模擬例外"))
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        assertEquals(0, replay.journal.finishCalls)
        assertEquals(drop, replay.visibleEvents.single { it.type == RoastEventTypes.DROP })
    }

    @Test
    fun failedCompletionRetriesStoppedSessionWithoutDuplicatingRecordedDrop() {
        val replay = Replay()
        replay.playSamples()
        replay.restoreRecordedEvents()
        val drop = replay.fixture.events.single { it.type == RoastEventTypes.DROP }
        replay.journal.failNextFinish = true

        replay.finish(drop)
        replay.runBackground()
        replay.runMain()
        replay.runBackground()
        replay.runMain()
        assertTrue((replay.state as RoastFinishState.Failed).message.contains("完成保存失敗"))
        assertEquals(RoastSessionStatus.STOPPED, replay.session.snapshot().status)
        assertTrue(replay.retryState.isPending)

        replay.finish(drop)
        replay.runBackground()
        replay.runMain()
        val completed = (replay.state as RoastFinishState.Completed).session
        assertFalse(replay.retryState.isPending)
        assertEquals(1, replay.journal.dropWriteCalls)
        assertEquals(2, replay.journal.finishCalls)
        assertEquals(drop, completed.events.single { it.type == RoastEventTypes.DROP })
    }

    @Test
    fun syntheticScreenClearedAfterDropWriteCannotInterruptProcessCompletion() {
        val replay = ProcessReplay()
        replay.queueSamples(replay.fixture.samples)
        replay.drainSamples(replay.fixture.samples.size)
        val oldStore = ViewModelStore()
        val oldScreen = replay.attach(oldStore)
        oldScreen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        oldScreen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        replay.io.runNext() // Drop persisted; continuation is waiting on the main queue.
        oldStore.clear()
        val newStore = ViewModelStore()
        val newScreen = replay.attach(newStore)
        assertNotSame(oldScreen, newScreen)
        assertTrue(oldScreen.cleared)
        assertTrue(newScreen.state is RoastFinishState.Saving)
        assertFalse(replay.io.isShutdown)
        replay.runMain()
        replay.io.runNext()
        assertTrue(replay.foregroundActive)
        replay.runMain()

        val completed = (newScreen.state as RoastFinishState.Completed).session
        assertEquals(replay.fixture.samples, completed.snapshot.samples)
        assertEquals(replay.fixture.events, completed.events)
        assertEquals(1, replay.journal.dropWriteCalls)
        assertEquals(1, replay.journal.finishCalls)
        assertEquals(listOf("recording-stopped", "service-stopped"), replay.lifecycle)
        newStore.clear()
    }

    @Test
    fun syntheticFailedDropSurvivesClearedViewModelStoreAndNewScreenOwner() {
        val replay = ProcessReplay()
        replay.queueSamples(replay.fixture.samples)
        replay.drainSamples(replay.fixture.samples.size)
        val oldStore = ViewModelStore()
        val oldScreen = replay.attach(oldStore)
        replay.journal.failNextDropWrites = 1
        oldScreen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        replay.io.runNext()
        replay.runMain()
        assertTrue((oldScreen.state as RoastFinishState.Failed).message.contains("出豆事件保存失敗"))
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        assertEquals(replay.drop, replay.events.snapshot().single { it.type == RoastEventTypes.DROP })
        assertTrue(replay.foregroundActive)

        // Synthetic user event after the failed Drop advances the event number before navigation.
        val custom = replay.addCustomEvent(replay.drop.timestampMillis + 100L)
        replay.io.runNext()
        oldStore.clear() // The first screen owner is really cleared in this host simulation.
        val newStore = ViewModelStore()
        val newScreen = replay.attach(newStore)
        assertNotSame(oldScreen, newScreen)
        assertTrue(oldScreen.cleared)
        assertTrue(newScreen.state is RoastFinishState.Failed)
        assertTrue(replay.guard.returnToExistingSession)
        assertEquals(replay.drop, newScreen.events.single { it.type == RoastEventTypes.DROP })
        assertEquals(custom, newScreen.events.single { it.type.id.startsWith("custom:") })

        newScreen.finish(replay.drop.timestampMillis + 10_000L, null)
        replay.io.runNext()
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        replay.runMain()
        assertEquals(RoastSessionStatus.STOPPED, replay.session.snapshot().status)
        assertTrue(replay.foregroundActive)
        replay.io.runNext()
        assertTrue(replay.foregroundActive) // Even a committed transaction is not a verified read.
        replay.runMain()

        val completed = (newScreen.state as RoastFinishState.Completed).session
        assertEquals(replay.fixture.samples, completed.snapshot.samples)
        assertEquals(replay.drop, completed.events.single { it.type == RoastEventTypes.DROP })
        assertEquals(1, completed.events.count { it.type == RoastEventTypes.DROP })
        assertEquals(1, completed.events.count { it.id == custom.id })
        assertEquals(2, replay.journal.dropWriteCalls)
        assertEquals(1, replay.journal.finishCalls)
        assertFalse(replay.foregroundActive)
        assertEquals(listOf("recording-stopped", "service-stopped"), replay.lifecycle)
        newStore.clear()
    }

    @Test
    fun syntheticPendingSampleFailureDrainsBeforeDropAndPreventsLateWrites() {
        val replay = ProcessReplay()
        val screenStore = ViewModelStore()
        val screen = replay.attach(screenStore)
        val beforeLast = replay.fixture.samples.dropLast(1)
        replay.journal.failSamples = true
        replay.queueSamples(beforeLast)
        replay.drainSamples(beforeLast.size)
        screen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        replay.io.runNext() // Existing sample backlog blocks the Drop write.
        replay.runMain()
        assertEquals(0, replay.journal.dropWriteCalls)
        assertEquals(0, replay.journal.finishCalls)
        assertEquals(RoastSessionStatus.RUNNING, replay.session.snapshot().status)
        assertTrue(replay.writes.hasPending)
        assertTrue(replay.foregroundActive)

        replay.journal.failSamples = false
        screen.finish(replay.drop.timestampMillis + 1_000L, null)
        replay.io.runNext() // Drain earlier samples, then persist the original Drop.
        assertEquals(1, replay.journal.dropWriteCalls)
        replay.queueSamples(listOf(replay.fixture.samples.last())) // Accepted before the main continuation freezes the session.
        replay.runMain()
        replay.io.runNext() // Last queued sample precedes the completion transaction.
        replay.io.runNext()
        replay.runMain()
        val completed = (screen.state as RoastFinishState.Completed).session
        assertEquals(replay.fixture.samples, completed.snapshot.samples)
        assertEquals(replay.fixture.events, completed.events)
        assertEquals(1, replay.journal.finishCalls)
        assertFalse(replay.writes.hasPending)
        assertTrue(replay.writes.flush().saved) // A stale retry callback has no writes after STOPPED.
        assertEquals(replay.fixture.samples, replay.journal.record!!.snapshot.samples)
        assertEquals(1, replay.journal.record!!.events.count { it.type == RoastEventTypes.DROP })
        val operations = replay.journal.operations
        assertTrue(operations.indexOf("drop") < operations.lastIndexOf("sample"))
        assertTrue(operations.lastIndexOf("sample") < operations.indexOf("finish"))
        assertTrue(operations.indexOf("finish") < operations.lastIndexOf("load"))
        assertEquals(listOf("recording-stopped", "service-stopped"), replay.lifecycle)
        screenStore.clear()
    }

    @Test
    fun syntheticSampleFailureAfterDropRetainsStoppedSessionUntilQueueRecovers() {
        val replay = ProcessReplay()
        val beforeLast = replay.fixture.samples.dropLast(1)
        replay.queueSamples(beforeLast)
        replay.drainSamples(beforeLast.size)
        val oldStore = ViewModelStore()
        val oldScreen = replay.attach(oldStore)
        oldScreen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        replay.io.runNext() // The Drop is committed while the session is still RUNNING.
        replay.journal.failSamples = true
        replay.queueSamples(listOf(replay.fixture.samples.last()))
        replay.runMain() // Freeze the session and enqueue completion behind that sample.
        replay.io.runNext() // The last sample fails and remains in the production queue.
        replay.io.runNext() // Completion must fail before attempting the transaction.
        replay.runMain()
        assertTrue(oldScreen.state is RoastFinishState.Failed)
        assertEquals(RoastSessionStatus.STOPPED, replay.session.snapshot().status)
        assertTrue(replay.retry.isPending)
        assertTrue(replay.writes.hasPending)
        assertTrue(replay.foregroundActive)
        assertEquals(0, replay.journal.finishCalls)

        oldStore.clear()
        val newStore = ViewModelStore()
        val newScreen = replay.attach(newStore)
        assertNotSame(oldScreen, newScreen)
        assertTrue(replay.guard.returnToExistingSession)
        replay.journal.failSamples = false
        newScreen.finish(replay.drop.timestampMillis + 1_000L, null)
        replay.io.runNext()
        assertTrue(replay.foregroundActive)
        replay.runMain()
        val completed = (newScreen.state as RoastFinishState.Completed).session
        assertEquals(replay.fixture.samples, completed.snapshot.samples)
        assertEquals(replay.fixture.events, completed.events)
        assertEquals(1, replay.journal.dropWriteCalls)
        assertEquals(1, replay.journal.finishCalls)
        assertFalse(replay.writes.hasPending)
        assertFalse(replay.foregroundActive)
        newStore.clear()
    }

    @Test
    fun syntheticCompletionOrReloadFailureSurvivesNewScreenUntilVerified() {
        listOf("finish", "load-null", "load-throw").forEach { failure ->
            val replay = ProcessReplay()
            replay.queueSamples(replay.fixture.samples)
            replay.drainSamples(replay.fixture.samples.size)
            val oldStore = ViewModelStore()
            val oldScreen = replay.attach(oldStore)
            when (failure) {
                "finish" -> replay.journal.failNextFinish = true
                "load-null" -> replay.journal.failNextLoadWithNull = true
                else -> replay.journal.throwNextLoad = true
            }
            oldScreen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
            replay.io.runNext()
            replay.runMain()
            replay.io.runNext()
            replay.runMain()
            assertTrue(oldScreen.state is RoastFinishState.Failed)
            assertTrue(replay.retry.isPending)
            assertTrue(replay.guard.returnToExistingSession)
            assertTrue(replay.foregroundActive)
            oldStore.clear()
            val newStore = ViewModelStore()
            val newScreen = replay.attach(newStore)
            assertNotSame(oldScreen, newScreen)
            assertTrue(newScreen.state is RoastFinishState.Failed)
            assertTrue(replay.guard.returnToExistingSession)
            if (failure != "finish") {
                replay.journal.failNextLoadWithNull = true
                newScreen.finish(replay.drop.timestampMillis + 1_000L, null)
                replay.io.runNext()
                replay.runMain()
                assertTrue(newScreen.state is RoastFinishState.Failed)
                assertTrue(replay.foregroundActive)
                assertEquals(1, replay.journal.finishCalls)
            }
            newScreen.finish(replay.drop.timestampMillis + 1_000L, null)
            replay.io.runNext()
            assertTrue(replay.foregroundActive)
            replay.runMain()
            val completed = (newScreen.state as RoastFinishState.Completed).session
            assertEquals(replay.fixture.samples, completed.snapshot.samples)
            assertEquals(replay.fixture.events, completed.events)
            assertEquals(if (failure == "finish") 2 else 1, replay.journal.finishCalls)
            assertEquals(1, replay.journal.dropWriteCalls)
            assertFalse(replay.foregroundActive)
            newStore.clear()
        }
    }

    @Test
    fun syntheticIncompleteCommittedRecordDoesNotStopServiceOrMasqueradeAsComplete() {
        val replay = ProcessReplay()
        replay.queueSamples(replay.fixture.samples)
        replay.drainSamples(replay.fixture.samples.size)
        val store = ViewModelStore()
        val screen = replay.attach(store)
        replay.journal.failNextLoadWithNull = true
        screen.finish(replay.drop.timestampMillis, replay.drop.temperatureSnapshot)
        replay.io.runNext()
        replay.runMain()
        replay.io.runNext()
        replay.runMain()

        val complete = replay.journal.record!!
        replay.journal.record = complete.copy(snapshot = complete.snapshot.copy(samples = complete.snapshot.samples.dropLast(1)))
        screen.finish(replay.drop.timestampMillis + 1_000L, null)
        replay.io.runNext()
        replay.runMain()
        assertTrue((screen.state as RoastFinishState.Failed).message.contains("內容不一致"))
        assertTrue(replay.retry.isPending)
        assertTrue(replay.foregroundActive)
        assertEquals(1, replay.journal.finishCalls)

        replay.journal.record = complete
        screen.finish(replay.drop.timestampMillis + 1_000L, null)
        replay.io.runNext()
        replay.runMain()
        val saved = (screen.state as RoastFinishState.Completed).session
        assertEquals(replay.fixture.samples, saved.snapshot.samples)
        assertEquals(replay.fixture.events, saved.events)
        assertEquals(1, replay.journal.finishCalls)
        assertFalse(replay.foregroundActive)
        store.clear()
    }

    private data class Fixture(
        val sessionId: String,
        val beanName: String,
        val deviceName: String,
        val startTimeMillis: Long,
        val endTimeMillis: Long,
        val samples: List<RoastSessionSample>,
        val events: List<RoastEvent>,
    ) {
        companion object {
            fun read(): Fixture {
                val alog = requireNotNull(
                    Fixture::class.java.getResourceAsStream("/fixtures/olomo-recording-redacted.alog"),
                ).bufferedReader().use { it.readText() }
                fun scalar(key: String) = requireNotNull(
                    Regex("'$key': '([^']*)'").find(alog)?.groupValues?.get(1),
                ) { "Missing .alog field: $key" }
                fun number(key: String) = requireNotNull(
                    Regex("'$key': (\\d+)").find(alog)?.groupValues?.get(1)?.toLong(),
                ) { "Missing .alog field: $key" }
                fun series(key: String) = requireNotNull(
                    Regex("""'$key': \[([^\]]*)\]""").find(alog)?.groupValues?.get(1),
                ) { "Missing .alog series: $key" }
                    .split(',').map { it.trim().toDouble() }

                require("'id': 'channel-1', 'unit': '°C', 'semantic_role': 'BT'" in alog)
                require("'id': 'channel-2', 'unit': '°C', 'semantic_role': 'ET'" in alog)
                val timeSeconds = series("timex")
                val et = series("temp1")
                val bt = series("temp2")
                require(timeSeconds.size == et.size && et.size == bt.size)
                val start = number("start_time_ms")
                val samples = timeSeconds.indices.map { index ->
                    val elapsedMillis = kotlin.math.round(timeSeconds[index] * 1_000.0).toLong()
                    RoastSessionSample(
                        timestampMillis = start + elapsedMillis,
                        elapsedMillis = elapsedMillis,
                        readings = listOf(
                            RoastChannelReading("channel-1", bt[index], "°C"),
                            RoastChannelReading("channel-2", et[index], "°C"),
                        ),
                    )
                }
                val events = Regex(
                    "'id': '([^']+)', 'type_id': '([^']+)', 'display_name': '([^']+)', " +
                        "'timestamp_ms': (\\d+), 'elapsed_ms': (\\d+), 'note': (?:None|'[^']*'), " +
                        "'temperature_snapshot': (None|\\{[^}]*})",
                ).findAll(alog).map { match ->
                    val type = requireNotNull(RoastEventTypes.BUILT_IN.singleOrNull { it.id == match.groupValues[2] })
                    val temperatureText = match.groupValues[6]
                    val temperatures = if (temperatureText == "None") null else {
                        val values = Regex("'([^']+)': ([0-9.]+)").findAll(temperatureText)
                            .associate { it.groupValues[1] to it.groupValues[2].toDouble() }
                        RoastEventTemperatureSnapshot(values)
                    }
                    RoastEvent(
                        id = match.groupValues[1],
                        type = type,
                        timestampMillis = match.groupValues[4].toLong(),
                        elapsedMillis = match.groupValues[5].toLong(),
                        temperatureSnapshot = temperatures,
                    )
                }.toList()
                require(events.isNotEmpty()) { "No recorded events in .alog" }

                return Fixture(
                    sessionId = scalar("session_id"),
                    beanName = scalar("bean_name"),
                    deviceName = scalar("device_name"),
                    startTimeMillis = start,
                    endTimeMillis = number("end_time_ms"),
                    samples = samples,
                    events = events.sortedBy { it.elapsedMillis },
                )
            }
        }
    }

    private class Replay {
        val fixture = Fixture.read()
        private var nowMillis = fixture.startTimeMillis
        val session = RoastSession(RoastTimeSource { nowMillis })
        val events = RoastEventStore()
        val journal = TestJournal()
        val retryState = RoastCompletionRetryState()
        private val background = ArrayDeque<() -> Unit>()
        private val main = ArrayDeque<() -> Unit>()
        var state: RoastFinishState? = null
        var visibleEvents: List<RoastEvent> = emptyList()
        private val coordinator = RoastFinishCoordinator(
            session,
            events,
            journal,
            retryState,
            executeInBackground = { background.addLast(it) },
            executeOnMain = { main.addLast(it) },
        )

        init {
            val snapshot = session.start(
                RoastProfileMetadata("olomo", "fixture"),
                fixture.startTimeMillis,
                fixture.sessionId,
                fixture.beanName,
            )
            assertTrue(
                journal.begin(
                    RoastPersistedSession(
                        sessionId = fixture.sessionId,
                        beanName = fixture.beanName,
                        snapshot = snapshot,
                        device = RoastDeviceSnapshot(fixture.deviceName, null),
                        profileSnapshotJson = "{}",
                        channels = listOf(
                            RoastSessionChannelSnapshot("channel-1", "°C", RoastChannelSemanticRole.BT, ordinal = 0),
                            RoastSessionChannelSnapshot("channel-2", "°C", RoastChannelSemanticRole.ET, ordinal = 1),
                        ),
                    ),
                ).saved,
            )
        }

        fun playSamples(): List<RoastSessionSample> {
            val detector = ChargeTemperatureDropDetector("channel-1")
            return fixture.samples.mapNotNull { sample ->
                nowMillis = sample.timestampMillis
                val accepted = session.accept(RoastSample(sample.timestampMillis, sample.readings)).latestSample!!
                assertEquals(sample, accepted)
                assertTrue(journal.appendSample(fixture.sessionId, accepted).saved)
                detector.observe(accepted)
            }
        }

        fun restoreRecordedEvents(includeDrop: Boolean = true) {
            val beforeDrop = fixture.events.filterNot { it.type == RoastEventTypes.DROP }
            events.restore(if (includeDrop) fixture.events else beforeDrop)
            journal.seedEvents(beforeDrop)
        }

        fun finish(drop: RoastEvent) {
            finishAt(drop.timestampMillis, drop.temperatureSnapshot)
        }

        fun finishAt(timestampMillis: Long, temperatures: RoastEventTemperatureSnapshot?) {
            nowMillis = fixture.endTimeMillis
            coordinator.finish(
                timestampMillis,
                temperatures,
                { visibleEvents = it },
                { state = it },
            )
        }

        fun runBackground() = background.removeFirst().invoke()
        fun runMain() = main.removeFirst().invoke()
        fun hasPendingBackgroundWork() = background.isNotEmpty()
    }

    /** Synthetic process stand-in using the production automatic-event, recorder, queue and completion paths. */
    private class SyntheticAutomaticReplay(persisted: RoastPersistedSession? = null) {
        private val sessionId = "synthetic-automatic-events"
        private val channels = listOf(RoastSessionChannelSnapshot("bt", "°C", RoastChannelSemanticRole.BT))
        val io = ControlledExecutor()
        private val main = ArrayDeque<() -> Unit>()
        val journal = TestJournal()
        val session = RoastSession(RoastTimeSource { 20_000L }).apply {
            if (persisted == null) {
                start(RoastProfileMetadata("synthetic", "1"), 1_000L, sessionId, "模擬烘焙")
            } else {
                restore(persisted.snapshot)
            }
        }
        val events = RoastEventStore().apply { if (persisted != null) restore(persisted.events) }
        val writes = PendingJournalWrites(journal, sessionId, session.snapshot().samples.size)
        val retry = RoastCompletionRetryState()
        val lifecycle = mutableListOf<String>()
        var foregroundActive = true
        var state: RoastFinishState? = null
        var threshold: Double? = 150.0
        private val listeners = linkedSetOf<(RoastFinishState?, List<RoastEvent>) -> Unit>()
        val guard = RoastStartGuard(
            sessionStatus = { session.snapshot().status },
            completionInProgress = { state is RoastFinishState.Saving },
            completionPending = { retry.isPending },
            foregroundInUse = { foregroundActive },
            stopForeground = { foregroundActive = false },
        )
        val automatic = AutomaticRoastEvents(
            sessionStatus = { session.snapshot().status },
            events = { events.snapshot() },
            beanTemperatureChannelId = { "bt" },
            dryEndTemperature = { threshold },
            addEvent = { type, sample ->
                val values = sample.readings.filter { it.error == null && it.value != null }
                    .associate { it.channelId to requireNotNull(it.value) }
                addManual(type, sample.timestampMillis, values.takeIf { it.isNotEmpty() }?.let(::RoastEventTemperatureSnapshot))
            },
        )
        private lateinit var recorder: RecordingContinuity

        init {
            val initial = persisted ?: RoastPersistedSession(
                sessionId = sessionId,
                beanName = "模擬烘焙",
                snapshot = session.snapshot(),
                device = RoastDeviceSnapshot(null, null),
                profileSnapshotJson = "{}",
                channels = channels,
            )
            assertTrue(journal.begin(initial).saved)
            replaceRecorder()
        }

        fun replaceRecorder() {
            recorder = RecordingContinuity(
                session, channels, 3_000L,
                append = { sample, debug -> io.execute { writes.append(sample, debug) } },
                log = {},
                hasCharge = { events.snapshot().any { it.type.id == RoastEventTypes.CHARGE.id } },
                hasDrop = { events.snapshot().any { it.type.id == RoastEventTypes.DROP.id } },
                onCharge = automatic::chargeDetected,
                onAcceptedSample = automatic::sampleAccepted,
            )
        }

        fun record(timestamp: Long, temperature: Double) {
            recordReadings(timestamp, listOf(RoastChannelReading("bt", temperature, "°C")))
        }

        fun recordReadings(timestamp: Long, readings: List<RoastChannelReading>) {
            recorder.record(
                RoastSample(timestamp, readings),
                RoastSampleDebugSnapshot(),
            )
        }

        fun addManual(
            type: RoastEventType,
            timestamp: Long,
            temperature: RoastEventTemperatureSnapshot? = null,
        ): RoastEvent {
            val event = events.addEvent(session.snapshot(), type, timestamp, temperature)
            io.execute { writes.upsert(event) }
            notifyListeners()
            return event
        }

        fun finish(timestamp: Long, temperature: Double) {
            if (state is RoastFinishState.Saving) return
            RoastFinishCoordinator(
                session, events, journal, retry,
                executeInBackground = { io.execute(it) },
                executeOnMain = { main.addLast(it) },
                writeDrop = { _, event -> writes.writeDrop(event) },
                finishJournal = { _, snapshot, expected -> writes.finish(snapshot, expected) },
                onSessionStopped = { lifecycle += "recording-stopped" },
            ).finish(
                timestamp, RoastEventTemperatureSnapshot(mapOf("bt" to temperature)),
                onEventsChanged = { notifyListeners() },
                onStateChanged = { next ->
                    state = next
                    if (next is RoastFinishState.Completed) {
                        foregroundActive = false
                        lifecycle += "service-stopped"
                    }
                    notifyListeners()
                },
            )
        }

        fun runMain() = main.removeFirst().invoke()

        fun attach(store: ViewModelStore): SyntheticScreenModel {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SyntheticScreenModel(this@SyntheticAutomaticReplay) as T
            }
            return ViewModelProvider(store, factory)[SyntheticScreenModel::class.java]
        }

        fun listen(listener: (RoastFinishState?, List<RoastEvent>) -> Unit): () -> Unit {
            listeners += listener
            listener(state, events.snapshot())
            return { listeners -= listener }
        }

        private fun notifyListeners() = listeners.toList().forEach { it(state, events.snapshot()) }
    }

    private class SyntheticScreenModel(private val process: SyntheticAutomaticReplay) : ViewModel() {
        var state: RoastFinishState? = null
        var events: List<RoastEvent> = emptyList()
        var cleared = false
        private val detach = process.listen { next, timeline -> state = next; events = timeline }
        fun finish(timestamp: Long, temperature: Double) = process.finish(timestamp, temperature)
        override fun onCleared() { cleared = true; detach(); super.onCleared() }
    }

    /** Host stand-in for process lifetime; uses the production coordinator, queue and guard. */
    private class ProcessReplay {
        val fixture = Fixture.read()
        val drop = fixture.events.single { it.type == RoastEventTypes.DROP }
        val io = ControlledExecutor()
        private val main = ArrayDeque<() -> Unit>()
        val journal = TestJournal()
        val session = RoastSession(RoastTimeSource { fixture.endTimeMillis })
        val events = RoastEventStore()
        val retry = RoastCompletionRetryState()
        val writes = PendingJournalWrites(journal, fixture.sessionId, 0)
        val lifecycle = mutableListOf<String>()
        var foregroundActive = true
        var state: RoastFinishState? = null
        private val listeners = linkedSetOf<(RoastFinishState?, List<RoastEvent>) -> Unit>()
        val guard = RoastStartGuard(
            sessionStatus = { session.snapshot().status },
            completionInProgress = { state is RoastFinishState.Saving },
            completionPending = { retry.isPending },
            foregroundInUse = { foregroundActive },
            stopForeground = { foregroundActive = false },
        )

        init {
            val snapshot = session.start(
                RoastProfileMetadata("olomo", "fixture"), fixture.startTimeMillis, fixture.sessionId, fixture.beanName,
            )
            assertTrue(journal.begin(RoastPersistedSession(
                sessionId = fixture.sessionId,
                beanName = fixture.beanName,
                snapshot = snapshot,
                device = RoastDeviceSnapshot(fixture.deviceName, null),
                profileSnapshotJson = "{}",
                channels = listOf(
                    RoastSessionChannelSnapshot("channel-1", "°C", RoastChannelSemanticRole.BT, ordinal = 0),
                    RoastSessionChannelSnapshot("channel-2", "°C", RoastChannelSemanticRole.ET, ordinal = 1),
                ),
            )).saved)
            val beforeDrop = fixture.events.filterNot { it.type == RoastEventTypes.DROP }
            events.restore(beforeDrop)
            journal.seedEvents(beforeDrop)
        }

        fun queueSamples(samples: List<RoastSessionSample>) {
            samples.forEach { sample ->
                val accepted = session.accept(RoastSample(sample.timestampMillis, sample.readings)).latestSample!!
                assertEquals(sample, accepted)
                io.execute { writes.append(accepted, RoastSampleDebugSnapshot()) }
            }
        }

        fun drainSamples(count: Int) = repeat(count) { io.runNext() }
        fun runMain() = main.removeFirst().invoke()

        fun addCustomEvent(timestamp: Long): RoastEvent {
            val event = events.addEvent(session.snapshot(), RoastEventTypes.custom("synthetic", "模擬自訂事件"), timestamp)
            io.execute { writes.upsert(event) }
            notifyListeners()
            return event
        }

        fun finish(timestamp: Long, temperatures: RoastEventTemperatureSnapshot?) {
            if (state is RoastFinishState.Saving) return
            RoastFinishCoordinator(
                session, events, journal, retry,
                executeInBackground = { io.execute(it) },
                executeOnMain = { main.addLast(it) },
                writeDrop = { _, event -> writes.writeDrop(event) },
                finishJournal = { _, snapshot, expectedEvents -> writes.finish(snapshot, expectedEvents) },
                onSessionStopped = { lifecycle += "recording-stopped" },
            ).finish(
                timestamp, temperatures,
                onEventsChanged = { notifyListeners() },
                onStateChanged = { next ->
                    state = next
                    if (next is RoastFinishState.Completed) {
                        foregroundActive = false
                        lifecycle += "service-stopped"
                    }
                    notifyListeners()
                },
            )
        }

        fun attach(store: ViewModelStore): ProcessScreenModel {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = ProcessScreenModel(this@ProcessReplay) as T
            }
            return ViewModelProvider(store, factory)[ProcessScreenModel::class.java]
        }

        fun listen(listener: (RoastFinishState?, List<RoastEvent>) -> Unit): () -> Unit {
            listeners += listener
            listener(state, events.snapshot())
            return { listeners -= listener }
        }

        private fun notifyListeners() = listeners.toList().forEach { it(state, events.snapshot()) }
    }

    private class ProcessScreenModel(private val process: ProcessReplay) : ViewModel() {
        var state: RoastFinishState? = null
        var events: List<RoastEvent> = emptyList()
        var cleared = false
        private val detach = process.listen { next, timeline -> state = next; events = timeline }
        fun finish(timestamp: Long, temperatures: RoastEventTemperatureSnapshot?) = process.finish(timestamp, temperatures)
        override fun onCleared() { cleared = true; detach(); super.onCleared() }
    }

    private class ControlledExecutor : AbstractExecutorService() {
        private val tasks = ArrayDeque<Runnable>()
        private var shutdown = false

        override fun execute(command: Runnable) {
            if (shutdown) throw RejectedExecutionException("synthetic closed executor")
            tasks.addLast(command)
        }

        fun runNext() = tasks.removeFirst().run()
        fun runAll() { while (tasks.isNotEmpty()) runNext() }
        override fun shutdown() { shutdown = true }
        override fun shutdownNow(): MutableList<Runnable> {
            shutdown = true
            return tasks.toMutableList().also { tasks.clear() }
        }
        override fun isShutdown(): Boolean = shutdown
        override fun isTerminated(): Boolean = shutdown && tasks.isEmpty()
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = isTerminated
    }

    private class TestJournal : RoastJournalRepository {
        var record: RoastPersistedSession? = null
        var failSamples = false
        var failNextDropWrites = 0
        var throwNextDropWrite = false
        var failNextFinish = false
        var failNextLoadWithNull = false
        var throwNextLoad = false
        var dropWriteCalls = 0
        var finishCalls = 0
        val operations = mutableListOf<String>()

        override fun begin(session: RoastPersistedSession): RoastSessionSaveResult {
            record = session
            return saved(session.sessionId)
        }

        override fun appendSample(
            sessionId: String,
            sample: RoastSessionSample,
            debug: RoastSampleDebugSnapshot?,
        ): RoastSessionSaveResult {
            operations += "sample"
            if (failSamples) return RoastSessionSaveResult(sessionId, false, "模擬樣本寫入失敗")
            val current = requireNotNull(record)
            assertEquals(RoastSessionStatus.RUNNING, current.snapshot.status)
            record = current.copy(
                snapshot = current.snapshot.copy(
                    samples = current.snapshot.samples + sample,
                    elapsedMillis = sample.elapsedMillis,
                ),
                sampleDebug = current.sampleDebug + (current.snapshot.samples.size to (debug ?: RoastSampleDebugSnapshot())),
            )
            return saved(sessionId)
        }

        fun seedEvents(events: List<RoastEvent>) {
            record = requireNotNull(record).copy(events = events)
        }

        override fun upsertEvent(sessionId: String, event: RoastEvent): RoastSessionSaveResult {
            if (event.type == RoastEventTypes.DROP) {
                operations += "drop"
                dropWriteCalls++
                if (throwNextDropWrite) {
                    throwNextDropWrite = false
                    throw IllegalStateException("模擬例外")
                }
                if (failNextDropWrites > 0) {
                    failNextDropWrites--
                    return RoastSessionSaveResult(sessionId, false, "模擬寫入失敗")
                }
            }
            val current = requireNotNull(record)
            assertEquals(RoastSessionStatus.RUNNING, current.snapshot.status)
            record = current.copy(events = current.events.filterNot { it.id == event.id } + event)
            return saved(sessionId)
        }

        override fun finish(
            sessionId: String,
            stoppedSnapshot: RoastSessionSnapshot,
            expectedEvents: List<RoastEvent>,
        ): RoastSessionSaveResult {
            finishCalls++
            operations += "finish"
            if (failNextFinish) {
                failNextFinish = false
                return RoastSessionSaveResult(sessionId, false, "模擬完成失敗")
            }
            val current = requireNotNull(record)
            assertEquals(RoastSessionStatus.RUNNING, current.snapshot.status)
            assertEquals(current.snapshot.samples, stoppedSnapshot.samples)
            assertTrue(stoppedSnapshot.elapsedMillis >= current.snapshot.samples.last().elapsedMillis)
            record = current.copy(snapshot = stoppedSnapshot, events = expectedEvents)
            return saved(sessionId)
        }

        override fun load(sessionId: String): RoastPersistedSession? {
            operations += "load"
            if (throwNextLoad) {
                throwNextLoad = false
                throw IllegalStateException("模擬讀取例外")
            }
            if (failNextLoadWithNull) {
                failNextLoadWithNull = false
                return null
            }
            return record?.takeIf { it.sessionId == sessionId }
        }
        override fun loadRunning(): RoastPersistedSession? = record?.takeIf { it.snapshot.status == RoastSessionStatus.RUNNING }
        override fun listCompleted(): List<RoastPersistedSession> =
            listOfNotNull(record?.takeIf { it.snapshot.status == RoastSessionStatus.STOPPED })

        private fun saved(sessionId: String) = RoastSessionSaveResult(sessionId, true)
    }
}
