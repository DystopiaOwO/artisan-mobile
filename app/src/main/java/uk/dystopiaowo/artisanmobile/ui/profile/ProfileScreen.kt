package uk.dystopiaowo.artisanmobile.ui.profile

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanAction
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanActionEmphasis
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanProfileRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSection
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeMode
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPage
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanPageHeader
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanOptionRow
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanChoices

data class ProfileOptionUiState(
    val displayName: String,
    val id: String,
    val active: Boolean,
)

data class ProfileFailureUiState(
    val source: String,
    val error: String,
)

data class ProfileUiState(
    val activeProfileName: String,
    val activeProfileId: String,
    val dryEndTemperatureC: String = "",
    val profiles: List<ProfileOptionUiState> = emptyList(),
    val failures: List<ProfileFailureUiState> = emptyList(),
    val importing: Boolean = false,
    val notice: String? = null,
    val noticeKind: ArtisanStatusKind = ArtisanStatusKind.INFO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

@Composable
fun ProfileScreen(
    state: ProfileUiState,
    onBackToMonitor: () -> Unit,
    onImportProfile: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDryEndTemperatureChanged: (String) -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    backLabel: String = "返回監控",
) {
    ArtisanPage {
        ArtisanPageHeader("設定", onBackToMonitor, backLabel)
        ArtisanSection("外觀") {
            ArtisanChoices(ThemeMode.entries.map { it.displayName() },
                ThemeMode.entries.indexOf(state.themeMode)) { onThemeModeSelected(ThemeMode.entries[it]) }
        }
        ArtisanSection("設備設定檔") {
            state.profiles.forEachIndexed { index, profile ->
                ArtisanProfileRow(
                    displayName = profile.displayName, id = profile.id, active = profile.active,
                    onSelect = if (profile.active || state.importing) null else { { onSelectProfile(profile.id) } },
                    activeLabel = "使用中", selectableLabel = "切換",
                )
                if (index < state.profiles.lastIndex) Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            }
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            ArtisanOptionRow(
                if (state.importing) "驗證與匯入中…" else "匯入設備設定檔",
                onImportProfile, enabled = !state.importing,
            )
        }
        ArtisanSection("烘焙設定") {
            Text(state.activeProfileName, color = ArtisanTheme.colors.textSecondary,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(ArtisanTheme.tokens.spacing.compact))
            OutlinedTextField(
                value = state.dryEndTemperatureC, onValueChange = onDryEndTemperatureChanged,
                label = { Text("脫水結束溫度（°C，可選）") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        state.notice?.let { ArtisanStatus(it, state.noticeKind) }
        if (state.failures.isNotEmpty()) {
            ArtisanSection("載入問題") {
                state.failures.forEach { ArtisanStatus(it.source, ArtisanStatusKind.WARNING, it.error) }
            }
        }
    }
}
private fun ThemeMode.displayName(): String = when (this) {
    ThemeMode.SYSTEM -> "跟隨系統"
    ThemeMode.LIGHT -> "淺色"
    ThemeMode.DARK -> "深色"
}
