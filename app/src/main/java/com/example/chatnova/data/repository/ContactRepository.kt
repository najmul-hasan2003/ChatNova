package com.example.chatnova.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.example.chatnova.notification.InAppNotificationRepository

data class ContactRequest(
    val requestId: String = "",
    val senderUid: String = "",
    val receiverUid: String = "",
    val status: String = "PENDING",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

class ContactRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private companion object {
        const val REQUEST_COOLDOWN_MS = 7L * 24 * 60 * 60 * 1000
    }

    private val notifications = InAppNotificationRepository()

    private fun pairId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    private fun requestId(senderUid: String, receiverUid: String): String =
        "${senderUid}_${receiverUid}"

    private fun saveRequestNotification(senderUid: String, receiverUid: String, id: String) {
        notifications.save(
            recipientUid = receiverUid,
            id = "request_${id}",
            category = "CONTACT_REQUEST",
            actorUid = senderUid,
            relatedId = id,
            title = "Contact request",
            body = "You received a contact request."
        )
    }

    fun sendRequest(
        senderUid: String,
        receiverUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val authUid = FirebaseAuth.getInstance().currentUser?.uid
        if (authUid != senderUid || senderUid.isBlank() || receiverUid.isBlank() ||
            senderUid == receiverUid
        ) {
            callback(false, "Invalid contact request.")
            return
        }

        val now = System.currentTimeMillis()
        val id = requestId(senderUid, receiverUid)
        firestore.collection("contactRequests").document(id)
            .get()
            .addOnSuccessListener { existing ->
                if (existing.exists()) {
                    val status = existing.getString("status")
                    when (status) {
                        "PENDING" -> {
                            callback(false, "A request is already pending.")
                            return@addOnSuccessListener
                        }
                        "ACCEPTED" -> {
                            firestore.collection("contacts")
                                .document(pairId(senderUid, receiverUid))
                                .get()
                                .addOnSuccessListener { contact ->
                                    if (contact.getString("status") != "REMOVED") {
                                        callback(false, "You are already connected.")
                                        return@addOnSuccessListener
                                    }
                                    firestore.collection("contactRequests").document(id)
                                        .update(mapOf("status" to "PENDING", "updatedAt" to now))
                                        .addOnSuccessListener {
                                            saveRequestNotification(senderUid, receiverUid, id)
                                            callback(true, null)
                                        }
                                        .addOnFailureListener {
                                            callback(false, it.localizedMessage ?: "Could not send request.")
                                        }
                                }
                                .addOnFailureListener {
                                    callback(false, it.localizedMessage ?: "Could not check contact.")
                                }
                            return@addOnSuccessListener
                        }
                    }
                    val lastUpdate = existing.getLong("updatedAt") ?: now
                    if (now - lastUpdate < REQUEST_COOLDOWN_MS) {
                        callback(false, "Please wait before sending another request.")
                        return@addOnSuccessListener
                    }
                    firestore.collection("contactRequests").document(id)
                        .update(mapOf("status" to "PENDING", "updatedAt" to now))
                        .addOnSuccessListener {
                            saveRequestNotification(senderUid, receiverUid, id)
                            callback(true, null)
                        }
                        .addOnFailureListener {
                            callback(false, it.localizedMessage ?: "Could not send request.")
                        }
                    return@addOnSuccessListener
                }

                firestore.collection("contactRequests").document(id)
                    .set(
                        mapOf(
                            "requestId" to id,
                            "senderUid" to senderUid,
                            "receiverUid" to receiverUid,
                            "status" to "PENDING",
                            "createdAt" to now,
                            "updatedAt" to now
                        )
                    )
                    .addOnSuccessListener {
                        saveRequestNotification(senderUid, receiverUid, id)
                        callback(true, null)
                    }
                    .addOnFailureListener {
                        callback(false, it.localizedMessage ?: "Could not send request.")
                    }
            }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not check request.")
            }
    }

    fun listenIncoming(
        receiverUid: String,
        onRequests: (List<ContactRequest>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        firestore.collection("contactRequests")
            .whereEqualTo("receiverUid", receiverUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "Could not load contact requests.")
                    return@addSnapshotListener
                }
                onRequests(snapshot?.documents.orEmpty().mapNotNull {
                    it.toObject(ContactRequest::class.java)?.copy(requestId = it.id)
                }.sortedByDescending { it.createdAt })
            }

    fun listenOutgoing(
        senderUid: String,
        onRequests: (List<ContactRequest>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        firestore.collection("contactRequests")
            .whereEqualTo("senderUid", senderUid)
            .whereEqualTo("status", "PENDING")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "Could not load sent requests.")
                    return@addSnapshotListener
                }
                onRequests(snapshot?.documents.orEmpty().mapNotNull {
                    it.toObject(ContactRequest::class.java)?.copy(requestId = it.id)
                }.sortedByDescending { it.createdAt })
            }

    fun respond(
        requestId: String,
        currentUid: String,
        accept: Boolean,
        callback: (Boolean, String?) -> Unit
    ) {
        val requestRef = firestore.collection("contactRequests").document(requestId)
        val now = System.currentTimeMillis()
        firestore.runTransaction { transaction ->
            val request = transaction.get(requestRef)
            if (!request.exists() || request.getString("receiverUid") != currentUid) {
                throw IllegalStateException("This request is unavailable.")
            }

            val senderUid = request.getString("senderUid")
                ?: throw IllegalStateException("Request sender is missing.")
            val currentStatus = request.getString("status")
            val desiredStatus = if (accept) "ACCEPTED" else "DECLINED"

            // A repeated tap or stale notification is successful when the same action
            // has already completed. Never recreate a contact for a stale request.
            if (currentStatus == desiredStatus) {
                if (accept) {
                    val contactRef = firestore.collection("contacts")
                        .document(pairId(senderUid, currentUid))
                    val contact = transaction.get(contactRef)
                    if (contact.getString("status") != "ACCEPTED") {
                        throw IllegalStateException("The accepted contact is unavailable.")
                    }
                }
                return@runTransaction senderUid to true
            }

            if (currentStatus != "PENDING") {
                throw IllegalStateException("This request is no longer pending.")
            }

            var contactRef: com.google.firebase.firestore.DocumentReference? = null
            var contactCreatedAt = now
            if (accept) {
                contactRef = firestore.collection("contacts").document(pairId(senderUid, currentUid))
                val old = transaction.get(contactRef)
                contactCreatedAt = old.getLong("createdAt") ?: now
            }

            transaction.update(
                requestRef,
                mapOf(
                    "status" to desiredStatus,
                    "updatedAt" to now
                )
            )

            if (accept) {
                val ref = contactRef ?: throw IllegalStateException("Contact reference is missing.")
                transaction.set(
                    ref,
                    mapOf(
                        "users" to listOf(senderUid, currentUid).sorted(),
                        "requestId" to requestId,
                        "status" to "ACCEPTED",
                        "createdAt" to contactCreatedAt,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )
            }
            senderUid to false
        }.addOnSuccessListener { (senderUid, alreadyApplied) ->
            if (accept && !alreadyApplied && senderUid.isNotBlank()) {
                notifications.save(
                    recipientUid = senderUid,
                    id = "accepted_${requestId}",
                    category = "CONTACT_REQUEST_ACCEPTED",
                    actorUid = currentUid,
                    relatedId = requestId,
                    title = "Request accepted",
                    body = "Your contact request was accepted."
                )
            }
            callback(true, null)
        }.addOnFailureListener {
            callback(false, it.localizedMessage ?: "Could not update request.")
        }
    }

    fun cancel(
        requestId: String,
        senderUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val ref = firestore.collection("contactRequests").document(requestId)
        ref.get().addOnSuccessListener { snapshot ->
            if (snapshot.getString("senderUid") != senderUid ||
                snapshot.getString("status") != "PENDING"
            ) {
                callback(false, "Only your pending request can be cancelled.")
                return@addOnSuccessListener
            }
            ref.update(
                mapOf(
                    "status" to "CANCELLED",
                    "updatedAt" to System.currentTimeMillis()
                )
            ).addOnSuccessListener { callback(true, null) }
                .addOnFailureListener {
                    callback(false, it.localizedMessage ?: "Could not cancel request.")
                }
        }.addOnFailureListener {
            callback(false, it.localizedMessage ?: "Could not load request.")
        }
    }

    fun checkCanCommunicate(
        firstUid: String,
        secondUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        if (firstUid.isBlank() || secondUid.isBlank() || firstUid == secondUid) {
            callback(false, "Invalid contact.")
            return
        }
        val signedInUid = FirebaseAuth.getInstance().currentUser?.uid
        if (signedInUid != firstUid) {
            callback(false, "Sign in again before opening this conversation.")
            return
        }

        val contactRef = firestore.collection("contacts").document(pairId(firstUid, secondUid))
        contactRef.get(com.google.firebase.firestore.Source.SERVER)
            .addOnSuccessListener { contact ->
                if (contact.getString("status") == "ACCEPTED") {
                    // The Firestore rules enforce blocks in either direction when the
                    // chat document/messages are accessed. Do not read another user's
                    // private block list from this client-side navigation check.
                    callback(true, null)
                } else {
                    callback(
                        false,
                        "You need to accept a contact request before starting a conversation."
                    )
                }
            }
            .addOnFailureListener { error ->
                callback(
                    false,
                    error.localizedMessage ?: "Could not verify contact access."
                )
            }
    }

    fun listenContacts(
        uid: String,
        onContacts: (List<Pair<String, String>>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        firestore.collection("contacts")
            .whereArrayContains("users", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "Could not load contacts.")
                    return@addSnapshotListener
                }
                onContacts(snapshot?.documents.orEmpty().filter { document ->
                    document.getString("status") == "ACCEPTED"
                }.mapNotNull { document ->
                    val memberUids = document.get("users") as? List<*> ?: return@mapNotNull null
                    val other = memberUids.filterIsInstance<String>().firstOrNull { it != uid }
                        ?: return@mapNotNull null
                    other to document.id
                })
            }

    fun listenBlocked(
        uid: String,
        onBlocked: (List<String>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        firestore.collection("users").document(uid).collection("blockedUsers")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "Could not load blocked users.")
                    return@addSnapshotListener
                }
                onBlocked(snapshot?.documents.orEmpty().map { it.id })
            }

    fun removeContact(
        currentUid: String,
        otherUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        firestore.collection("contacts").document(pairId(currentUid, otherUid))
            .update(
                mapOf(
                    "status" to "REMOVED",
                    "updatedAt" to System.currentTimeMillis()
                )
            ).addOnSuccessListener { callback(true, null) }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not remove contact.")
            }
    }

    fun blockUser(
        currentUid: String,
        otherUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val blockRef = firestore.collection("users").document(currentUid)
            .collection("blockedUsers").document(otherUid)
        val contactRef = firestore.collection("contacts").document(pairId(currentUid, otherUid))
        val requests = firestore.collection("contactRequests")
        val incoming = requests.document(requestId(otherUid, currentUid))
        val outgoing = requests.document(requestId(currentUid, otherUid))
        firestore.runTransaction { transaction ->
            val block = transaction.get(blockRef)
            val contact = transaction.get(contactRef)
            val inRequest = transaction.get(incoming)
            val outRequest = transaction.get(outgoing)
            if (!block.exists()) {
                transaction.set(
                    blockRef,
                    mapOf("targetUid" to otherUid, "createdAt" to System.currentTimeMillis())
                )
            }
            if (contact.getString("status") == "ACCEPTED") {
                transaction.update(
                    contactRef,
                    mapOf("status" to "REMOVED", "updatedAt" to System.currentTimeMillis())
                )
            } else if (!contact.exists()) {
                transaction.set(
                    contactRef,
                    mapOf(
                        "users" to listOf(currentUid, otherUid).sorted(),
                        "requestId" to "",
                        "status" to "REMOVED",
                        "createdAt" to System.currentTimeMillis(),
                        "updatedAt" to System.currentTimeMillis()
                    )
                )
            }
            if (inRequest.getString("status") == "PENDING") {
                transaction.update(incoming, mapOf("status" to "DECLINED", "updatedAt" to System.currentTimeMillis()))
            }
            if (outRequest.getString("status") == "PENDING") {
                transaction.update(outgoing, mapOf("status" to "CANCELLED", "updatedAt" to System.currentTimeMillis()))
            }
            true
        }.addOnSuccessListener { callback(true, null) }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not block user.")
            }
    }

    fun unblockUser(
        currentUid: String,
        otherUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        firestore.collection("users").document(currentUid)
            .collection("blockedUsers").document(otherUid)
            .delete()
            .addOnSuccessListener { callback(true, null) }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not unblock user.")
            }
    }

    fun reportUser(
        reporterUid: String,
        reportedUid: String,
        reason: String,
        details: String,
        callback: (Boolean, String?) -> Unit
    ) {
        firestore.collection("userReports").add(
            mapOf(
                "reporterUid" to reporterUid,
                "reportedUid" to reportedUid,
                "reason" to reason,
                "details" to details.trim().take(1000),
                "createdAt" to System.currentTimeMillis()
            )
        ).addOnSuccessListener { callback(true, null) }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not submit report.")
            }
    }
}
