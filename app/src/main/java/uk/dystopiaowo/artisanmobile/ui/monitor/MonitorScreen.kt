package uk.dystopiaowo.artisanmobile.ui.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanAction
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanActionEmphasis
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDebugValue
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDeviceRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanMetric
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSurface
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeMode
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChart
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChartChannelDefinition

enum class MonitorConnectionUiState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class MonitorChannelUiState(
    val label: String,
    val rawValue: String = "—",
    val value: String = "—",
    val unit: String? = null,
    val trend: String? = null,
    val error: String? = null,
)

data class MonitorDebugUiState(
    val mac: String = "—",
    val lastTxHex: String = "—",
    val lastRxHex: String = "—",
    val responseTime: String = "—",
    val crc: String = "—",
    val lastError: String = "—",
)

data class MonitorUiState(
    val profileName: String,
    val selectedDeviceName: String? = null,
    val selectedDeviceAddress: String? = null,
    val connectionState: MonitorConnectionUiState = MonitorConnectionUiState.DISCONNECTED,
    val connectionDetail: String? = null,
    val lastUpdate: String = "尚未收到資料",
    val channels: List<MonitorChannelUiState> = emptyList(),
    val pairedDevices: List<BluetoothDeviceInfo> = emptyList(),
    val permissionMessage: String = "",
    val canRequestBluetoothPermission: Boolean = false,
    val notice: String = "",
    val debugExpanded: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

@Composable
fun MonitorScreen(
    state: MonitorUiState,
    onConnect: (BluetoothDeviceInfo) -> Unit,
    onDisconnect: (BluetoothDeviceInfo) -> Unit,
    onReconnect: (BluetoothDeviceInfo) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRefreshDevices: () -> Unit,
    onChannelMapping: () -> Unit,
    onDebugToggle: () -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onProfileManagement: () -> Unit,
    roastSession: RoastSessionSnapshot,
    roastChartChannels: List<RoastChartChannelDefinition>,
    onStartRoastSession: () -> Unit,
    onStopRoastSession: () -> Unit,
    debug: MonitorDebugUiState,
) {
    val colors = ArtisanTheme.colors
    val selectedDevice = state.pairedDevices.firstOrNull { it.address == state.selectedDeviceAddress }
    val connectionKind = when (state.connectionState) {
        MonitorConnectionUiState.CONNECTED -> ArtisanStatusKind.CONNECTED
        MonitorConnectionUiState.ERROR -> ArtisanStatusKind.ERROR
        MonitorConnectionUiState.CONNECTING -> ArtisanStatusKind.WARNING
        MonitorConnectionUiState.DISCONNECTED -> ArtisanStatusKind.DISCONNECTED
    }
    val connectionLabel = when (state.connectionState) {
        MonitorConnectionUiState.CONNECTED -> "已連線"
        MonitorConnectionUiState.CONNECTING -> "連線中"
        MonitorConnectionUiState.ERROR -> "連線錯誤"
        MonitorConnectionUiState.DISCONNECTED -> "未連線"
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(ArtisanTheme.tokens.spacing.screen),
            verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
        ) {
            ArtisanSection(
                title = "監控",
            ) {
                ArtisanStatus(
                    label = connectionLabel,
                    kind = connectionKind,
                    detail = state.selectedDeviceName ?: "尚未選擇裝置",
                )
                state.connectionDetail?.let {
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    Text(
                        text = it,
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                Text(
                    text = "最後更新：${state.lastUpdate}",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                ArtisanAction(
                    label = "管理裝置設定檔",
                    onClick = onProfileManagement,
                    emphasis = ArtisanActionEmphasis.SECONDARY,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
            ) {
                state.channels.take(2).forEach { channel ->
                    ArtisanMetric(
                        label = channel.label,
                        value = channel.value,
                        unit = channel.unit,
                        detail = "原始值：${channel.rawValue}",
                        trend = channel.trend,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            ArtisanSection(
                title = "烘焙紀錄",
            ) {
                val sessionKind = when (roastSession.status) {
                    RoastSessionStatus.IDLE -> ArtisanStatusKind.INFO
                    RoastSessionStatus.RUNNING -> ArtisanStatusKind.CONNECTED
                    RoastSessionStatus.STOPPED -> ArtisanStatusKind.DISCONNECTED
                }
                val sessionLabel = when (roastSession.status) {
                    RoastSessionStatus.IDLE -> "尚未開始"
                    RoastSessionStatus.RUNNING -> "進行中"
                    RoastSessionStatus.STOPPED -> "已停止"
                }
                ArtisanStatus(
                    label = sessionLabel,
                    kind = sessionKind,
                    detail = roastSession.profile?.let { profile ->
                        "設定檔：${profile.profileId} · v${profile.profileVersion}"
                    },
                )
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                Text(
                    text = roastSession.latestSample?.let { latest ->
                        "最新資料：${latest.readings.size} 個通道 · 經過 ${elapsedLabel(latest.elapsedMillis)}"
                    } ?: "尚未收到資料",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                Text(
                    text = "已接收 ${roastSession.samples.size} 筆資料",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
                ) {
                    ArtisanAction(
                        label = "開始紀錄",
                        onClick = onStartRoastSession,
                        enabled = roastSession.status == RoastSessionStatus.IDLE,
                        modifier = Modifier.weight(1f),
                    )
                    ArtisanAction(
                        label = "停止紀錄",
                        onClick = onStopRoastSession,
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        enabled = roastSession.status == RoastSessionStatus.RUNNING,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (roastSession.status == RoastSessionStatus.RUNNING || roastSession.samples.isNotEmpty()) {
                RoastChart(
                    snapshot = roastSession,
                    channels = roastChartChannels,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.channels.filter { it.error != null }.forEach { channel ->
                ArtisanStatus(
                    label = "${channel.label} 讀取錯誤",
                    kind = ArtisanStatusKind.ERROR,
                    detail = channel.error,
                )
            }

            ArtisanSection(
                title = "連線操作",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
                ) {
                    ArtisanAction(
                        label = "連線",
                        onClick = { selectedDevice?.let(onConnect) },
                        enabled = selectedDevice != null && state.connectionState != MonitorConnectionUiState.CONNECTING,
                        modifier = Modifier.weight(1f),
                    )
                    ArtisanAction(
                        label = "中斷",
                        onClick = { selectedDevice?.let(onDisconnect) },
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        enabled = selectedDevice != null && state.connectionState != MonitorConnectionUiState.DISCONNECTED,
                        modifier = Modifier.weight(1f),
                    )
                    ArtisanAction(
                        label = "重新連線",
                        onClick = { selectedDevice?.let(onReconnect) },
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        enabled = selectedDevice != null,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (state.notice.isNotBlank()) {
                ArtisanStatus(
                    label = state.notice,
                    kind = ArtisanStatusKind.INFO,
                )
            }

            ArtisanSection(
                title = "裝置",
            ) {
                if (state.pairedDevices.isEmpty()) {
                    ArtisanStatus(
                        label = "目前沒有可用的已配對設備",
                        kind = ArtisanStatusKind.INFO,
                    )
                } else {
                    state.pairedDevices.forEach { device ->
                        ArtisanDeviceRow(
                            name = device.name,
                            address = device.address,
                            status = if (device.name == state.selectedDeviceName) "目前選取" else "可選擇",
                            onConnect = { onConnect(device) },
                            onDisconnect = { onDisconnect(device) },
                            onReconnect = { onReconnect(device) },
                            connectLabel = "連線",
                            disconnectLabel = "中斷",
                            reconnectLabel = "重新連線",
                        )
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.section))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
                ) {
                    if (state.canRequestBluetoothPermission) {
                        ArtisanAction(
                            label = "授予 Bluetooth 權限",
                            onClick = onRequestBluetoothPermission,
                            emphasis = ArtisanActionEmphasis.SECONDARY,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ArtisanAction(
                        label = "重新整理裝置",
                        onClick = onRefreshDevices,
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (state.permissionMessage.isNotBlank()) {
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    ArtisanStatus(
                        label = state.permissionMessage,
                        kind = ArtisanStatusKind.WARNING,
                    )
                }
            }

            ArtisanSection(
                title = "通道對應",
            ) {
                ArtisanAction(
                    label = "開啟通道對應設定",
                    onClick = onChannelMapping,
                    emphasis = ArtisanActionEmphasis.SECONDARY,
                )
            }

            ArtisanSection(title = "診斷資訊") {
                ArtisanAction(
                    label = if (state.debugExpanded) "收合診斷資訊" else "顯示診斷資訊",
                    onClick = onDebugToggle,
                    emphasis = ArtisanActionEmphasis.SECONDARY,
                )
                if (state.debugExpanded) {
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    ArtisanSurface {
                        ArtisanDebugValue("MAC", debug.mac)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanDebugValue("最後 TX HEX", debug.lastTxHex)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanDebugValue("最後 RX HEX", debug.lastRxHex)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanDebugValue("回應時間", debug.responseTime)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanDebugValue("CRC", debug.crc)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanDebugValue("錯誤", debug.lastError)
                    }
                }
            }

            ArtisanSection(title = "主題") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
                ) {
                    ThemeMode.entries.forEach { candidate ->
                        ArtisanAction(
                            label = candidate.displayName(),
                            onClick = { onThemeModeSelected(candidate) },
                            emphasis = if (candidate == state.themeMode) {
                                ArtisanActionEmphasis.PRIMARY
                            } else {
                                ArtisanActionEmphasis.SECONDARY
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private fun ThemeMode.displayName(): String = when (this) {
    ThemeMode.SYSTEM -> "跟隨系統"
    ThemeMode.LIGHT -> "淺色"
    ThemeMode.DARK -> "深色"
}

private fun elapsedLabel(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
