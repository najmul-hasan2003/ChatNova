package com.example.chatnova.data.network

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.InputStream
import java.util.concurrent.TimeUnit

object CloudinaryUploader {

    private const val CLOUD_NAME = "tq6wpqco"
    private const val UPLOAD_PRESET = "ChatNova_preset"
    private const val UPLOAD_URL = "https://api.cloudinary.com/v1_1/$CLOUD_NAME/image/upload"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun uploadImage(
        context: Context,
        imageUri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        withContext(Dispatchers.IO) {
            try {
                val inputStream: InputStream? = context.contentResolver.openInputStream(imageUri)
                if (inputStream == null) {
                    withContext(Dispatchers.Main) {
                        onError("Failed to read selected image file.")
                    }
                    return@withContext
                }

                val imageBytes = inputStream.use { it.readBytes() }
                if (imageBytes.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        onError("Selected image file is empty.")
                    }
                    return@withContext
                }

                val requestBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("upload_preset", UPLOAD_PRESET)
                    .addFormDataPart(
                        "file",
                        "profile_image.jpg",
                        imageBytes.toRequestBody("image/*".toMediaTypeOrNull())
                    )
                    .build()

                val request = Request.Builder()
                    .url(UPLOAD_URL)
                    .post(requestBody)
                    .build()

                client.newCall(request).execute().use { response ->
                    val responseBodyString = response.body?.string().orEmpty()
                    if (response.isSuccessful && responseBodyString.isNotBlank()) {
                        val jsonObject = JSONObject(responseBodyString)
                        val secureUrl = jsonObject.optString("secure_url", "")
                        val finalUrl = if (secureUrl.isNotBlank()) secureUrl else jsonObject.optString("url", "")

                        if (finalUrl.isNotBlank()) {
                            withContext(Dispatchers.Main) {
                                onSuccess(finalUrl)
                            }
                        } else {
                            withContext(Dispatchers.Main) {
                                onError("Cloudinary response did not contain image URL.")
                            }
                        }
                    } else {
                        Log.e("CloudinaryUploader", "Upload failed: $responseBodyString")
                        val errorMsg = try {
                            JSONObject(responseBodyString).optJSONObject("error")?.optString("message")
                        } catch (e: Exception) { null } ?: "Image upload failed (${response.code})."

                        withContext(Dispatchers.Main) {
                            onError(errorMsg)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("CloudinaryUploader", "Error uploading image", e)
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Network error during upload.")
                }
            }
        }
    }
}
