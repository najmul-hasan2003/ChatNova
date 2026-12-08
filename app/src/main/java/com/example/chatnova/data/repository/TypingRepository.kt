package com.example.chatnova.data.repository

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class TypingRepository {

    private val database = FirebaseDatabase.getInstance(
        "https://chatnova-592e7-default-rtdb.asia-southeast1.firebasedatabase.app"
    )

    fun setTypingStatus(
        chatId: String,
        uid: String,
        isTyping: Boolean
    ) {
        if (chatId.isBlank() || uid.isBlank()) return

        database.getReference("typing")
            .child(chatId)
            .child(uid)
            .setValue(isTyping)
    }

    fun listenTypingStatus(
        chatId: String,
        otherUid: String,
        onTypingChanged: (Boolean) -> Unit,
        onError: (String) -> Unit
    ): ValueEventListener {

        val typingRef = database.getReference("typing")
            .child(chatId)
            .child(otherUid)

        val listener = object : ValueEventListener {

            override fun onDataChange(snapshot: DataSnapshot) {
                val isTyping =
                    snapshot.getValue(Boolean::class.java) ?: false

                onTypingChanged(isTyping)
            }

            override fun onCancelled(error: DatabaseError) {
                onError(error.message)
            }
        }

        typingRef.addValueEventListener(listener)

        return listener
    }

    fun removeTypingListener(
        chatId: String,
        otherUid: String,
        listener: ValueEventListener
    ) {
        database.getReference("typing")
            .child(chatId)
            .child(otherUid)
            .removeEventListener(listener)
    }

    fun clearTypingStatus(
        chatId: String,
        uid: String
    ) {
        if (chatId.isBlank() || uid.isBlank()) return

        database.getReference("typing")
            .child(chatId)
            .child(uid)
            .setValue(false)
    }
}
