package uk.dystopiaowo.artisanmobile.roast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DryEndTemperatureDetectorTest {
    private val detector = DryEndTemperatureDetector("bt", 150.0)

    @Test
    fun detectsDryEndOnlyAfterChargeAndBeforeFirstCrackOrDrop() {
        val sample150 = sample(60_000L, 150.0)
        assertFalse(detector.shouldRecordDryEnd(sample150, emptyList()))

        val charged = listOf(event(RoastEventTypes.CHARGE, 10_000L))
        assertFalse(detector.shouldRecordDryEnd(sample(50_000L, 149.9), charged))
        assertTrue(detector.shouldRecordDryEnd(sample150, charged))

        val withDryEnd = charged + event(RoastEventTypes.DRY_END, 60_000L)
        assertFalse(detector.shouldRecordDryEnd(sample(70_000L, 160.0), withDryEnd))

        val withFirstCrack = charged + event(RoastEventTypes.FIRST_CRACK_START, 300_000L)
        assertFalse(detector.shouldRecordDryEnd(sample(310_000L, 195.0), withFirstCrack))

        val withDrop = charged + event(RoastEventTypes.DROP, 400_000L)
        assertFalse(detector.shouldRecordDryEnd(sample(410_000L, 180.0), withDrop))
    }

    @Test
    fun ignoresErroredOrMissingReadings() {
        val charged = listOf(event(RoastEventTypes.CHARGE, 10_000L))
        val errored = RoastSessionSample(
            timestampMillis = 1_060_000L,
            elapsedMillis = 60_000L,
            readings = listOf(RoastChannelReading("bt", 155.0, "°C", "timeout")),
        )
        assertFalse(detector.shouldRecordDryEnd(errored, charged))
    }

    private fun sample(elapsedMillis: Long, bt: Double) = RoastSessionSample(
        timestampMillis = 1_000_000L + elapsedMillis,
        elapsedMillis = elapsedMillis,
        readings = listOf(RoastChannelReading("bt", bt, "°C", null)),
    )

    private fun event(type: RoastEventType, elapsedMillis: Long) = RoastEvent(
        id = "e-${type.id}",
        type = type,
        timestampMillis = 1_000_000L + elapsedMillis,
        elapsedMillis = elapsedMillis,
    )
}
