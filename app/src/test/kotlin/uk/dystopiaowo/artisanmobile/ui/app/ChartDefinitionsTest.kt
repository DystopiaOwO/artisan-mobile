package uk.dystopiaowo.artisanmobile.ui.app

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.dystopiaowo.artisanmobile.profile.BuiltInDeviceProfiles
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastDeviceSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSessionChannelSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus

class ChartDefinitionsTest {
    @Test
    fun allOtherSnapshotKeepsOtherLabelsInsteadOfTheNewOlomoDefault() {
        val definitions = chartDefinitions(session(RoastChannelSemanticRole.OTHER, RoastChannelSemanticRole.OTHER))

        assertEquals(
            listOf(RoastChannelSemanticRole.OTHER, RoastChannelSemanticRole.OTHER),
            definitions.map { it.semanticRole },
        )
        assertEquals(listOf("溫度 A", "溫度 B"), definitions.map { it.label })
    }

    @Test
    fun snapshotWithTemperatureRolesKeepsThoseRoles() {
        val definitions = chartDefinitions(session(RoastChannelSemanticRole.BT, RoastChannelSemanticRole.ET))

        assertEquals(
            listOf(RoastChannelSemanticRole.BT, RoastChannelSemanticRole.ET),
            definitions.map { it.semanticRole },
        )
        assertEquals(listOf("豆溫（BT）", "爐溫（ET）"), definitions.map { it.label })
    }

    private fun session(
        channelOne: RoastChannelSemanticRole,
        channelTwo: RoastChannelSemanticRole,
    ) = RoastPersistedSession(
        sessionId = "old-session",
        beanName = "測試",
        snapshot = RoastSessionSnapshot(
            status = RoastSessionStatus.STOPPED,
            profile = RoastProfileMetadata(BuiltInDeviceProfiles.OLOMO_PROFILE_ID, "1"),
            startTimeMillis = 1L,
            endTimeMillis = 2L,
            sessionId = "old-session",
            beanName = "測試",
        ),
        device = RoastDeviceSnapshot(name = null, address = null),
        profileSnapshotJson = "{}",
        channels = listOf(
            RoastSessionChannelSnapshot("channel-1", "°C", channelOne, primary = true, ordinal = 0),
            RoastSessionChannelSnapshot("channel-2", "°C", channelTwo, primary = true, ordinal = 1),
        ),
    )
}
