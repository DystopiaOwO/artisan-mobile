package uk.dystopiaowo.artisanmobile.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPage
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPageHeader
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChart
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChartChannelDefinition

@Composable
fun RoastCompleteScreen(
    session: RoastPersistedSession,
    chartChannels: List<RoastChartChannelDefinition>,
    exportNotice: String?,
    onBackHome: () -> Unit,
    onSaveLocal: () -> Unit,
    onSaveDrive: () -> Unit,
    onShare: () -> Unit,
) {
    ArtisanPage {
        ArtisanPageHeader("本次烘焙成果", onBackHome)
        RoastSummary(session)
        RoastChart(
            session.snapshot,
            chartChannels,
            Modifier.fillMaxWidth(),
            title = "完成曲線",
            events = session.events,
        )
        ArtisanSection("烘焙事件") { EventList(session.events) }
        if (session.snapshot.status == RoastSessionStatus.STOPPED) {
            ExportActions(onSaveLocal, onSaveDrive, onShare, exportNotice, session.snapshot.samples.isNotEmpty())
        }
        SessionDetailSection(session)
    }
}
