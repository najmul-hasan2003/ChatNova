package com.example.chatnova.data.call

import com.example.chatnova.notification.NotificationRepository
import com.example.chatnova.notification.InAppNotificationRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.UUID

class CallRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val inAppNotifications = InAppNotificationRepository()

    private val callsCollection =
        firestore.collection("calls")

    private fun callerCandidates(callId: String) =
        callsCollection
            .document(callId)
            .collection("callerCandidates")

    private fun calleeCandidates(callId: String) =
        callsCollection
            .document(callId)
            .collection("calleeCandidates")

    // --------------------------------------------------
    // CREATE NEW CALL
    // --------------------------------------------------

    fun createCall(
        callerUid: String,
        callerName: String,
        receiverUid: String,
        receiverName: String,
        callType: String,
        offerSdp: String,
        callback: (Boolean, String, String?) -> Unit
    ) {

        if (
            callerUid.isBlank() ||
            receiverUid.isBlank() ||
            callerUid == receiverUid
        ) {
            callback(false, "", "Invalid caller or receiver.")
            return
        }

        if (
            callType != CallSession.TYPE_AUDIO &&
            callType != CallSession.TYPE_VIDEO
        ) {
            callback(false, "", "Invalid call type.")
            return
        }

        if (offerSdp.isBlank()) {
            callback(false, "", "Call offer is empty.")
            return
        }

        val callId = UUID.randomUUID().toString()

        val callData = hashMapOf(
            "id" to callId,
            "callerUid" to callerUid,
            "callerName" to callerName.trim().take(80),
            "receiverUid" to receiverUid,
            "receiverName" to receiverName.trim().take(80),
            "callType" to callType,
            "status" to CallSession.STATUS_RINGING,
            "offerSdp" to offerSdp,
            "answerSdp" to "",
            "createdAt" to System.currentTimeMillis(),
            "acceptedAt" to 0L,
            "endedAt" to 0L
        )

        callsCollection
            .document(callId)
            .set(callData)
            .addOnSuccessListener {

                // Persist an in-app call item and keep the existing push service.
                val category = if (callType == CallSession.TYPE_VIDEO) {
                    "INCOMING_VIDEO_CALL"
                } else {
                    "INCOMING_AUDIO_CALL"
                }
                inAppNotifications.save(
                    recipientUid = receiverUid,
                    id = "call_$callId",
                    category = category,
                    actorUid = callerUid,
                    relatedId = callId,
                    title = "Incoming ${callType.lowercase()} call",
                    body = "$callerName is calling."
                )
                NotificationRepository.sendCallNotification(callId)

                callback(true, callId, null)
            }
            .addOnFailureListener { error ->

                callback(
                    false,
                    "",
                    error.localizedMessage ?: "Could not create call."
                )
            }
    }

    // --------------------------------------------------
    // LISTEN TO A CALL
    // --------------------------------------------------

    fun listenCall(
        callId: String,
        onCallUpdated: (CallSession?) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return callsCollection
            .document(callId)
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    onError(
                        error.localizedMessage ?: "Call listener failed."
                    )
                    return@addSnapshotListener
                }

                if (snapshot == null || !snapshot.exists()) {
                    onCallUpdated(null)
                    return@addSnapshotListener
                }

                val call = snapshot
                    .toObject(CallSession::class.java)
                    ?.copy(id = snapshot.id)

                onCallUpdated(call)
            }
    }

    // --------------------------------------------------
    // ACCEPT CALL AND SAVE ANSWER
    // --------------------------------------------------

    fun acceptCall(
        callId: String,
        answerSdp: String,
        callback: (Boolean, String?) -> Unit
    ) {

        if (callId.isBlank() || answerSdp.isBlank()) {
            callback(false, "Invalid call answer.")
            return
        }

        callsCollection
            .document(callId)
            .update(
                mapOf(
                    "answerSdp" to answerSdp,
                    "status" to CallSession.STATUS_ACCEPTED,
                    "acceptedAt" to System.currentTimeMillis()
                )
            )
            .addOnSuccessListener {
                // Caller observes acceptance through Firestore; no second notification is needed.
                callback(true, null)
            }
            .addOnFailureListener { error ->

                callback(
                    false,
                    error.localizedMessage ?: "Could not accept call."
                )
            }
    }

    /**
     * Reject only a still-ringing call addressed to the signed-in receiver.
     * A stale notification action must not reject an already accepted call.
     */
    fun rejectIncomingCall(
        callId: String,
        receiverUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        if (callId.isBlank() || receiverUid.isBlank()) {
            callback(false, "Invalid call or receiver.")
            return
        }

        val callRef = callsCollection.document(callId)
        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(callRef)
            val status = snapshot.getString("status")
            val actualReceiverUid = snapshot.getString("receiverUid")

            if (status != CallSession.STATUS_RINGING || actualReceiverUid != receiverUid) {
                false
            } else {
                transaction.update(
                    callRef,
                    mapOf(
                        "status" to CallSession.STATUS_REJECTED,
                        "endedAt" to System.currentTimeMillis()
                    )
                )
                true
            }
        }.addOnSuccessListener { rejected ->
            if (rejected) {
                NotificationRepository.sendCallStatusNotification(callId)
                callback(true, null)
            } else {
                callback(false, "This call was already answered or is no longer ringing.")
            }
        }.addOnFailureListener { error ->
            callback(false, error.localizedMessage ?: "Could not reject call.")
        }
    }

    // --------------------------------------------------
    // UPDATE CALL STATUS
    // --------------------------------------------------

    fun updateCallStatus(
        callId: String,
        status: String,
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {

        val allowedStatuses = setOf(
            CallSession.STATUS_RINGING,
            CallSession.STATUS_ACCEPTED,
            CallSession.STATUS_REJECTED,
            CallSession.STATUS_ENDED,
            CallSession.STATUS_MISSED,
            CallSession.STATUS_BUSY
        )

        if (callId.isBlank() || status !in allowedStatuses) {
            callback(false, "Invalid call status.")
            return
        }

        val updates = mutableMapOf<String, Any>(
            "status" to status
        )

        if (
            status == CallSession.STATUS_ENDED ||
            status == CallSession.STATUS_REJECTED ||
            status == CallSession.STATUS_MISSED ||
            status == CallSession.STATUS_BUSY
        ) {
            updates["endedAt"] = System.currentTimeMillis()
        }

        callsCollection
            .document(callId)
            .update(updates)
            .addOnSuccessListener {

                if (status == CallSession.STATUS_MISSED) {
                    callsCollection.document(callId).get().addOnSuccessListener { call ->
                        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
                        val callerUid = call.getString("callerUid").orEmpty()
                        val receiverUid = call.getString("receiverUid").orEmpty()
                        if (currentUid == receiverUid && callerUid.isNotBlank()) {
                            inAppNotifications.save(
                                recipientUid = callerUid,
                                id = "missed_$callId",
                                category = "MISSED_CALL",
                                actorUid = receiverUid,
                                relatedId = callId,
                                title = "Missed call",
                                body = "You missed a call."
                            )
                        }
                    }
                }

                // Keep end-call transitions silent in the system tray.
                if (status != CallSession.STATUS_ENDED) {
                    NotificationRepository.sendCallStatusNotification(callId)
                }

                callback(true, null)
            }
            .addOnFailureListener { error ->

                callback(
                    false,
                    error.localizedMessage ?: "Could not update call."
                )
            }
    }

    // --------------------------------------------------
    // ADD ICE CANDIDATE
    // --------------------------------------------------

    fun addIceCandidate(
        callId: String,
        isCaller: Boolean,
        candidate: CallIceCandidate,
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {

        if (callId.isBlank() || candidate.sdp.isBlank()) {
            callback(false, "Invalid ICE candidate.")
            return
        }

        val collection = if (isCaller) {
            callerCandidates(callId)
        } else {
            calleeCandidates(callId)
        }

        val candidateData = hashMapOf(
            "sdp" to candidate.sdp,
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "createdAt" to System.currentTimeMillis()
        )

        collection
            .add(candidateData)
            .addOnSuccessListener {
                callback(true, null)
            }
            .addOnFailureListener { error ->

                callback(
                    false,
                    error.localizedMessage ?: "Could not save ICE candidate."
                )
            }
    }

    // --------------------------------------------------
    // LISTEN TO REMOTE ICE CANDIDATES
    // --------------------------------------------------

    fun listenIceCandidates(
        callId: String,
        listenToCallerCandidates: Boolean,
        onCandidate: (CallIceCandidate) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        val collection = if (listenToCallerCandidates) {
            callerCandidates(callId)
        } else {
            calleeCandidates(callId)
        }

        return collection.addSnapshotListener { snapshot, error ->

            if (error != null) {
                onError(
                    error.localizedMessage ?: "ICE listener failed."
                )
                return@addSnapshotListener
            }

            snapshot?.documentChanges?.forEach { change ->

                if (
                    change.type ==
                    com.google.firebase.firestore.DocumentChange.Type.ADDED
                ) {

                    val candidate = change.document
                        .toObject(CallIceCandidate::class.java)

                    onCandidate(candidate)
                }
            }
        }
    }

    // --------------------------------------------------
    // DELETE CALL DATA AFTER CALL CLEANUP
    // --------------------------------------------------

    fun deleteCall(
        callId: String,
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {

        if (callId.isBlank()) {
            callback(false, "Invalid call ID.")
            return
        }

        val callRef = callsCollection.document(callId)

        callRef.get()
            .addOnSuccessListener { snapshot ->

                if (!snapshot.exists()) {
                    callback(true, null)
                    return@addOnSuccessListener
                }

                val batch = firestore.batch()

                val candidateCollections = listOf(
                    callerCandidates(callId),
                    calleeCandidates(callId)
                )

                var remaining = candidateCollections.size

                candidateCollections.forEach { collection ->

                    collection.get()
                        .addOnSuccessListener { candidates ->

                            candidates.documents.forEach { document ->
                                batch.delete(document.reference)
                            }

                            remaining--

                            if (remaining == 0) {

                                batch.delete(callRef)

                                batch.commit()
                                    .addOnSuccessListener {
                                        callback(true, null)
                                    }
                                    .addOnFailureListener { error ->

                                        callback(
                                            false,
                                            error.localizedMessage
                                                ?: "Could not delete call."
                                        )
                                    }
                            }
                        }
                        .addOnFailureListener { error ->

                            callback(
                                false,
                                error.localizedMessage
                                    ?: "Could not load call candidates."
                            )
                        }
                }
            }
            .addOnFailureListener { error ->

                callback(
                    false,
                    error.localizedMessage ?: "Could not load call."
                )
            }
    }
}
