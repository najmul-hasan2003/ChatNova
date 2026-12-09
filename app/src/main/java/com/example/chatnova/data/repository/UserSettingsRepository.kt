package com.example.chatnova.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

data class UserPrivacySettings(
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val readReceipts: Boolean = true,
    val typingIndicator: Boolean = true
)

class UserSettingsRepository {

    private val firestore = FirebaseFirestore.getInstance()

    fun listenSettings(
        uid: String,
        onChanged: (UserPrivacySettings) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return firestore.collection("userSettings")
            .document(uid)
            .addSnapshotListener { document, error ->

                if (error != null) {
                    onError(
                        error.localizedMessage
                            ?: "Could not load privacy settings."
                    )
                    return@addSnapshotListener
                }

                val settings = UserPrivacySettings(
                    showOnlineStatus =
                        document?.getBoolean("showOnlineStatus") ?: true,

                    showLastSeen =
                        document?.getBoolean("showLastSeen") ?: true,

                    readReceipts =
                        document?.getBoolean("readReceipts") ?: true,

                    typingIndicator =
                        document?.getBoolean("typingIndicator") ?: true
                )

                onChanged(settings)
            }
    }
}
