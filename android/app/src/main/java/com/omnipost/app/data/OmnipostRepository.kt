package com.omnipost.app.data

import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.omnipost.app.data.model.Account
import com.omnipost.app.data.model.Post
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Everything the app needs from the backend.
 *
 * Reads come straight from Firestore snapshot listeners so the queue updates
 * itself while a post publishes. Writes all go through callables — security
 * rules deny client writes to posts, because a post document and its Cloud Task
 * have to be created together or not at all.
 */
class OmnipostRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val storage: FirebaseStorage = FirebaseStorage.getInstance(),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance(),
) {

    private val uid: String?
        get() = auth.currentUser?.uid

    /** Anonymous sign-in keeps the first run frictionless; upgrade to a real account later. */
    suspend fun ensureSignedIn(): String {
        auth.currentUser?.let { return it.uid }
        val result = auth.signInAnonymously().await()
        return requireNotNull(result.user?.uid) { "sign-in returned no user" }
    }

    fun observePosts(): Flow<List<Post>> = callbackFlow {
        val currentUid = uid
        if (currentUid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val registration = firestore.collection("users").document(currentUid)
            .collection("posts")
            .orderBy("scheduledAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                trySend(snapshot?.toObjects(Post::class.java).orEmpty())
            }

        awaitClose { registration.remove() }
    }

    fun observeAccounts(): Flow<List<Account>> = callbackFlow {
        val currentUid = uid
        if (currentUid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val registration = firestore.collection("users").document(currentUid)
            .collection("accounts")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                trySend(snapshot?.toObjects(Account::class.java).orEmpty())
            }

        awaitClose { registration.remove() }
    }

    /**
     * Uploads the finished video and reports progress 0f..1f.
     *
     * Returns the storage path, not a download URL — that path is what
     * schedulePost validates against the caller's own uid prefix.
     */
    suspend fun uploadVideo(localUri: Uri, onProgress: (Float) -> Unit): String {
        val currentUid = ensureSignedIn()
        val path = "users/$currentUid/videos/${UUID.randomUUID()}.mp4"
        val ref = storage.reference.child(path)

        val task = ref.putFile(localUri)
        task.addOnProgressListener { snapshot ->
            if (snapshot.totalByteCount > 0) {
                onProgress(snapshot.bytesTransferred.toFloat() / snapshot.totalByteCount)
            }
        }
        task.await()

        return path
    }

    suspend fun schedulePost(request: SchedulePostRequest): String {
        val payload = mapOf(
            "videoPath" to request.videoPath,
            "videoSizeBytes" to request.videoSizeBytes,
            "videoDurationMs" to request.videoDurationMs,
            "title" to request.title,
            "caption" to request.caption,
            "hashtags" to request.hashtags,
            "accountIds" to request.accountIds,
            "scheduledAtMs" to request.scheduledAtMs,
        )

        val result = functions.getHttpsCallable("schedulePost").call(payload).await()

        @Suppress("UNCHECKED_CAST")
        val data = result.data as? Map<String, Any?>
        return data?.get("postId") as? String ?: error("schedulePost returned no postId")
    }

    suspend fun cancelPost(postId: String) {
        functions.getHttpsCallable("cancelPost").call(mapOf("postId" to postId)).await()
    }
}

data class SchedulePostRequest(
    val videoPath: String,
    val videoSizeBytes: Long,
    val videoDurationMs: Long,
    val title: String,
    val caption: String,
    val hashtags: List<String>,
    val accountIds: List<String>,
    val scheduledAtMs: Long,
)
