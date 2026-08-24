package com.snowflow.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.snowflow.app.ui.components.ContinueWatchingCard
import com.snowflow.app.ui.components.EmptyLibraryState
import com.snowflow.app.ui.components.RecentMediaRow
import com.snowflow.app.ui.theme.SnowFlowDimens
import com.snowflow.shared.domain.error.SnowFlowError
import com.snowflow.shared.domain.model.PlayableMedia

@Composable
fun HomeScreen(
    state: HomeUiState,
    onOpenFile: () -> Unit,
    onOpenUrl: (String) -> SnowFlowError?,
    onPlay: (PlayableMedia) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showUrlDialog by remember { mutableStateOf(false) }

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
            Text(
                text = "SnowFlow",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Your media. Anywhere.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(SnowFlowDimens.sectionSpacing))
        }

        item { SectionTitle("Quick actions") }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onOpenFile,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(17.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open file", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showUrlDialog = true },
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(17.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open URL", maxLines = 1)
                }
            }
            Spacer(Modifier.height(SnowFlowDimens.sectionSpacing))
        }

        item { SectionTitle("Continue watching") }
        if (state.continueWatching.isEmpty()) {
            item {
                Text(
                    text = "Unfinished videos will appear here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(SnowFlowDimens.sectionSpacing))
            }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(state.continueWatching, key = PlayableMedia::id) { media ->
                        ContinueWatchingCard(media = media, onClick = { onPlay(media) })
                    }
                }
                Spacer(Modifier.height(SnowFlowDimens.sectionSpacing))
            }
        }

        item { SectionTitle("Recently played") }
        if (state.recentlyPlayed.isEmpty()) {
            item { EmptyLibraryState() }
        } else {
            items(state.recentlyPlayed, key = PlayableMedia::id) { media ->
                RecentMediaRow(media = media, onClick = { onPlay(media) })
            }
        }
    }

    if (showUrlDialog) {
        OpenUrlDialog(
            onDismiss = { showUrlDialog = false },
            onOpen = { value ->
                onOpenUrl(value).also { error ->
                    if (error == null) showUrlDialog = false
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 12.dp),
    )
}

@Composable
private fun OpenUrlDialog(
    onDismiss: () -> Unit,
    onOpen: (String) -> SnowFlowError?,
) {
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<SnowFlowError?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open network URL") },
        text = {
            Column {
                Text("Enter a direct HTTP, HTTPS, MP4, or HLS address.")
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        error = null
                    },
                    label = { Text("Media URL") },
                    placeholder = { Text("https://example.com/video.mp4") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { current -> ({ Text(current.userMessage) }) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onOpen(value) }) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
