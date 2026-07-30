package com.omnipost.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnipost.app.data.OmnipostRepository
import com.omnipost.app.data.model.Account
import com.omnipost.app.data.model.Post
import com.omnipost.app.data.model.PostStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class DashboardUiState(
    val loading: Boolean = true,
    val accounts: List<Account> = emptyList(),
    val upcoming: List<Post> = emptyList(),
    val recent: List<Post> = emptyList(),
    val error: String? = null,
    /** Post id currently being canceled, so its row can show a spinner. */
    val cancelingPostId: String? = null,
)

class DashboardViewModel(private val repository: OmnipostRepository) : ViewModel() {

    private val _state = MutableStateFlow(DashboardUiState())
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                repository.ensureSignedIn()
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.friendlyMessage())
                return@launch
            }

            combine(repository.observePosts(), repository.observeAccounts()) { posts, accounts ->
                val (pending, done) = posts.partition {
                    it.statusEnum == PostStatus.SCHEDULED || it.statusEnum == PostStatus.PUBLISHING
                }
                DashboardUiState(
                    loading = false,
                    accounts = accounts,
                    upcoming = pending,
                    // Newest first — the queue reads forward in time, history reads backward.
                    recent = done.sortedByDescending { it.scheduledAtMillis },
                )
            }
                .catch { e -> _state.value = _state.value.copy(loading = false, error = e.friendlyMessage()) }
                .collect { _state.value = it }
        }
    }

    fun cancelPost(postId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(cancelingPostId = postId, error = null)
            try {
                repository.cancelPost(postId)
                // No local mutation needed: the snapshot listener delivers the
                // canceled post and the list re-partitions itself.
            } catch (e: Exception) {
                _state.value = _state.value.copy(error = e.friendlyMessage())
            } finally {
                _state.value = _state.value.copy(cancelingPostId = null)
            }
        }
    }

    fun dismissError() {
        _state.value = _state.value.copy(error = null)
    }

    class Factory(private val repository: OmnipostRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DashboardViewModel(repository) as T
    }
}

internal fun Throwable.friendlyMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Try again."
