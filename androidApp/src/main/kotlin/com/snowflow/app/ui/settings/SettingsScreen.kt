package com.snowflow.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.snowflow.app.BuildConfig
import com.snowflow.app.ui.theme.SnowFlowDimens
import com.snowflow.shared.domain.model.AppTheme
import com.snowflow.shared.domain.model.PlaybackSettings

@Composable
fun SettingsScreen(
    settings: PlaybackSettings,
    onSpeedChanged: (Float) -> Unit,
    onResumeChanged: (Boolean) -> Unit,
    onSeekDurationChanged: (Int) -> Unit,
    onAutoHideChanged: (Boolean) -> Unit,
    onBackgroundPlaybackChanged: (Boolean) -> Unit,
    onThemeChanged: (AppTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = SnowFlowDimens.screenPadding,
            top = 18.dp,
            end = SnowFlowDimens.screenPadding,
            bottom = 32.dp,
        ),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(26.dp))
            SettingsSectionTitle("Playback")
            SelectionSetting(
                title = "Default playback speed",
                selectedLabel = "${settings.defaultPlaybackSpeed}x",
                values = PlaybackSettings.SUPPORTED_SPEEDS.toList().sorted(),
                label = { "${it}x" },
                onSelected = onSpeedChanged,
            )
            SwitchSetting(
                title = "Resume playback",
                subtitle = "Continue unfinished media from the last position",
                checked = settings.resumePlayback,
                onCheckedChange = onResumeChanged,
            )
            SelectionSetting(
                title = "Seek duration",
                selectedLabel = "${settings.seekDurationSeconds} seconds",
                values = PlaybackSettings.SUPPORTED_SEEK_DURATIONS.toList().sorted(),
                label = { "$it seconds" },
                onSelected = onSeekDurationChanged,
            )
            SwitchSetting(
                title = "Auto-hide player controls",
                subtitle = "Hide controls while media is playing",
                checked = settings.autoHidePlayerControls,
                onCheckedChange = onAutoHideChanged,
            )
            SwitchSetting(
                title = "Background playback",
                subtitle = "Keep audio playing when SnowFlow is in the background",
                checked = settings.backgroundPlayback,
                onCheckedChange = onBackgroundPlaybackChanged,
            )
            HorizontalDivider(Modifier.padding(vertical = 18.dp))
            SettingsSectionTitle("Appearance")
            SelectionSetting(
                title = "Theme",
                selectedLabel = settings.theme.displayName,
                values = AppTheme.entries,
                label = AppTheme::displayName,
                onSelected = onThemeChanged,
            )
            HorizontalDivider(Modifier.padding(vertical = 18.dp))
            SettingsSectionTitle("About")
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("SnowFlow", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Your media. Anywhere.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun SwitchSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> SelectionSetting(
    title: String,
    selectedLabel: String,
    values: List<T>,
    label: (T) -> String,
    onSelected: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                selectedLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { value ->
                DropdownMenuItem(
                    text = { Text(label(value)) },
                    onClick = {
                        onSelected(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

private val AppTheme.displayName: String
    get() = name.lowercase().replaceFirstChar(Char::uppercase)
