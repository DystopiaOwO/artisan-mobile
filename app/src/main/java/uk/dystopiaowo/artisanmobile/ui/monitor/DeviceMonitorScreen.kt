package uk.dystopiaowo.artisanmobile.ui.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanAction
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanActionEmphasis
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDebugValue
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDeviceRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSurface
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPage
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPageHeader
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanOptionRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanChoices

data class DeviceChannelMappingUiState(
    val channelId: String,
    val label: String,
    val role: RoastChannelSemanticRole,
)

/** Device-only surface: no roast start/stop, chart, events, export or share. */
@Composable
fun DeviceMonitorScreen(
    state: MonitorUiState,
    debug: MonitorDebugUiState,
    mappings: List<DeviceChannelMappingUiState>,
    onBack: () -> Unit,
    onConnect: (BluetoothDeviceInfo) -> Unit,
    onDisconnect: (BluetoothDeviceInfo) -> Unit,
    onReconnect: (BluetoothDeviceInfo) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRefreshDevices: () -> Unit,
    onProfileManagement: () -> Unit,
    onRoleSelected: (String, RoastChannelSemanticRole) -> Unit,
    onDebugToggle: () -> Unit,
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

    ArtisanPage {
            ArtisanPageHeader("設備監控", onBack)
            ArtisanSurface(modifier = Modifier.fillMaxWidth(), raised = true) {
                ArtisanStatus(connectionLabel, connectionKind)
                Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
                Text(state.selectedDeviceName ?: "尚未選擇裝置",
                    color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                Text("設定檔 · ${state.profileName}", color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall)
                state.connectionDetail?.let {
                    Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                Text("最後更新 · ${state.lastUpdate}", color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall)
            }
            ArtisanOptionRow("設定檔與顯示設定", onProfileManagement)
            ArtisanSection("裝置") {
                if (state.permissionMessage.isNotBlank()) {
                    ArtisanStatus(state.permissionMessage, ArtisanStatusKind.WARNING)
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                }
                if (state.canRequestBluetoothPermission) {
                    ArtisanAction(
                        "授予 Bluetooth 權限",
                        onRequestBluetoothPermission,
                        modifier = Modifier.fillMaxWidth(),
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                    )
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                }
                if (state.pairedDevices.isEmpty()) {
                    ArtisanStatus("目前沒有可用的已配對設備", ArtisanStatusKind.INFO)
                } else {
                    state.pairedDevices.forEach { device ->
                        ArtisanDeviceRow(
                            name = device.name,
                            address = device.address,
                            status = if (device.address == state.selectedDeviceAddress) "目前選取" else "可選擇",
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
                ArtisanOptionRow("重新整理裝置", onRefreshDevices)
            }

            if (selectedDevice != null) ArtisanSection("連線操作") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
                ) {
                    ArtisanAction(
                        "連線",
                        { selectedDevice?.let(onConnect) },
                        modifier = Modifier.weight(1f),
                        enabled = state.connectionState != MonitorConnectionUiState.CONNECTING,
                    )
                    ArtisanAction(
                        "中斷",
                        { selectedDevice?.let(onDisconnect) },
                        modifier = Modifier.weight(1f),
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        enabled = state.connectionState != MonitorConnectionUiState.DISCONNECTED,
                    )
                    ArtisanAction(
                        "重新連線",
                        { selectedDevice?.let(onReconnect) },
                        modifier = Modifier.weight(1f),
                        emphasis = ArtisanActionEmphasis.SECONDARY,
                        enabled = true,
                    )
                }
            }

            if (state.notice.isNotBlank()) {
                ArtisanStatus(state.notice, ArtisanStatusKind.INFO)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
            ) {
                state.channels.take(2).forEach { channel ->
                    DeviceMetricCard(channel, Modifier.weight(1f))
                }
            }
            state.channels.drop(2).forEach { channel ->
                DeviceMetricCard(channel, Modifier.fillMaxWidth())
            }
            state.channels.filter { it.error != null }.forEach { channel ->
                ArtisanStatus("${channel.label} 讀取錯誤", ArtisanStatusKind.ERROR, channel.error)
            }

            ArtisanSection(
                title = "通道對應",
            ) {
                mappings.forEach { mapping ->
                    ArtisanSurface(modifier = Modifier.fillMaxWidth()) {
                        Text(mapping.label, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(mapping.channelId, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                        ArtisanChoices(
                            RoastChannelSemanticRole.entries.map { it.displayName() },
                            RoastChannelSemanticRole.entries.indexOf(mapping.role),
                        ) { onRoleSelected(mapping.channelId, RoastChannelSemanticRole.entries[it]) }
                    }
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                }
            }

            ArtisanSection("診斷資訊") {
                ArtisanOptionRow(
                    if (state.debugExpanded) "收合診斷資訊" else "顯示診斷資訊", onDebugToggle,
                    trailing = if (state.debugExpanded) "−" else "+",
                )
                if (state.debugExpanded) {
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    ArtisanSurface {
                        ArtisanDebugValue("MAC", debug.mac)
                        ArtisanDebugValue("最後 TX HEX", debug.lastTxHex)
                        ArtisanDebugValue("最後 RX HEX", debug.lastRxHex)
                        ArtisanDebugValue("回應時間", debug.responseTime)
                        ArtisanDebugValue("CRC", debug.crc)
                        ArtisanDebugValue("錯誤", debug.lastError)
                    }
                }
            }
    }
}

private fun RoastChannelSemanticRole.displayName(): String = when (this) {
    RoastChannelSemanticRole.ET -> "爐溫（ET）"
    RoastChannelSemanticRole.BT -> "豆溫（BT）"
    RoastChannelSemanticRole.OTHER -> "其他"
}

@Composable
private fun DeviceMetricCard(channel: MonitorChannelUiState, modifier: Modifier = Modifier) {
    ArtisanSurface(modifier = modifier, raised = true) {
        Text(channel.label, color = ArtisanTheme.colors.textSecondary,
            style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val displayLength = channel.value.length + channel.unit.orEmpty().length + 1
            val fittedSize = minOf(32f, maxWidth.value / (displayLength.coerceAtLeast(4) * 0.65f * scale))
            Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                Text(channel.value, maxLines = 1,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = androidx.compose.ui.unit.TextUnit(
                            fittedSize,
                            androidx.compose.ui.unit.TextUnitType.Sp,
                        ),
                    ),
                    color = ArtisanTheme.colors.textPrimary)
                channel.unit?.let { unit ->
                    Text(" $unit", color = ArtisanTheme.colors.textSecondary,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("原始值：${channel.rawValue}", color = ArtisanTheme.colors.textSecondary,
            style = MaterialTheme.typography.bodySmall)
    }
}
