package uk.dystopiaowo.artisanmobile.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.R
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme

/** The viewport owns insets; only its inner content scrolls. */
@Composable
fun ArtisanPage(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = ArtisanTheme.colors.background) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding().verticalScroll(rememberScrollState())
                .padding(ArtisanTheme.tokens.spacing.screen),
            verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.screen),
            content = content,
        )
    }
}

@Composable
fun ArtisanPageHeader(
    title: String,
    onBack: () -> Unit,
    backLabel: String = stringResource(R.string.ui_back_home),
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.compact)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("←  $backLabel") }
            Spacer(Modifier.weight(1f))
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            } else {
                Text(if (compact) title else "artisan", style = MaterialTheme.typography.titleMedium.copy(fontFamily = if (compact) FontFamily.Default else FontFamily.Serif),
                    color = ArtisanTheme.colors.textSecondary)
            }
        }
        if (!compact) Text(title, color = ArtisanTheme.colors.textPrimary,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Medium))
    }
}

/** A secondary destination or disclosure, not a primary filled action. */
@Composable
fun ArtisanOptionRow(
    label: String,
    onClick: () -> Unit,
    detail: String? = null,
    enabled: Boolean = true,
    trailing: String = "→",
) {
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        color = ArtisanTheme.colors.surface,
        shape = RoundedCornerShape(ArtisanTheme.tokens.shapes.controlRadius),
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(ArtisanTheme.tokens.spacing.section),
            horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) ArtisanTheme.colors.textPrimary else ArtisanTheme.colors.textSecondary)
                detail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = ArtisanTheme.colors.textSecondary)
                }
            }
            Text(trailing, color = ArtisanTheme.colors.accent, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun ArtisanChoices(labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val spacing = ArtisanTheme.tokens.spacing.compact
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.2f
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                labels.forEachIndexed { index, label ->
                    ArtisanChoiceChip(label, index == selectedIndex, { onSelect(index) }, Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                labels.forEachIndexed { index, label ->
                    ArtisanChoiceChip(label, index == selectedIndex, { onSelect(index) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ArtisanChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    FilterChip(
        selected = selected, onClick = onClick,
        label = { Text(label) }, modifier = modifier.heightIn(min = 48.dp),
        leadingIcon = if (selected) { { Text("✓") } } else null,
        shape = RoundedCornerShape(ArtisanTheme.tokens.shapes.controlRadius),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = ArtisanTheme.colors.surface,
            labelColor = ArtisanTheme.colors.textSecondary,
            selectedContainerColor = ArtisanTheme.colors.accent,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}
