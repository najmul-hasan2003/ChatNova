package com.example.chatnova.notification

import androidx.annotation.Keep
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

@Keep
data class ChatNovaNotification(
    val id: String = "",
    val category: String = "",
    val actorUid: String = "",
    val relatedId: String = "",
    val chatId: String = "",
    val messageId: String = "",
    val title: String = "",
    val body: String = "",
    val createdAt: Long = 0L,
    val read: Boolean = false,
    val readAt: Long = 0L
)

class InAppNotificationRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private fun collection(uid: String) =
        firestore.collection("users").document(uid).collection("notifications")

    fun save(
        recipientUid: String,
        id: String,
        category: String,
        actorUid: String,
        relatedId: String,
        title: String,
        body: String,
        chatId: String = "",
        messageId: String = "",
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val values = mapOf(
            "category" to category,
            "actorUid" to actorUid,
            "relatedId" to relatedId,
            "chatId" to chatId,
            "messageId" to messageId,
            "title" to title.take(100),
            "body" to body.take(240),
            "createdAt" to System.currentTimeMillis(),
            "read" to false,
            "readAt" to 0L
        )
        collection(recipientUid).document(id).set(values)
            .addOnSuccessListener { callback(true, null) }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not save notification.")
            }
    }

    fun listen(
        uid: String,
        onItems: (List<ChatNovaNotification>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        collection(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                onError(error.localizedMessage ?: "Could not load notifications.")
                return@addSnapshotListener
            }
            onItems(snapshot?.documents.orEmpty().mapNotNull { document ->
                document.toObject(ChatNovaNotification::class.java)?.copy(id = document.id)
            }.sortedWith(
                compareBy<ChatNovaNotification> { !it.category.startsWith("CONTACT_REQUEST") }
                    .thenByDescending { it.createdAt }
            ))
        }

    fun listenUnreadCount(
        uid: String,
        onCount: (Int) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        collection(uid).whereEqualTo("read", false).addSnapshotListener { snapshot, error ->
            if (error != null) {
                onError(error.localizedMessage ?: "Could not load unread count.")
            } else {
                onCount(snapshot?.size() ?: 0)
            }
        }

    fun markRead(uid: String, id: String, callback: (Boolean, String?) -> Unit = { _, _ -> }) {
        collection(uid).document(id)
            .update(mapOf("read" to true, "readAt" to System.currentTimeMillis()))
            .addOnSuccessListener { callback(true, null) }
            .addOnFailureListener { callback(false, it.localizedMessage ?: "Could not mark read.") }
    }

    fun markAllRead(uid: String, callback: (Boolean, String?) -> Unit) {
        collection(uid).whereEqualTo("read", false).get()
            .addOnSuccessListener { snapshot ->
                val batch = firestore.batch()
                val now = System.currentTimeMillis()
                snapshot.documents.forEach { document ->
                    batch.update(document.reference, mapOf("read" to true, "readAt" to now))
                }
                batch.commit()
                    .addOnSuccessListener { callback(true, null) }
                    .addOnFailureListener {
                        callback(false, it.localizedMessage ?: "Could not mark all as read.")
                    }
            }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not load notifications.")
            }
    }

    fun remove(uid: String, id: String, callback: (Boolean, String?) -> Unit = { _, _ -> }) {
        collection(uid).document(id).delete()
            .addOnSuccessListener { callback(true, null) }
            .addOnFailureListener { callback(false, it.localizedMessage ?: "Could not remove notification.") }
    }

    fun clearAll(uid: String, callback: (Boolean, String?) -> Unit) {
        collection(uid).get().addOnSuccessListener { snapshot ->
            val batch = firestore.batch()
            snapshot.documents.forEach { batch.delete(it.reference) }
            batch.commit()
                .addOnSuccessListener { callback(true, null) }
                .addOnFailureListener {
                    callback(false, it.localizedMessage ?: "Could not clear notifications.")
                }
        }.addOnFailureListener {
            callback(false, it.localizedMessage ?: "Could not load notifications.")
        }
    }
}
