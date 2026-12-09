package com.example.chatnova.notification

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object NotificationRepository {

    private const val TAG = "ChatNovaPush"

    private const val SERVER_URL =
        "https://chatnova-notification-server.onrender.com"

    private val executor = Executors.newSingleThreadExecutor()

    // --------------------------------------------------
    // MESSAGE NOTIFICATION
    // --------------------------------------------------

    fun sendMessageNotification(
        chatId: String,
        messageId: String
    ) {
        if (chatId.isBlank() || messageId.isBlank()) {
            Log.e(TAG, "Invalid chat or message ID.")
            return
        }

        sendRequest(
            endpoint = "/send-message-notification",
            body = JSONObject()
                .put("chatId", chatId)
                .put("messageId", messageId)
        )
    }

    // --------------------------------------------------
    // INCOMING CALL NOTIFICATION
    // --------------------------------------------------

    fun sendCallNotification(callId: String) {
        if (callId.isBlank()) {
            Log.e(TAG, "Invalid call ID.")
            return
        }

        sendRequest(
            endpoint = "/send-call-notification",
            body = JSONObject()
                .put("callId", callId)
        )
    }

    // --------------------------------------------------
    // CALL STATUS NOTIFICATION
    // --------------------------------------------------

    fun sendCallStatusNotification(callId: String) {
        if (callId.isBlank()) {
            Log.e(TAG, "Invalid call ID.")
            return
        }

        sendRequest(
            endpoint = "/send-call-status-notification",
            body = JSONObject()
                .put("callId", callId)
        )
    }

    // --------------------------------------------------
    // COMMON HTTP REQUEST
    // --------------------------------------------------

    private fun sendRequest(
        endpoint: String,
        body: JSONObject
    ) {

        val currentUser =
            FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            Log.e(TAG, "No authenticated user.")
            return
        }

        currentUser.getIdToken(false)
            .addOnSuccessListener { tokenResult ->

                val idToken = tokenResult.token

                if (idToken.isNullOrBlank()) {
                    Log.e(TAG, "Could not get Firebase ID token.")
                    return@addOnSuccessListener
                }

                executor.execute {

                    var connection: HttpURLConnection? = null

                    try {

                        val url = URL("$SERVER_URL$endpoint")

                        connection =
                            url.openConnection() as HttpURLConnection

                        connection.apply {

                            requestMethod = "POST"

                            connectTimeout = 20000
                            readTimeout = 90000

                            doOutput = true

                            setRequestProperty(
                                "Content-Type",
                                "application/json"
                            )

                            setRequestProperty(
                                "Authorization",
                                "Bearer $idToken"
                            )
                        }

                        connection.outputStream.use { output ->

                            output.write(
                                body.toString()
                                    .toByteArray(Charsets.UTF_8)
                            )
                        }

                        val responseCode =
                            connection.responseCode

                        val responseStream =
                            if (responseCode in 200..299) {
                                connection.inputStream
                            } else {
                                connection.errorStream
                            }

                        val responseText =
                            responseStream
                                ?.bufferedReader()
                                ?.use { it.readText() }
                                .orEmpty()

                        if (responseCode in 200..299) {

                            Log.d(
                                TAG,
                                "$endpoint successful: $responseText"
                            )

                        } else {

                            Log.e(
                                TAG,
                                "$endpoint failed. HTTP $responseCode: $responseText"
                            )
                        }

                    } catch (exception: Exception) {

                        Log.e(
                            TAG,
                            "Request error: $endpoint",
                            exception
                        )

                    } finally {

                        connection?.disconnect()
                    }
                }
            }
            .addOnFailureListener { error ->

                Log.e(
                    TAG,
                    "Firebase token error.",
                    error
                )
            }
    }
}
