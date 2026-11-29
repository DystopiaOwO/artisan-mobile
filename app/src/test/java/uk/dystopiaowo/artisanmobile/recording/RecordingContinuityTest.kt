package uk.dystopiaowo.artisanmobile.recording

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastEventStore
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionObserver
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample

class RecordingContinuityTest {
    @Test
    fun realAlogDoesNotInventAutomaticChargeDuringBackgroundReplay() {
        val replay = replayFixtureWithoutRecording()
        val detected = mutableListOf<RoastSessionSample>()
        val channels = listOf(
            RoastSessionChannelSnapshot("channel-1", "°C", RoastChannelSemanticRole.BT, true, 0),
            RoastSessionChannelSnapshot("channel-2", "°C", RoastChannelSemanticRole.ET, true, 1),
        )
        val recorder = RecordingContinuity(
            replay.session, channels, 3_000, { _, _ -> }, {}, onCharge = { detected += it },
        )
        replay.inputSamples.forEach { sample ->
            recorder.record(RoastSample(sample.timestampMillis, sample.readings), RoastSampleDebugSnapshot())
        }
        assertTrue(detected.isEmpty())
        assertEquals(43_697L, replay.events.snapshot().single { it.type == RoastEventTypes.CHARGE }.elapsedMillis)
    }

    @Test
    fun syntheticBackgroundChargeSurvivesObserverAndRecorderReplacement() {
        val session = RoastSession().apply {
            start(RoastProfileMetadata("synthetic", "1"), 1_000L, "synthetic-charge", "模擬烘焙")
        }
        val events = RoastEventStore()
        val samples = mutableListOf<RoastSessionSample>()
        val channels = listOf(RoastSessionChannelSnapshot("bt", "°C", RoastChannelSemanticRole.BT))
        fun recorder() = RecordingContinuity(
            session, channels, 3_000, { sample, _ -> samples += sample }, {},
            hasCharge = { events.snapshot().any { it.type == RoastEventTypes.CHARGE } },
            hasDrop = { events.snapshot().any { it.type == RoastEventTypes.DROP } },
            onCharge = { crossing ->
                events.addEvent(
                    session.snapshot(), RoastEventTypes.CHARGE, crossing.timestampMillis,
                    RoastEventTemperatureSnapshot(mapOf("bt" to crossing.readings.single().value!!)),
                )
            },
        )
        val oldObserver = session.observe(RoastSessionObserver {})
        oldObserver.close()
        val firstRecorder = recorder()
        firstRecorder.record(RoastSample(2_000L, listOf(RoastChannelReading("bt", 200.0, "°C"))), RoastSampleDebugSnapshot())
        firstRecorder.record(RoastSample(5_000L, listOf(RoastChannelReading("bt", 195.0, "°C"))), RoastSampleDebugSnapshot())
        assertTrue(events.snapshot().isEmpty())

        val resumedRecorder = recorder() // Replays retained samples, without an Activity observer.
        resumedRecorder.record(RoastSample(8_000L, listOf(RoastChannelReading("bt", 194.0, "°C"))), RoastSampleDebugSnapshot())
        val charge = events.snapshot().single()
        assertEquals(RoastEventTypes.CHARGE, charge.type)
        assertEquals(5_000L, charge.timestampMillis)
        assertEquals(195.0, charge.temperatureSnapshot!!.values.getValue("bt"), 0.0)
        assertEquals(3, samples.size)
    }

    @Test
    fun syntheticRestoredDropBlocksChargeDuringReplayAndLaterCooling() {
        val session = RoastSession().apply {
            start(RoastProfileMetadata("synthetic", "1"), 1_000L, "synthetic-drop", "模擬烘焙")
        }
        val events = RoastEventStore()
        val first = RoastSample(2_000L, listOf(RoastChannelReading("bt", 200.0, "°C")))
        session.accept(first)
        val drop = events.addEvent(session.snapshot(), RoastEventTypes.DROP, 3_000L)
        session.accept(RoastSample(4_000L, listOf(RoastChannelReading("bt", 195.0, "°C"))))
        session.accept(RoastSample(7_000L, listOf(RoastChannelReading("bt", 194.0, "°C"))))

        // Synthetic restoration: a fresh event store is populated from the persisted Drop.
        val restoredEvents = RoastEventStore().also { it.restore(listOf(drop)) }
        val accepted = mutableListOf<RoastSessionSample>()
        val recorder = RecordingContinuity(
            session, listOf(RoastSessionChannelSnapshot("bt", "°C", RoastChannelSemanticRole.BT)), 3_000,
            { sample, _ -> accepted += sample }, {},
            hasCharge = { restoredEvents.snapshot().any { it.type == RoastEventTypes.CHARGE } },
            hasDrop = { restoredEvents.snapshot().any { it.type == RoastEventTypes.DROP } },
            onCharge = { crossing -> restoredEvents.addEvent(session.snapshot(), RoastEventTypes.CHARGE, crossing.timestampMillis) },
        )
        assertEquals(listOf(drop), restoredEvents.snapshot()) // Replaying retained samples did not create Charge.
        listOf(200.0, 195.0, 194.0).forEachIndexed { index, temperature ->
            val sample = RoastSample(10_000L + index * 3_000L, listOf(RoastChannelReading("bt", temperature, "°C")))
            recorder.record(sample, RoastSampleDebugSnapshot())
        }
        assertEquals(3, accepted.size)
        assertEquals(listOf(drop), restoredEvents.snapshot())
    }

    @Test
    fun realAlogReplaysItsGapsAndRoastEvents() {
        val replay = replayFixture()

        assertEquals("00000000-0000-4000-8000-000000000001", replay.sessionId)
        assertEquals("OLOMO-TEST-DEVICE", replay.deviceName)
        assertEquals(86, replay.inputSamples.size)
        assertEquals(listOf(128.115, 145.83), replay.gapsSeconds)
        assertEquals(listOf("charge", "dry_end", "first_crack_start", "drop"), replay.events.snapshot().map { it.type.id })
        assertEquals(535_750L, replay.events.snapshot().last().elapsedMillis)
        assertEquals(162.2, replay.inputSamples.last().readings.first { it.channelId == "channel-1" }.value!!, 0.001)
        assertEquals(181.3, replay.inputSamples.last().readings.first { it.channelId == "channel-2" }.value!!, 0.001)

        val markers = replay.persisted.filter { sample -> sample.readings.all { it.value == null } }
        assertEquals(2, markers.size)
        assertTrue(markers.all { sample -> sample.readings.all { it.error!!.contains("原因未知") } })
        assertTrue(replay.logs.any { it.contains("128115 ms") && it.contains("原因未知") })
        assertTrue(replay.logs.any { it.contains("145830 ms") && it.contains("原因未知") })
        assertFalse(replay.inputSamples.any { sample -> sample.readings.any { it.error != null } })
    }

    @Test
    fun recordingContinuesWhileUiObserverIsDetachedAndPersistsKnownFixtureGaps() {
        val replay = replayFixtureWithoutRecording()
        val observed = mutableListOf<Long>()
        var ui = replay.session.observe(RoastSessionObserver { observed += it.elapsedMillis })

        replay.inputSamples.forEach { sample ->
            replay.recorder.record(
                RoastSample(sample.timestampMillis, sample.readings),
                RoastSampleDebugSnapshot(),
            )
            if (sample.elapsedMillis in setOf(95_013L, 182_674L, 388_235L)) ui.close()
            if (sample.elapsedMillis in setOf(167_039L, 310_789L, 534_065L)) {
                ui = replay.session.observe(RoastSessionObserver { observed += it.elapsedMillis })
            }
        }
        ui.close()

        assertEquals(88, replay.persisted.size) // 86 real samples plus two explicit gap markers
        val hiddenSamples = replay.inputSamples.filter { it.elapsedMillis in 95_014L..167_038L }
        assertTrue(hiddenSamples.size > 10)
        assertTrue(hiddenSamples.all { real -> replay.persisted.any { it == real } })
        assertTrue(hiddenSamples.none { it.elapsedMillis in observed })
        assertEquals(310_789L, observed.first { it in 310_000L..311_000L })
        assertFalse(observed.any { it in 182_675L..310_788L })
        assertFalse(observed.any { it in 388_236L..534_064L })
        assertTrue(replay.logs.any { it.contains("原因未知") })
        assertTrue(replay.persisted.count { sample -> sample.readings.all { it.value == null } } == 2)
    }

    private fun replayFixture(): Replay {
        val replay = replayFixtureWithoutRecording()
        replay.inputSamples.forEach { sample ->
            replay.recorder.record(RoastSample(sample.timestampMillis, sample.readings), RoastSampleDebugSnapshot())
        }
        return replay
    }

    private fun replayFixtureWithoutRecording(): Replay {
        // Real samples and events; device and session identifiers are synthetic.
        val bytes = requireNotNull(javaClass.getResourceAsStream("/fixtures/olomo-recording-redacted.alog"))
            .use { it.readBytes() }
        assertEquals(40_625, bytes.size)
        assertEquals(
            "776424969a79158ee7087f9e7dfe288065e55fb11c35088cd37432af47be3c79",
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) },
        )
        val text = bytes.toString(Charsets.UTF_8)
        fun field(pattern: String): String = Regex(pattern).find(text)?.groupValues?.get(1)
            ?: error(".alog fixture is missing $pattern")
        fun numberList(name: String): List<Double> = field("'${Regex.escape(name)}': \\[([^]]*)]")
            .split(',')
            .map { it.trim().toDouble() }

        val sessionId = field("'roastUUID': '([^']+)'")
        val deviceName = field("'roastertype': '([^']+)'")
        val startTime = field("'start_time_ms': (\\d+)").toLong()
        val times = numberList("timex")
        val tempEt = numberList("temp1")
        val tempBt = numberList("temp2")
        require(times.size == tempEt.size && times.size == tempBt.size)
        val channels = listOf(
            RoastSessionChannelSnapshot("channel-1", "°C", RoastChannelSemanticRole.BT, true, 0),
            RoastSessionChannelSnapshot("channel-2", "°C", RoastChannelSemanticRole.ET, true, 1),
        )
        val session = RoastSession().apply {
            start(RoastProfileMetadata("olomo", "fixture"), startTime, sessionId, "測試")
        }
        val persisted = mutableListOf<RoastSessionSample>()
        val logs = mutableListOf<String>()
        val recorder = RecordingContinuity(session, channels, 3_000, { sample, _ -> persisted += sample }, logs::add)
        val inputSamples = times.indices.map { index ->
            val elapsedMillis = (times[index] * 1000).roundToLong()
            RoastSessionSample(
                timestampMillis = startTime + elapsedMillis,
                elapsedMillis = elapsedMillis,
                readings = listOf(
                    RoastChannelReading("channel-1", tempBt[index], "°C"),
                    RoastChannelReading("channel-2", tempEt[index], "°C"),
                ),
            )
        }
        val eventIds = mapOf(
            "charge" to RoastEventTypes.CHARGE,
            "dry_end" to RoastEventTypes.DRY_END,
            "first_crack_start" to RoastEventTypes.FIRST_CRACK_START,
            "drop" to RoastEventTypes.DROP,
        )
        val events = RoastEventStore()
        Regex("'type_id': '([^']+)', 'display_name': '([^']+)', 'timestamp_ms': (\\d+), 'elapsed_ms': (\\d+)")
            .findAll(text)
            .forEach { match ->
                val type = eventIds[match.groupValues[1]] ?: error("unexpected fixture event ${match.groupValues[1]}")
                events.addEvent(session.snapshot(), type, match.groupValues[3].toLong())
            }
        require(events.snapshot().size == eventIds.size) { ".alog fixture does not contain the four known roast events" }
        val gaps = times.zipWithNext { previous, next -> next - previous }.filter { it > 9.0 }
            .map { String.format(Locale.ROOT, "%.3f", it).toDouble() }
        return Replay(sessionId, deviceName, session, inputSamples, recorder, persisted, logs, events, gaps)
    }

    private data class Replay(
        val sessionId: String,
        val deviceName: String,
        val session: RoastSession,
        val inputSamples: List<RoastSessionSample>,
        val recorder: RecordingContinuity,
        val persisted: MutableList<RoastSessionSample>,
        val logs: MutableList<String>,
        val events: RoastEventStore,
        val gapsSeconds: List<Double>,
    )
}
