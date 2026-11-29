package uk.dystopiaowo.artisanmobile.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import uk.dystopiaowo.artisanmobile.R
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPage
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPageHeader
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanOptionRow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastRateOfRiseSeries
import uk.dystopiaowo.artisanmobile.roast.RoastRateOfRiseStatus
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanAction
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanActionEmphasis
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDebugValue
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanMetric
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSurface
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorConnectionUiState
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorUiState
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChart
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChartChannelDefinition
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme

enum class ArtisanAppScreen {
    HOME,
    DEVICE_MONITOR,
    ROAST_PREP,
    ROAST_WORKSPACE,
    ROAST_COMPLETE,
    HISTORY_LIST,
    HISTORY_DETAIL,
    SETTINGS,
}

@Composable
fun RoastPrepScreen(
    beanName: String,
    monitor: MonitorUiState,
    onBeanNameChanged: (String) -> Unit,
    onBack: () -> Unit,
    onDeviceMonitor: () -> Unit,
    onStart: () -> Unit,
) {
    AppPage {
        ArtisanPageHeader("烘焙準備", onBack)
        ArtisanSurface(modifier = Modifier.fillMaxWidth(), raised = true) {
            Text("這一鍋的豆子", color = ArtisanTheme.colors.textPrimary,
                style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.section))
            OutlinedTextField(
                value = beanName, onValueChange = onBeanNameChanged,
                label = { Text("豆子名稱") },
                placeholder = { Text(stringResource(R.string.ui_bean_hint)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        ArtisanSection("目前設備") {
            ArtisanStatus(monitor.connectionState.connectionLabel(), monitor.connectionState.statusKind())
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            ArtisanOptionRow(
                label = monitor.selectedDeviceName ?: "選擇烘焙設備",
                detail = "設定檔 · ${monitor.profileName}", onClick = onDeviceMonitor,
            )
        }
        ArtisanAction("開始烘焙", onStart, enabled = beanName.isNotBlank(), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun RoastWorkspaceScreen(
    session: RoastSessionSnapshot,
    chartChannels: List<RoastChartChannelDefinition>,
    rates: List<RoastRateOfRiseSeries>,
    events: List<RoastEvent>,
    connectionState: MonitorConnectionUiState,
    chargeDetectionMessage: String,
    persistenceNotice: String?,
    customEventName: String,
    onCustomEventNameChanged: (String) -> Unit,
    onBackToHome: () -> Unit,
    onCharge: () -> Unit,
    onFirstCrackStart: () -> Unit,
    onFirstCrackEnd: () -> Unit,
    onSecondCrackStart: () -> Unit,
    onCustomEvent: () -> Unit,
    onStop: () -> Unit,
    stopEnabled: Boolean = session.status == RoastSessionStatus.RUNNING,
    stopLabel: String = "出豆並結束",
) {
    var actionsExpanded by rememberSaveable { mutableStateOf(false) }
    var customEventDialogVisible by rememberSaveable { mutableStateOf(false) }
    var clockNowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    val hasCharge = events.any { it.type.id == RoastEventTypes.CHARGE.id }
    val hasFirstCrack = events.any { it.type.id == RoastEventTypes.FIRST_CRACK_START.id }
    val hasFirstCrackEnd = events.any { it.type.id == RoastEventTypes.FIRST_CRACK_END.id }
    val hasSecondCrack = events.any { it.type.id == RoastEventTypes.SECOND_CRACK_START.id }
    val hasDrop = events.any { it.type.id == RoastEventTypes.DROP.id }
    val nextAction = when {
        !hasCharge -> null
        !hasFirstCrack -> "一爆" to onFirstCrackStart
        else -> null
    }
    LaunchedEffect(session.status, session.startTimeMillis, session.endTimeMillis) {
        if (session.status == RoastSessionStatus.RUNNING && session.startTimeMillis != null) {
            while (true) {
                clockNowMillis = System.currentTimeMillis()
                delay(1_000L)
            }
        } else {
            clockNowMillis = session.endTimeMillis ?: System.currentTimeMillis()
        }
    }
    val startTimeMillis = session.startTimeMillis
    val liveDurationMillis = if (
        session.status == RoastSessionStatus.RUNNING && startTimeMillis != null
    ) {
        maxOf(session.elapsedMillis, clockNowMillis - startTimeMillis)
    } else {
        session.elapsedMillis
    }
    val displaySession = session.copy(elapsedMillis = liveDurationMillis)

    Surface(modifier = Modifier.fillMaxSize(), color = ArtisanTheme.colors.background) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(ArtisanTheme.tokens.spacing.screen)
                    .padding(bottom = 176.dp),
                verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
            ) {
                ArtisanPageHeader("烘焙工作區", onBackToHome, compact = true)
                ArtisanStatus(connectionState.connectionLabel(), connectionState.statusKind())
                persistenceNotice?.let { ArtisanStatus(it, ArtisanStatusKind.WARNING) }
                ArtisanSurface(modifier = Modifier.fillMaxWidth(), raised = true) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val vertical = maxWidth < 280.dp || LocalDensity.current.fontScale > 1.2f
                        if (vertical) {
                            Column(verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact)) {
                                WorkspaceIdentity(session)
                                WorkspaceClock(liveDurationMillis)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section)) {
                                Column(Modifier.weight(1f)) { WorkspaceIdentity(session) }
                                WorkspaceClock(liveDurationMillis)
                            }
                        }
                    }
                }
                PrimaryChannelMetrics(displaySession, chartChannels, rates)
                ArtisanStatus(
                    chargeDetectionMessage,
                    when {
                        hasCharge -> ArtisanStatusKind.CONNECTED
                        chargeDetectionMessage.startsWith("BT 通道未設定") -> ArtisanStatusKind.WARNING
                        else -> ArtisanStatusKind.INFO
                    },
                )

                RoastChart(
                    snapshot = displaySession,
                    channels = chartChannels,
                    modifier = Modifier.fillMaxWidth(),
                    title = "烘焙溫度曲線",
                    events = events,
                )

                OtherChannelAndErrorDetails(session, chartChannels)

                ArtisanSection("事件紀錄") { EventList(events) }
            }

            RoastQuickActions(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        horizontal = ArtisanTheme.tokens.spacing.screen,
                        vertical = ArtisanTheme.tokens.spacing.compact,
                    ),
                actionsExpanded = actionsExpanded,
                onToggle = { actionsExpanded = !actionsExpanded },
                showFirstCrackEnd = hasFirstCrack && !hasFirstCrackEnd && !hasDrop,
                showSecondCrack = hasFirstCrackEnd && !hasSecondCrack && !hasDrop,
                showManualCharge = !hasCharge,
                nextAction = nextAction?.let { (label, onClick) ->
                    label to {
                        actionsExpanded = false
                        onClick()
                    }
                },
                onFirstCrackEnd = {
                    actionsExpanded = false
                    onFirstCrackEnd()
                },
                onCharge = {
                    actionsExpanded = false
                    onCharge()
                },
                onSecondCrackStart = {
                    actionsExpanded = false
                    onSecondCrackStart()
                },
                onCustomEvent = {
                    actionsExpanded = false
                    customEventDialogVisible = true
                },
                stopLabel = stopLabel,
                stopEnabled = stopEnabled,
                onStop = {
                    actionsExpanded = false
                    onStop()
                },
            )
        }
    }

    if (customEventDialogVisible) {
        AlertDialog(
            onDismissRequest = { customEventDialogVisible = false },
            title = { Text("新增事件") },
            text = {
                OutlinedTextField(
                    value = customEventName,
                    onValueChange = onCustomEventNameChanged,
                    label = { Text("事件名稱") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCustomEvent()
                        customEventDialogVisible = false
                    },
                    enabled = customEventName.isNotBlank(),
                ) { Text("加入") }
            },
            dismissButton = {
                TextButton(onClick = { customEventDialogVisible = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun WorkspaceIdentity(session: RoastSessionSnapshot) {
    Text(session.beanName.orEmpty(), style = MaterialTheme.typography.titleMedium,
        color = ArtisanTheme.colors.textPrimary)
    Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
    ArtisanStatus(session.status.roastLabel(),
        if (session.status == RoastSessionStatus.RUNNING) ArtisanStatusKind.CONNECTED else ArtisanStatusKind.WARNING)
}

@Composable
private fun WorkspaceClock(elapsedMillis: Long) {
    Column {
        Text("經過時間", style = MaterialTheme.typography.labelMedium, color = ArtisanTheme.colors.textSecondary)
        Text(elapsedLabel(elapsedMillis), color = ArtisanTheme.colors.accent,
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace))
    }
}
@Composable
private fun RoastQuickActions(
    modifier: Modifier,
    actionsExpanded: Boolean,
    onToggle: () -> Unit,
    showFirstCrackEnd: Boolean,
    showSecondCrack: Boolean,
    showManualCharge: Boolean,
    nextAction: Pair<String, () -> Unit>?,
    onCharge: () -> Unit,
    onFirstCrackEnd: () -> Unit,
    onSecondCrackStart: () -> Unit,
    onCustomEvent: () -> Unit,
    stopLabel: String,
    stopEnabled: Boolean,
    onStop: () -> Unit,
) {
    val moreActionsLabel = stringResource(R.string.ui_more_actions)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ArtisanTheme.colors.surfaceRaised,
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
        ) {
            nextAction?.let { (label, onClick) ->
                Button(
                    onClick = onClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArtisanTheme.colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) { Text(label) }
            } ?: Spacer(modifier = Modifier.weight(1f))

            androidx.compose.material3.OutlinedButton(
                onClick = onStop,
                enabled = stopEnabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = stopLabel },
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stopLabel)
            }

            Box {
                IconButton(
                    onClick = onToggle,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = moreActionsLabel },
                ) {
                    Text("⋮", color = ArtisanTheme.colors.textPrimary)
                }

                DropdownMenu(
                    expanded = actionsExpanded,
                    onDismissRequest = onToggle,
                ) {
                    if (showManualCharge) {
                        DropdownMenuItem(
                            text = { Text("手動補記投豆") },
                            onClick = onCharge,
                        )
                    }
                    if (showFirstCrackEnd) {
                        DropdownMenuItem(
                            text = { Text("一爆結束") },
                            onClick = onFirstCrackEnd,
                        )
                    }
                    if (showSecondCrack) {
                        DropdownMenuItem(
                            text = { Text("二爆開始") },
                            onClick = onSecondCrackStart,
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("其他事件") },
                        onClick = onCustomEvent,
                    )
                }
            }
        }
    }
}

@Composable
internal fun RoastSummary(session: RoastPersistedSession) {
    ArtisanSurface(modifier = Modifier.fillMaxWidth(), raised = true) {
        ArtisanStatus("已完成", ArtisanStatusKind.CONNECTED)
        Spacer(Modifier.height(ArtisanTheme.tokens.spacing.section))
        Text(session.beanName, style = MaterialTheme.typography.headlineMedium,
            color = ArtisanTheme.colors.textPrimary)
        Text(formatDateTime(requireNotNull(session.snapshot.startTimeMillis)),
            style = MaterialTheme.typography.bodySmall, color = ArtisanTheme.colors.textSecondary)
        Spacer(Modifier.height(ArtisanTheme.tokens.spacing.section))
        Text(stringResource(R.string.ui_duration), style = MaterialTheme.typography.labelMedium,
            color = ArtisanTheme.colors.textSecondary)
        Text(elapsedLabel(session.snapshot.elapsedMillis), color = ArtisanTheme.colors.accent,
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace))
        Text(stringResource(R.string.ui_event_count, session.events.size),
            style = MaterialTheme.typography.bodySmall, color = ArtisanTheme.colors.textSecondary)
    }
}

@Composable
internal fun ExportActions(
    onSaveLocal: () -> Unit,
    onSaveDrive: () -> Unit,
    onShare: () -> Unit,
    notice: String?,
    hasSamples: Boolean,
) {
    ArtisanSection("匯出與分享") {
        if (!hasSamples) {
            ArtisanStatus(stringResource(R.string.ui_export_no_samples), ArtisanStatusKind.INFO)
        }
        ArtisanAction("保存 .alog 到本機", onSaveLocal, modifier = Modifier.fillMaxWidth(), enabled = hasSamples)
        Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
        ArtisanOptionRow(stringResource(R.string.ui_export_folder), onSaveDrive,
            detail = stringResource(R.string.ui_export_folder_detail), enabled = hasSamples)
        ArtisanOptionRow("分享 .alog", onShare, enabled = hasSamples)
        notice?.let { ArtisanStatus(it, ArtisanStatusKind.INFO) }
    }
}

@Composable
fun HistoryListScreen(
    sessions: List<RoastPersistedSession>,
    loading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpen: (String) -> Unit,
) {
    AppPage {
        ArtisanPageHeader("烘焙紀錄", onBack, actionLabel = "重新整理", onAction = onReload)
        when {
            loading -> ArtisanStatus("正在載入…", ArtisanStatusKind.INFO)
            errorMessage != null -> ArtisanStatus(errorMessage, ArtisanStatusKind.ERROR)
            sessions.isEmpty() -> ArtisanSurface(modifier = Modifier.fillMaxWidth()) {
                Text("第一鍋，從今天開始。", style = MaterialTheme.typography.titleLarge,
                    color = ArtisanTheme.colors.textPrimary)
                Spacer(Modifier.height(ArtisanTheme.tokens.spacing.section))
                Text("完成烘焙後，紀錄會出現在這裡。", color = ArtisanTheme.colors.textSecondary)
                TextButton(onClick = onBack) { Text("回到工作室") }
            }
            else -> sessions.forEach { session ->
                ArtisanSurface(modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(session.sessionId) }) {
                    Text(formatDateTime(requireNotNull(session.snapshot.startTimeMillis)),
                        color = ArtisanTheme.colors.textSecondary, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(session.beanName, Modifier.weight(1f), color = ArtisanTheme.colors.textPrimary,
                            style = MaterialTheme.typography.titleLarge)
                        Text("→", color = ArtisanTheme.colors.accent, style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.height(ArtisanTheme.tokens.spacing.section))
                    HorizontalDivider(color = ArtisanTheme.colors.border)
                    Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    Text("${elapsedLabel(session.snapshot.elapsedMillis)} · ${session.events.size} 個事件",
                        color = ArtisanTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun HistoryDetailScreen(
    session: RoastPersistedSession,
    chartChannels: List<RoastChartChannelDefinition>,
    rates: List<RoastRateOfRiseSeries>,
    exportNotice: String?,
    onBack: () -> Unit,
    onSaveLocal: () -> Unit,
    onSaveDrive: () -> Unit,
    onShare: () -> Unit,
) {
    AppPage {
        ArtisanPageHeader("烘焙回顧", onBack, backLabel = "返回歷史清單")
        RoastSummary(session)
        RoastChart(
            session.snapshot,
            chartChannels,
            Modifier.fillMaxWidth(),
            title = "歷史溫度曲線",
            events = session.events,
        )
        PrimaryChannelMetrics(session.snapshot, chartChannels, rates)
        OtherChannelAndErrorDetails(session.snapshot, chartChannels)
        ArtisanSection("烘焙事件") { EventList(session.events) }
        ExportActions(onSaveLocal, onSaveDrive, onShare, exportNotice, session.snapshot.samples.isNotEmpty())
        SessionDetailSection(session)
    }
}

@Composable
private fun PrimaryChannelMetrics(
    session: RoastSessionSnapshot,
    chartChannels: List<RoastChartChannelDefinition>,
    rates: List<RoastRateOfRiseSeries>,
) {
    ArtisanSection("溫度") {
        val latest = session.latestSample
        if (chartChannels.isEmpty()) {
            ArtisanStatus("尚未設定溫度通道", ArtisanStatusKind.WARNING)
        } else {
            val metrics = chartChannels.take(2).map { channel ->
                val reading = latest?.readings?.firstOrNull { it.channelId == channel.channelId }
                val rate = rates.firstOrNull { it.channelId == channel.channelId }
                MetricCardData(
                    label = channel.label,
                    value = reading?.value?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    unit = reading?.unit ?: channel.unit,
                    detail = reading?.error,
                    trend = rate?.let(::rateOfRiseLabel),
                    trendColor = when (rate?.latest?.status) {
                        RoastRateOfRiseStatus.WARM_UP -> ArtisanTheme.colors.warning
                        else -> ArtisanTheme.colors.textSecondary
                    },
                )
            }
            AdaptiveMetricCards(metrics)
        }
    }
}

private data class MetricCardData(
    val label: String,
    val value: String,
    val unit: String?,
    val detail: String?,
    val trend: String?,
    val trendColor: Color,
)

@Composable
private fun AdaptiveMetricCards(metrics: List<MetricCardData>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact)) {
        metrics.forEach { metric -> PrimaryMetricCard(metric, Modifier.weight(1f)) }
    }
}

@Composable
private fun PrimaryMetricCard(metric: MetricCardData, modifier: Modifier = Modifier) {
    ArtisanSurface(modifier = modifier, raised = true) {
        Text(metric.label, color = ArtisanTheme.colors.textSecondary,
            style = MaterialTheme.typography.labelLarge)
        metric.unit?.let { Text(it, color = ArtisanTheme.colors.textSecondary,
            style = MaterialTheme.typography.labelSmall) }
        Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val fittedSize = minOf(32f, maxWidth.value / (metric.value.length.coerceAtLeast(4) * 0.65f * scale))
            Text(metric.value, maxLines = 1,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    fontSize = androidx.compose.ui.unit.TextUnit(fittedSize, androidx.compose.ui.unit.TextUnitType.Sp)),
                color = ArtisanTheme.colors.textPrimary)
        }
        metric.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = ArtisanTheme.colors.textSecondary) }
        metric.trend?.let {
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            Text(it, style = MaterialTheme.typography.bodySmall, color = metric.trendColor)
        }
    }
}

@Composable
private fun OtherChannelAndErrorDetails(
    session: RoastSessionSnapshot,
    chartChannels: List<RoastChartChannelDefinition>,
) {
    val primaryIds = chartChannels.map { it.channelId }.toSet()
    val latest = session.latestSample
    val others = latest?.readings?.filterNot { it.channelId in primaryIds }.orEmpty()
    val errors = latest?.readings?.filter { it.error != null }.orEmpty()
    if (others.isEmpty() && errors.isEmpty()) return

    ArtisanSection("其他通道與錯誤") {
        others.forEach { reading ->
            ArtisanDebugValue(
                reading.channelId,
                "${reading.value?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}${reading.unit?.let { " $it" }.orEmpty()} · 原始值 ${reading.rawValue ?: "—"}",
            )
        }
        errors.forEach { reading ->
            ArtisanStatus(reading.channelId, ArtisanStatusKind.ERROR, reading.error)
        }
    }
}

private fun rateOfRiseLabel(series: RoastRateOfRiseSeries): String {
    val latest = series.latest ?: return "RoR 尚無資料"
    return when (latest.status) {
        RoastRateOfRiseStatus.AVAILABLE ->
            "RoR ${String.format(Locale.US, "%.1f", latest.rateCelsiusPerMinute)} °C/min"
        RoastRateOfRiseStatus.WARM_UP -> "RoR 資料不足"
        RoastRateOfRiseStatus.UNAVAILABLE -> "RoR 不可用"
    }
}

@Composable
internal fun EventList(events: List<RoastEvent>) {
    if (events.isEmpty()) {
        ArtisanStatus("尚無事件", ArtisanStatusKind.INFO)
        return
    }
    events.forEach { event ->
        Column(Modifier.fillMaxWidth().padding(vertical = ArtisanTheme.tokens.spacing.compact)) {
            Text(elapsedLabel(event.elapsedMillis), color = ArtisanTheme.colors.accent,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace))
            Text(event.displayLabel(), color = ArtisanTheme.colors.textPrimary,
                style = MaterialTheme.typography.titleMedium)
            event.note?.takeIf { it != event.displayLabel() }?.let {
                Text(it, color = ArtisanTheme.colors.textSecondary)
            }
            event.temperatureSnapshot?.values?.toSortedMap()?.forEach { (channel, value) ->
                ArtisanDebugValue(channel, String.format(Locale.US, "%.1f °C", value))
            }
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            HorizontalDivider(color = ArtisanTheme.colors.border)
        }
    }
}

@Composable
internal fun SessionDetailSection(session: RoastPersistedSession) {
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    ArtisanSection("詳細資料") {
        ArtisanOptionRow(
            label = if (detailsExpanded) "收合技術詳細資料" else "顯示技術詳細資料",
            onClick = { detailsExpanded = !detailsExpanded },
            trailing = if (detailsExpanded) "−" else "+",
        )
        if (detailsExpanded) {
            ArtisanDebugValue("紀錄 ID", session.sessionId)
            ArtisanDebugValue("豆子", session.beanName)
            ArtisanDebugValue("設備", session.device.name ?: "—")
            ArtisanDebugValue("位址", session.device.address ?: "—")
            ArtisanDebugValue("設定檔", requireNotNull(session.snapshot.profile).profileId)
            ArtisanDebugValue("版本", requireNotNull(session.snapshot.profile).profileVersion)
            ArtisanDebugValue("設定檔 JSON", session.profileSnapshotJson)
            session.channels.sortedBy { it.ordinal }.forEach { channel ->
                ArtisanDebugValue(
                    channel.channelId,
                    "${channel.semanticRole} · ${channel.unit ?: "—"}${if (channel.primary) " · 主要" else ""}",
                )
            }
            ArtisanDebugValue("資料筆數", session.snapshot.samples.size.toString())
            ArtisanDebugValue("事件數", session.events.size.toString())
            session.snapshot.latestSample?.readings?.forEach { reading ->
                ArtisanDebugValue("原始值 ${reading.channelId}", reading.rawValue?.toString() ?: "—")
            }
        }
    }
}

@Composable
private fun AppPage(content: @Composable () -> Unit) {
    ArtisanPage { content() }
}

fun chartDefinitions(session: RoastPersistedSession): List<RoastChartChannelDefinition> {
    val preferred = session.channels.filter {
        it.semanticRole == RoastChannelSemanticRole.BT || it.semanticRole == RoastChannelSemanticRole.ET || it.primary
    }
    val selected = (preferred.ifEmpty { session.channels }).distinctBy { it.channelId }.take(2)
    return selected.mapIndexed { index, channel ->
        val role = channel.semanticRole
        RoastChartChannelDefinition(
            channelId = channel.channelId,
            label = when (role) {
                RoastChannelSemanticRole.BT -> "豆溫（BT）"
                RoastChannelSemanticRole.ET -> "爐溫（ET）"
                RoastChannelSemanticRole.OTHER -> when (index) {
                    0 -> "溫度 A"
                    1 -> "溫度 B"
                    else -> "其他溫度"
                }
            },
            unit = channel.unit,
            semanticRole = role,
        )
    }
}

private fun RoastEvent.displayLabel(): String = when (type.id) {
    RoastEventTypes.DRY_END.id -> "脫水結束"
    else -> type.displayName
}

private fun RoastSessionStatus.homeLabel(): String = when (this) {
    RoastSessionStatus.IDLE -> "目前沒有進行中的烘焙"
    RoastSessionStatus.RUNNING -> "烘焙進行中"
    RoastSessionStatus.STOPPED -> "上一鍋已完成"
}

private fun RoastSessionStatus.roastLabel(): String = when (this) {
    RoastSessionStatus.IDLE -> "尚未開始"
    RoastSessionStatus.RUNNING -> "烘焙進行中"
    RoastSessionStatus.STOPPED -> "已完成"
}

private fun RoastSessionStatus.statusKind(): ArtisanStatusKind = when (this) {
    RoastSessionStatus.IDLE -> ArtisanStatusKind.INFO
    RoastSessionStatus.RUNNING -> ArtisanStatusKind.CONNECTED
    RoastSessionStatus.STOPPED -> ArtisanStatusKind.DISCONNECTED
}

private fun MonitorConnectionUiState.connectionLabel(): String = when (this) {
    MonitorConnectionUiState.CONNECTED -> "已連線"
    MonitorConnectionUiState.CONNECTING -> "連線中"
    MonitorConnectionUiState.ERROR -> "連線錯誤"
    MonitorConnectionUiState.DISCONNECTED -> "未連線"
}

private fun MonitorConnectionUiState.statusKind(): ArtisanStatusKind = when (this) {
    MonitorConnectionUiState.CONNECTED -> ArtisanStatusKind.CONNECTED
    MonitorConnectionUiState.CONNECTING -> ArtisanStatusKind.WARNING
    MonitorConnectionUiState.ERROR -> ArtisanStatusKind.ERROR
    MonitorConnectionUiState.DISCONNECTED -> ArtisanStatusKind.DISCONNECTED
}

private fun elapsedLabel(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis.coerceAtLeast(0) / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatDateTime(timeMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.TAIWAN).format(Date(timeMillis))
