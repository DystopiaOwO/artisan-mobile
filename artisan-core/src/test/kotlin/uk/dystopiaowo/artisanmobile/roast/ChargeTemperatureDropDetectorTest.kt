package uk.dystopiaowo.artisanmobile.roast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeTemperatureDropDetectorTest {
    @Test
    fun confirmsFiveDegreeDropOnTwoSamplesAndReturnsFirstCrossing() {
        val detector = ChargeTemperatureDropDetector("bt")

        assertNull(detector.observe(sample(1_000, 200.0)))
        assertNull(detector.observe(sample(2_000, 195.0)))
        val detected = detector.observe(sample(5_000, 194.0))

        assertEquals(2_000L, detected?.timestampMillis)
        assertEquals(1_000L, detected?.elapsedMillis)
        assertEquals(195.0, detected?.readings?.single()?.value ?: Double.NaN, 0.0)
        assertTrue(detector.hasDetectedCharge())
    }

    @Test
    fun reboundBreaksConsecutiveConfirmationAndHigherTemperatureUpdatesHighWatermark() {
        val detector = ChargeTemperatureDropDetector("bt")

        detector.observe(sample(1_000, 200.0))
        assertNull(detector.observe(sample(2_000, 195.0)))
        assertNull(detector.observe(sample(3_000, 196.0)))
        assertEquals(200.0, detector.highWatermark() ?: Double.NaN, 0.0)
        assertNull(detector.observe(sample(4_000, 195.0)))
        assertEquals(4_000L, detector.observe(sample(5_000, 194.0))?.timestampMillis)
    }

    @Test
    fun invalidBeanTemperatureSampleBreaksConsecutiveConfirmation() {
        val detector = ChargeTemperatureDropDetector("bt")

        detector.observe(sample(1_000, 200.0))
        assertNull(detector.observe(sample(2_000, 194.0)))
        assertNull(detector.observe(sample(3_000, 193.0, error = "timeout")))
        assertNull(detector.observe(sample(4_000, 194.0)))
        assertEquals(4_000L, detector.observe(sample(5_000, 193.0))?.timestampMillis)
    }

    @Test
    fun ignoresOtherChannelsAndOnlyDetectsOnce() {
        val detector = ChargeTemperatureDropDetector("bt")

        assertNull(detector.observe(sample(1_000, 200.0, channelId = "et")))
        assertNull(detector.observe(sample(2_000, 200.0)))
        assertNull(detector.observe(sample(3_000, 195.0)))
        val firstCrossing = detector.observe(sample(4_000, 194.0))
        assertEquals(3_000L, firstCrossing?.timestampMillis)
        assertTrue(detector.hasDetectedCharge())
        assertNull(detector.observe(sample(5_000, 180.0)))
    }

    @Test
    fun doesNotTriggerBeforeDropReachesThreshold() {
        val detector = ChargeTemperatureDropDetector("bt")

        detector.observe(sample(1_000, 200.0))
        assertNull(detector.observe(sample(2_000, 196.0)))
        assertNull(detector.observe(sample(3_000, 195.1)))
        assertFalse(detector.hasDetectedCharge())
    }

    private fun sample(
        timestampMillis: Long,
        temperature: Double,
        channelId: String = "bt",
        error: String? = null,
    ) = RoastSessionSample(
        timestampMillis = timestampMillis,
        elapsedMillis = timestampMillis - 1_000,
        readings = listOf(
            RoastChannelReading(
                channelId = channelId,
                value = temperature,
                unit = "°C",
                error = error,
            ),
        ),
    )
}
