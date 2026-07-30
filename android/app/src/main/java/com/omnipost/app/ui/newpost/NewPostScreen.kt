package com.omnipost.app.ui.newpost

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPostScreen(
    viewModel: NewPostViewModel,
    onBack: () -> Unit,
    onScheduled: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // The photo picker needs no runtime permission and is the recommended way to
    // read media on every version this app supports.
    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(viewModel::onVideoPicked) }

    LaunchedEffect(state.scheduledPostId) {
        if (state.scheduledPostId != null) onScheduled()
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New post") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VideoSection(
                hasVideo = state.videoUri != null,
                durationMs = state.videoDurationMs,
                sizeBytes = state.videoSizeBytes,
                onPick = {
                    pickVideo.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                },
            )

            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::onTitleChange,
                label = { Text("Title (YouTube only)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.caption,
                onValueChange = viewModel::onCaptionChange,
                label = { Text("Caption") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.hashtagInput,
                onValueChange = viewModel::onHashtagsChange,
                label = { Text("Hashtags") },
                supportingText = { Text("Separate with spaces or commas") },
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Post to", style = MaterialTheme.typography.titleSmall)

            if (state.accounts.isEmpty()) {
                Text(
                    "No connected platforms yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.accounts.forEach { account ->
                        FilterChip(
                            selected = account.id in state.selectedAccountIds,
                            onClick = { viewModel.toggleAccount(account.id) },
                            label = { Text(account.platformEnum.displayName) },
                        )
                    }
                }
            }

            ScheduleSection(
                scheduledAtMs = state.scheduledAtMs,
                onShift = { hours ->
                    viewModel.onScheduledAtChange(
                        state.scheduledAtMs + TimeUnit.HOURS.toMillis(hours)
                    )
                },
            )

            state.uploadProgress?.let { progress ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Uploading ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Button(
                onClick = viewModel::submit,
                enabled = state.canSubmit,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        Modifier.padding(end = 8.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text("Schedule post")
            }
        }
    }
}

@Composable
private fun VideoSection(
    hasVideo: Boolean,
    durationMs: Long,
    sizeBytes: Long,
    onPick: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasVideo) {
                Text("Video selected", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${formatDuration(durationMs)} · ${formatSize(sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onPick) { Text("Choose a different video") }
            } else {
                Text("No video yet", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Pick a video from your device. Recording and editing come next.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onPick) { Text("Choose video") }
            }
        }
    }
}

/**
 * Placeholder scheduling control.
 *
 * Nudges the time in fixed steps rather than opening a real picker — swap this
 * for Material3's DatePicker/TimePicker dialogs before this screen ships.
 */
@Composable
private fun ScheduleSection(scheduledAtMs: Long, onShift: (Long) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Goes out", style = MaterialTheme.typography.titleSmall)
            Text(
                dateFormat.format(Date(scheduledAtMs)),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { onShift(-1) }) { Text("-1h") }
                OutlinedButton(onClick = { onShift(1) }) { Text("+1h") }
                OutlinedButton(onClick = { onShift(24) }) { Text("+1d") }
            }
        }
    }
}

private val dateFormat = SimpleDateFormat("EEE d MMM · h:mm a", Locale.getDefault())

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "unknown size"
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.0f MB".format(bytes / 1_000_000.0)
    else -> "%.0f KB".format(bytes / 1000.0)
}
