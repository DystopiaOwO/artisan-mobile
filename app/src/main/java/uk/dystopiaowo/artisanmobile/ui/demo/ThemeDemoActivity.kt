package uk.dystopiaowo.artisanmobile.ui.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeMode
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeModeController
import uk.dystopiaowo.artisanmobile.ui.theme.SharedPreferencesThemeModeStore
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanAction
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanActionEmphasis
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDebugValue
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanDeviceRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanMetric
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanProfileRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSurface

class ThemeDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val themeController = ThemeModeController(SharedPreferencesThemeModeStore(this))
        setContent {
            var selectedMode by remember { mutableStateOf(themeController.currentMode()) }
            ArtisanTheme(mode = selectedMode) {
                ThemeDemoScreen(
                    mode = selectedMode,
                    onModeSelected = { mode ->
                        themeController.setMode(mode)
                        selectedMode = mode
                    },
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ThemeDemoScreen(
    mode: ThemeMode,
    onModeSelected: (ThemeMode) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = ArtisanTheme.colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(ArtisanTheme.tokens.spacing.screen),
            verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
        ) {
            ArtisanSection(
                title = "ArtisanTheme 示範",
            ) {
                ArtisanStatus("已連線", ArtisanStatusKind.CONNECTED, "OLOMO 示範裝置")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact),
            ) {
                ThemeMode.entries.forEach { candidate ->
                    ArtisanAction(
                        label = candidate.displayName(),
                        onClick = { onModeSelected(candidate) },
                        emphasis = if (candidate == mode) {
                            ArtisanActionEmphasis.PRIMARY
                        } else {
                            ArtisanActionEmphasis.SECONDARY
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
            ) {
                ArtisanMetric(
                    label = "豆溫（BT）",
                    value = "186.4",
                    unit = "°C",
                    trend = "+12.4 °C/min",
                    modifier = Modifier.weight(1f),
                )
                ArtisanMetric(
                    label = "爐溫（ET）",
                    value = "92.7",
                    unit = "°C",
                    trend = "+8.1 °C/min",
                    modifier = Modifier.weight(1f),
                )
            }

            ArtisanSection(
                title = "裝置與設定檔",
            ) {
                ArtisanDeviceRow(
                    name = "OLOMO_示範",
                    address = "00:00:00:00:00:00",
                status = "等待操作",
                connectLabel = "連線",
                disconnectLabel = "中斷",
                reconnectLabel = "重新連線",
            )
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.section))
                ArtisanProfileRow(
                    displayName = "OLOMO Artisan",
                    id = "olomo",
                    active = true,
                    activeLabel = "目前使用中",
                    selectableLabel = "可切換",
                )
            }

            ArtisanSection(title = "診斷資訊") {
                ArtisanSurface(raised = false) {
                    ArtisanDebugValue("目前模式", mode.displayName())
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    ArtisanDebugValue("主題", "Warm Workshop")
                    Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                    ArtisanDebugValue("語言", "繁體中文（預設）")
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
