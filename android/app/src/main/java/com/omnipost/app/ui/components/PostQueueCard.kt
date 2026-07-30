package com.omnipost.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnipost.app.data.model.Platform
import com.omnipost.app.data.model.Post
import com.omnipost.app.data.model.PostStatus
import com.omnipost.app.data.model.PostTarget
import com.omnipost.app.data.model.TargetStatus
import com.omnipost.app.ui.theme.PlatformColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One row in the queue or history list.
 *
 * Shows every target's own state rather than a single overall status, because a
 * post can genuinely be published on one platform and failed on another — the
 * backend records them independently and the user needs to see which is which.
 */
@Composable
fun PostQueueCard(
    post: Post,
    canceling: Boolean,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatScheduledTime(post.scheduledAtMillis),
                    style = MaterialTheme.typography.titleSmall,
                )
                StatusPill(post.statusEnum)
            }

            if (post.caption.isNotBlank()) {
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (post.targets.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    post.targets.forEach { TargetChip(it) }
                }
            }

            // Surface the first failure inline — otherwise a partially failed post
            // looks identical to a successful one at a glance.
            post.targets.firstOrNull { it.statusEnum == TargetStatus.FAILED && it.error != null }
                ?.let { failed ->
                    Text(
                        text = "${failed.platformEnum.displayName}: ${failed.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

            if (onCancel != null && post.isCancelable) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canceling) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetChip(target: PostTarget) {
    val accent = when (target.platformEnum) {
        Platform.YOUTUBE -> PlatformColors.YouTube
        Platform.TIKTOK -> PlatformColors.TikTok
        Platform.INSTAGRAM -> PlatformColors.Instagram
        Platform.UNKNOWN -> PlatformColors.Unknown
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (target.statusEnum == TargetStatus.FAILED) Color(0xFFD32F2F) else accent)
        )
        Text(
            text = target.platformEnum.displayName,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun StatusPill(status: PostStatus) {
    val (label, color) = when (status) {
        PostStatus.SCHEDULED -> "Scheduled" to MaterialTheme.colorScheme.primary
        PostStatus.PUBLISHING -> "Publishing" to MaterialTheme.colorScheme.tertiary
        PostStatus.PUBLISHED -> "Published" to Color(0xFF2E7D32)
        PostStatus.PARTIALLY_FAILED -> "Partly failed" to Color(0xFFED6C02)
        PostStatus.FAILED -> "Failed" to MaterialTheme.colorScheme.error
        PostStatus.CANCELED -> "Canceled" to MaterialTheme.colorScheme.outline
        PostStatus.DRAFT -> "Draft" to MaterialTheme.colorScheme.outline
        PostStatus.UNKNOWN -> "Unknown" to MaterialTheme.colorScheme.outline
    }

    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

private val timeFormat = SimpleDateFormat("EEE d MMM · h:mm a", Locale.getDefault())

private fun formatScheduledTime(millis: Long): String =
    if (millis <= 0L) "No time set" else timeFormat.format(Date(millis))
