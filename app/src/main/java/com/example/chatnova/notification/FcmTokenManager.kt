package com.example.chatnova.notification

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging

object FcmTokenManager {

    private const val PREFS_NAME = "chatnova_fcm_preferences"
    private const val KEY_UID = "saved_uid"
    private const val KEY_TOKEN = "saved_token"

    private val firestore = FirebaseFirestore.getInstance()

    fun syncCurrentUser(context: Context) {

        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->

                if (token.isBlank()) return@addOnSuccessListener

                synchronizeToken(context, token)
            }
            .addOnFailureListener { error ->

                Log.e(
                    "ChatNovaFCM",
                    "Could not retrieve FCM token",
                    error
                )
            }
    }

    fun saveNewToken(context: Context, token: String) {

        if (token.isBlank()) return

        synchronizeToken(context, token)
    }

    fun removeCurrentToken(
        context: Context,
        onComplete: () -> Unit = {}
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedUid = preferences.getString(KEY_UID, null)
        val savedToken = preferences.getString(KEY_TOKEN, null)

        if (uid.isNullOrBlank() || savedUid != uid || savedToken.isNullOrBlank()) {
            onComplete()
            return
        }

        firestore.collection("users")
            .document(uid)
            .collection("fcmTokens")
            .document(savedToken)
            .delete()
            .addOnCompleteListener {
                preferences.edit().remove(KEY_UID).apply()
                onComplete()
            }
    }

    private fun synchronizeToken(
        context: Context,
        token: String
    ) {

        val uid = FirebaseAuth.getInstance().currentUser?.uid

        val preferences = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val oldUid = preferences.getString(KEY_UID, null)
        val oldToken = preferences.getString(KEY_TOKEN, null)

        if (
            oldUid != null &&
            oldToken != null &&
            (oldUid != uid || oldToken != token)
        ) {

            firestore.collection("users")
                .document(oldUid)
                .collection("fcmTokens")
                .document(oldToken)
                .delete()
        }

        if (uid == null) {

            preferences.edit()
                .remove(KEY_UID)
                .putString(KEY_TOKEN, token)
                .apply()

            return
        }

        val tokenData = hashMapOf(
            "token" to token,
            "updatedAt" to System.currentTimeMillis()
        )

        firestore.collection("users")
            .document(uid)
            .collection("fcmTokens")
            .document(token)
            .set(tokenData)
            .addOnSuccessListener {

                preferences.edit()
                    .putString(KEY_UID, uid)
                    .putString(KEY_TOKEN, token)
                    .apply()

                Log.d(
                    "ChatNovaFCM",
                    "FCM token saved successfully."
                )
            }
            .addOnFailureListener { error ->

                Log.e(
                    "ChatNovaFCM",
                    "Could not save FCM token",
                    error
                )
            }
    }
}
