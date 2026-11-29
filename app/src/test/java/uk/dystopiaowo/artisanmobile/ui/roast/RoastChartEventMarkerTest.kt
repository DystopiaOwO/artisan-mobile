package uk.dystopiaowo.artisanmobile.ui.roast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

class RoastChartEventMarkerTest {
    private val channels = listOf(
        RoastChartChannelDefinition("channel-1", "豆溫（BT）", "°C", RoastChannelSemanticRole.BT),
        RoastChartChannelDefinition("channel-2", "爐溫（ET）", "°C", RoastChannelSemanticRole.ET),
    )

    @Test
    fun buildsTurningYellowAndChargeEtMarkersAndStaggersNearbyLanes() {
        val snapshot = RoastSessionSnapshot(
            status = RoastSessionStatus.STOPPED,
            profile = RoastProfileMetadata("olomo", "0.1"),
            startTimeMillis = 1_000L,
            endTimeMillis = 601_000L,
            elapsedMillis = 600_000L,
            samples = listOf(
                RoastSessionSample(
                    timestampMillis = 1_000L,
                    elapsedMillis = 0L,
                    readings = listOf(
                        RoastChannelReading("channel-1", 172.0, "°C", null),
                        RoastChannelReading("channel-2", 198.4, "°C", null),
                    ),
                ),
                RoastSessionSample(
                    timestampMillis = 21_000L,
                    elapsedMillis = 20_000L,
                    readings = listOf(
                        RoastChannelReading("channel-1", 150.2, "°C", null),
                        RoastChannelReading("channel-2", 188.0, "°C", null),
                    ),
                ),
            ),
        )
        val events = listOf(
            RoastEvent(
                id = "e1",
                type = RoastEventTypes.CHARGE,
                timestampMillis = 1_000L,
                elapsedMillis = 0L,
                temperatureSnapshot = RoastEventTemperatureSnapshot(
                    mapOf("channel-1" to 172.0, "channel-2" to 198.4),
                ),
            ),
            RoastEvent(
                id = "e2",
                type = RoastEventTypes.DRY_END,
                timestampMillis = 21_000L,
                elapsedMillis = 20_000L,
                temperatureSnapshot = RoastEventTemperatureSnapshot(
                    mapOf("channel-1" to 150.2, "channel-2" to 188.0),
                ),
            ),
            RoastEvent(
                id = "e3",
                type = RoastEventTypes.DROP,
                timestampMillis = 601_000L,
                elapsedMillis = 600_000L,
                temperatureSnapshot = RoastEventTemperatureSnapshot(
                    mapOf("channel-1" to 206.4, "channel-2" to 221.0),
                ),
            ),
        )

        val markers = RoastChartModelFactory.eventMarkers(events, snapshot, channels)
        assertEquals(3, markers.size)
        assertEquals("入豆 00:00 198°", markers[0].label)
        assertEquals("轉黃 00:20 150°", markers[1].label)
        assertTrue(markers[1].isTurningYellow)
        assertEquals("出豆 10:00 206°", markers[2].label)

        val placements = RoastChartModelFactory.layoutEventMarkers(
            markers = markers,
            xMaxMillis = 600_000L,
            plotLeft = 0f,
            plotRight = 400f,
            horizontalGap = 8f,
            measureWidth = { it.length * 10f },
        )
        assertEquals(3, placements.size)
        assertTrue(placements.maxOf { it.lane } >= 1)
        placements.forEach { placement ->
            assertTrue(placement.labelLeft >= 0f)
            assertTrue(placement.labelRight <= 400f)
        }
    }
}
