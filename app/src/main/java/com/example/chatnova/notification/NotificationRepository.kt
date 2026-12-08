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
        "https://chatnovanotificationserver.onrender.com"

    private val executor = Executors.newSingleThreadExecutor()

    fun sendMessageNotification(
        chatId: String,
        messageId: String
    ) {

        if (chatId.isBlank() || messageId.isBlank()) {
            Log.e(TAG, "Invalid chat or message ID.")
            return
        }

        val currentUser = FirebaseAuth.getInstance().currentUser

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

                        val url = URL(
                            "$SERVER_URL/send-message-notification"
                        )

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

                        val requestBody = JSONObject()
                            .put("chatId", chatId)
                            .put("messageId", messageId)
                            .toString()

                        connection.outputStream.use { output ->
                            output.write(
                                requestBody.toByteArray(Charsets.UTF_8)
                            )
                        }

                        val responseCode = connection.responseCode

                        val responseStream =
                            if (responseCode in 200..299) {
                                connection.inputStream
                            } else {
                                connection.errorStream
                            }

                        val responseText =
                            responseStream?.bufferedReader()?.use {
                                it.readText()
                            }.orEmpty()

                        if (responseCode in 200..299) {

                            Log.d(
                                TAG,
                                "Notification request completed: $responseText"
                            )

                        } else {

                            Log.e(
                                TAG,
                                "Notification request failed. HTTP $responseCode: $responseText"
                            )
                        }

                    } catch (exception: Exception) {

                        Log.e(
                            TAG,
                            "Notification request error.",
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
                    "Firebase authentication token error.",
                    error
                )
            }
    }
}
