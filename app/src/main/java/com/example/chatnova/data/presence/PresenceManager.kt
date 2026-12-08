package com.example.chatnova.data.presence

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

object PresenceManager {

    private val database = FirebaseDatabase.getInstance(
        "https://chatnova-592e7-default-rtdb.asia-southeast1.firebasedatabase.app"
    )

    private val connectedRef =
        database.getReference(".info/connected")

    private var connectionListener: ValueEventListener? = null
    private var currentUid: String? = null

    private fun statusData(isOnline: Boolean): Map<String, Any> {
        return mapOf(
            "online" to isOnline,
            "lastSeen" to ServerValue.TIMESTAMP
        )
    }

    fun start(uid: String) {
        if (currentUid == uid && connectionListener != null) {
            return
        }

        stop()

        currentUid = uid

        val statusRef = database
            .getReference("status")
            .child(uid)

        val listener = object : ValueEventListener {

            override fun onDataChange(snapshot: DataSnapshot) {
                val connected =
                    snapshot.getValue(Boolean::class.java) ?: false

                if (connected && currentUid == uid) {

                    statusRef.onDisconnect()
                        .setValue(statusData(false))
                        .addOnSuccessListener {
                            if (currentUid == uid) {
                                statusRef.setValue(statusData(true))
                            }
                        }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                // Connection listener cancelled.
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

        connectionListener = null
        currentUid = null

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
