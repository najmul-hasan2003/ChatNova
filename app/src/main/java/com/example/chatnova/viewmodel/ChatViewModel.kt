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

    fun startListening(
        chatId: String,
        currentUid: String
    ) {

        if (messageListener != null) return

        messageListener = repository.listenMessages(
            chatId = chatId,

            onMessages = { messageList ->

                _messages.postValue(messageList)

                repository.markMessagesDelivered(
                    chatId,
                    currentUid
                )

                repository.markMessagesSeen(
                    chatId,
                    currentUid
                )
            },

            onError = { message ->
                _error.postValue(message)
            }
        )
    }

    // Send normal, reply or forwarded message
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
