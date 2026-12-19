package com.example.chatnova.data.repository

import com.example.chatnova.data.model.PresenceStatus
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class PresenceRepository {

    private val database = FirebaseDatabase.getInstance(
        "https://chatnova-592e7-default-rtdb.asia-southeast1.firebasedatabase.app"
    )

    fun listenToUserStatus(
        uid: String,
        onStatusChanged: (PresenceStatus) -> Unit,
        onError: (String) -> Unit
    ): ValueEventListener {

        val statusRef = database
            .getReference("status")
            .child(uid)

        val listener = object : ValueEventListener {

            override fun onDataChange(snapshot: DataSnapshot) {
                onStatusChanged(
                    PresenceStatus(
                        online = snapshot.child("online")
                            .getValue(Boolean::class.java) ?: false,
                        lastSeen = snapshot.child("lastSeen")
                            .getValue(Long::class.java) ?: 0L,
                        showOnlineStatus = snapshot.child("showOnlineStatus")
                            .getValue(Boolean::class.java) ?: false,
                        showLastSeen = snapshot.child("showLastSeen")
                            .getValue(Boolean::class.java) ?: false
                    )
                )
            }

            override fun onCancelled(error: DatabaseError) {
                onError(error.message)
            }
        }

        statusRef.addValueEventListener(listener)
        return listener
    }

    fun removeStatusListener(
        uid: String,
        listener: ValueEventListener
    ) {
        database.getReference("status")
            .child(uid)
            .removeEventListener(listener)
    }
}
