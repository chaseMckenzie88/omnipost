package com.omnipost.app.ui.newpost

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnipost.app.data.OmnipostRepository
import com.omnipost.app.data.SchedulePostRequest
import com.omnipost.app.data.model.Account
import com.omnipost.app.ui.dashboard.friendlyMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

data class NewPostUiState(
    val videoUri: Uri? = null,
    val videoDurationMs: Long = 0,
    val videoSizeBytes: Long = 0,
    val title: String = "",
    val caption: String = "",
    val hashtagInput: String = "",
    val accounts: List<Account> = emptyList(),
    val selectedAccountIds: Set<String> = emptySet(),
    /** Epoch millis. Defaults to an hour out so the picker opens somewhere sane. */
    val scheduledAtMs: Long = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1),
    val uploadProgress: Float? = null,
    val submitting: Boolean = false,
    val error: String? = null,
    val scheduledPostId: String? = null,
) {
    val hashtags: List<String>
        get() = hashtagInput.split(Regex("[\\s,]+"))
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }

    val canSubmit: Boolean
        get() = videoUri != null &&
            selectedAccountIds.isNotEmpty() &&
            scheduledAtMs > System.currentTimeMillis() &&
            !submitting
}

class NewPostViewModel(
    application: Application,
    private val repository: OmnipostRepository,
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(NewPostUiState())
    val state: StateFlow<NewPostUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeAccounts().collect { accounts ->
                _state.value = _state.value.copy(accounts = accounts.filter { it.isConnected })
            }
        }
    }

    /**
     * Reads duration and size off the picked video.
     *
     * Both are needed before scheduling: the backend rejects a post whose video
     * exceeds any selected platform's limits, and the upload endpoints require an
     * exact byte count up front.
     */
    fun onVideoPicked(uri: Uri) {
        viewModelScope.launch {
            val metadata = withContext(Dispatchers.IO) { readVideoMetadata(uri) }
            _state.value = _state.value.copy(
                videoUri = uri,
                videoDurationMs = metadata.first,
                videoSizeBytes = metadata.second,
                error = if (metadata.first == 0L) "Couldn't read that video's length." else null,
            )
        }
    }

    private fun readVideoMetadata(uri: Uri): Pair<Long, Long> {
        val context = getApplication<Application>()

        // Not `use {}` — MediaMetadataRetriever only implements AutoCloseable from
        // API 29, and minSdk here is 26.
        val duration = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
        }.getOrDefault(0L)

        val size = runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst()) cursor.getLong(index) else 0L
            } ?: 0L
        }.getOrDefault(0L)

        return duration to size
    }

    fun onTitleChange(value: String) { _state.value = _state.value.copy(title = value) }
    fun onCaptionChange(value: String) { _state.value = _state.value.copy(caption = value) }
    fun onHashtagsChange(value: String) { _state.value = _state.value.copy(hashtagInput = value) }
    fun onScheduledAtChange(millis: Long) { _state.value = _state.value.copy(scheduledAtMs = millis) }
    fun dismissError() { _state.value = _state.value.copy(error = null) }

    fun toggleAccount(accountId: String) {
        val current = _state.value.selectedAccountIds
        _state.value = _state.value.copy(
            selectedAccountIds = if (accountId in current) current - accountId else current + accountId
        )
    }

    fun submit() {
        val snapshot = _state.value
        val uri = snapshot.videoUri ?: return

        viewModelScope.launch {
            _state.value = snapshot.copy(submitting = true, uploadProgress = 0f, error = null)
            try {
                val videoPath = repository.uploadVideo(uri) { progress ->
                    _state.value = _state.value.copy(uploadProgress = progress)
                }

                val postId = repository.schedulePost(
                    SchedulePostRequest(
                        videoPath = videoPath,
                        videoSizeBytes = snapshot.videoSizeBytes,
                        videoDurationMs = snapshot.videoDurationMs,
                        title = snapshot.title,
                        caption = snapshot.caption,
                        hashtags = snapshot.hashtags,
                        accountIds = snapshot.selectedAccountIds.toList(),
                        scheduledAtMs = snapshot.scheduledAtMs,
                    )
                )

                _state.value = _state.value.copy(
                    submitting = false,
                    uploadProgress = null,
                    scheduledPostId = postId,
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    submitting = false,
                    uploadProgress = null,
                    error = e.friendlyMessage(),
                )
            }
        }
    }

    class Factory(
        private val application: Application,
        private val repository: OmnipostRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            NewPostViewModel(application, repository) as T
    }
}
