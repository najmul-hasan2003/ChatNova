package com.example.chatnova.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.example.chatnova.data.model.ChatMessage
import com.example.chatnova.data.repository.ChatRepository
import com.google.firebase.firestore.ListenerRegistration

class ChatViewModel : ViewModel() {

    private val repository = ChatRepository()

    private val _messages = MutableLiveData<List<ChatMessage>>()
    val messages: LiveData<List<ChatMessage>> = _messages

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private var messageListener: ListenerRegistration? = null

    private var readReceiptsEnabled = true
    private var activeChatId = ""
    private var activeUid = ""

    fun startListening(
        chatId: String,
        currentUid: String,
        readReceiptsEnabled: Boolean = true
    ) {

        if (messageListener != null) return

        activeChatId = chatId
        activeUid = currentUid
        this.readReceiptsEnabled = readReceiptsEnabled

        messageListener = repository.listenMessages(
            chatId = chatId,

            onMessages = { messageList ->

                _messages.postValue(messageList)

                // Delivered status remains active.
                repository.markMessagesDelivered(
                    chatId,
                    currentUid
                )

                // Seen status follows Privacy Settings.
                if (this.readReceiptsEnabled) {
                    repository.markMessagesSeen(
                        chatId,
                        currentUid
                    )
                }
            },

            onError = { message ->
                _error.postValue(message)
            }
        )
    }

    fun setReadReceiptsEnabled(enabled: Boolean) {

        val wasEnabled = readReceiptsEnabled
        readReceiptsEnabled = enabled

        if (
            !wasEnabled &&
            enabled &&
            activeChatId.isNotBlank() &&
            activeUid.isNotBlank()
        ) {
            repository.markMessagesSeen(
                activeChatId,
                activeUid
            )
        }
    }

    fun sendMessage(
        chatId: String,
        participants: List<String>,
        senderId: String,
        text: String,
        replyToMessageId: String = "",
        replyToText: String = "",
        replyToSenderId: String = "",
        forwarded: Boolean = false,
        forwardedFromSenderId: String = "",
        callback: (Boolean, String?) -> Unit
    ) {

        repository.sendMessage(
            chatId = chatId,
            participants = participants,
            senderId = senderId,
            messageText = text,
            replyToMessageId = replyToMessageId,
            replyToText = replyToText,
            replyToSenderId = replyToSenderId,
            forwarded = forwarded,
            forwardedFromSenderId = forwardedFromSenderId,
            callback = callback
        )
    }

    fun stopListening() {
        messageListener?.remove()
        messageListener = null

        activeChatId = ""
        activeUid = ""
    }

    override fun onCleared() {
        stopListening()
        super.onCleared()
    }

    fun editMessage(
        chatId: String,
        messageId: String,
        currentUid: String,
        newText: String,
        callback: (Boolean, String?) -> Unit
    ) {

        repository.editMessage(
            chatId,
            messageId,
            currentUid,
            newText,
            callback
        )
    }

    fun deleteMessage(
        chatId: String,
        messageId: String,
        callback: (Boolean, String?) -> Unit
    ) {

        repository.deleteMessage(
            chatId,
            messageId,
            callback
        )
    }
}
