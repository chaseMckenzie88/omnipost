package com.omnipost.app.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

/**
 * Firestore deserializes into these reflectively, which is why every property
 * has a default — a document written by an older app version that is missing a
 * field must still map instead of throwing.
 */

enum class Platform(val displayName: String) {
    YOUTUBE("YouTube"),
    TIKTOK("TikTok"),
    INSTAGRAM("Instagram"),
    UNKNOWN("Unknown");

    companion object {
        fun from(raw: String?): Platform =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

data class Account(
    @DocumentId val id: String = "",
    val platform: String = "",
    val platformUserId: String = "",
    val handle: String = "",
    val status: String = "connected",
    val connectedAt: Timestamp? = null,
) {
    val platformEnum: Platform get() = Platform.from(platform)
    val isConnected: Boolean get() = status == "connected"
    val needsReauth: Boolean get() = status == "needs_reauth"
}

enum class TargetStatus { PENDING, PUBLISHING, PUBLISHED, FAILED, SKIPPED, UNKNOWN;
    companion object {
        fun from(raw: String?): TargetStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

data class PostTarget(
    val accountId: String = "",
    val platform: String = "",
    val status: String = "pending",
    val remoteId: String? = null,
    val remoteUrl: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
) {
    val platformEnum: Platform get() = Platform.from(platform)
    val statusEnum: TargetStatus get() = TargetStatus.from(status)
}

enum class PostStatus {
    DRAFT, SCHEDULED, PUBLISHING, PUBLISHED, PARTIALLY_FAILED, FAILED, CANCELED, UNKNOWN;

    companion object {
        fun from(raw: String?): PostStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

data class Post(
    @DocumentId val id: String = "",
    val status: String = "draft",
    val scheduledAt: Timestamp? = null,
    val videoPath: String = "",
    val videoSizeBytes: Long = 0,
    val videoDurationMs: Long = 0,
    val title: String = "",
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
    val targets: List<PostTarget> = emptyList(),
    val createdAt: Timestamp? = null,
) {
    val statusEnum: PostStatus get() = PostStatus.from(status)

    /** Only pending work can be called back — see cancelPost in the backend. */
    val isCancelable: Boolean
        get() = statusEnum == PostStatus.SCHEDULED || statusEnum == PostStatus.DRAFT

    val scheduledAtMillis: Long get() = scheduledAt?.toDate()?.time ?: 0L
}
