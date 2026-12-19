package com.example.chatnova.data.presence

import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

object PresenceManager {

    private val database = FirebaseDatabase.getInstance(
        "https://chatnova-592e7-default-rtdb.asia-southeast1.firebasedatabase.app"
    )
    private val connectedRef = database.getReference(".info/connected")

    private var connectionListener: ValueEventListener? = null
    private var settingsListener: ListenerRegistration? = null
    private var currentUid: String? = null
    private var isConnected = false
    private var showOnlineStatus = true
    private var showLastSeen = true

    private fun statusData(isOnline: Boolean): Map<String, Any> = mapOf(
        "online" to (isOnline && showOnlineStatus),
        "lastSeen" to if (!isOnline && showLastSeen) ServerValue.TIMESTAMP else 0L,
        "showOnlineStatus" to showOnlineStatus,
        "showLastSeen" to showLastSeen
    )

    fun start(uid: String) {
        if (currentUid == uid && connectionListener != null) return

        stop()
        currentUid = uid
        isConnected = false
        showOnlineStatus = true
        showLastSeen = true

        val statusRef = database.getReference("status").child(uid)

        settingsListener = FirebaseFirestore.getInstance()
            .collection("userSettings")
            .document(uid)
            .addSnapshotListener { snapshot, _ ->
                if (currentUid != uid || snapshot == null) return@addSnapshotListener

                showOnlineStatus =
                    snapshot.getBoolean("showOnlineStatus") ?: true
                showLastSeen =
                    snapshot.getBoolean("showLastSeen") ?: true

                statusRef.onDisconnect().setValue(statusData(false))
                if (isConnected && currentUid == uid) {
                    statusRef.setValue(statusData(true))
                }
            }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: com.google.firebase.database.DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                isConnected = connected

                if (connected && currentUid == uid) {
                    statusRef.onDisconnect()
                        .setValue(statusData(false))
                        .addOnSuccessListener {
                            if (currentUid == uid && isConnected) {
                                statusRef.setValue(statusData(true))
                            }
                        }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                isConnected = false
            }
        }

        connectionListener = listener
        connectedRef.addValueEventListener(listener)
    }

    fun stop(onComplete: (() -> Unit)? = null) {
        val uid = currentUid
        val listener = connectionListener

        if (listener != null) {
            connectedRef.removeEventListener(listener)
        }
        settingsListener?.remove()
        settingsListener = null
        connectionListener = null
        currentUid = null
        isConnected = false

        if (uid == null) {
            onComplete?.invoke()
            return
        }

        database.getReference("status")
            .child(uid)
            .setValue(statusData(false))
            .addOnCompleteListener {
                onComplete?.invoke()
            }
    }
}
