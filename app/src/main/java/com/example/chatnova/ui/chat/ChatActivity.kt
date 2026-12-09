package com.example.chatnova.ui.chat

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatnova.data.model.ChatMessage
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.model.PresenceStatus
import com.example.chatnova.data.repository.ChatRepository
import com.example.chatnova.data.repository.PresenceRepository
import com.example.chatnova.data.repository.ReactionRepository
import com.example.chatnova.data.repository.TypingRepository
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.data.repository.UserSettingsRepository
import com.example.chatnova.databinding.ActivityChatBinding
import com.example.chatnova.viewmodel.ChatViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatActivity : ComponentActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var viewModel: ChatViewModel
    private lateinit var adapter: MessageAdapter

    private val presenceRepository = PresenceRepository()
    private val typingRepository = TypingRepository()
    private val userRepository = UserRepository()
    private val reactionRepository = ReactionRepository()
    private val userSettingsRepository = UserSettingsRepository()

    private var presenceListener: ValueEventListener? = null
    private var typingListener: ValueEventListener? = null

    private var mySettingsListener: ListenerRegistration? = null
    private var otherSettingsListener: ListenerRegistration? = null

    private var currentUid = ""
    private var otherUid = ""
    private var otherName = ""
    private var otherEmail = ""
    private var chatId = ""

    private var replyingTo: ChatMessage? = null

    private var myReadReceiptsEnabled = true
    private var myTypingEnabled = true

    private var otherTypingEnabled = true
    private var otherShowOnlineStatus = true
    private var otherShowLastSeen = true

    private var chatSessionStarted = false

    private var latestPresenceStatus: PresenceStatus? = null

    private val typingHandler = Handler(Looper.getMainLooper())
    private var typingRunnable: Runnable? = null
    private var typingActive = false

    private val typingTextWatcher = object : TextWatcher {

        override fun beforeTextChanged(
            s: CharSequence?,
            start: Int,
            count: Int,
            after: Int
        ) = Unit

        override fun onTextChanged(
            s: CharSequence?,
            start: Int,
            before: Int,
            count: Int
        ) {
            updateMyTypingStatus(!s.isNullOrBlank())
        }

        override fun afterTextChanged(s: Editable?) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            finish()
            return
        }

        currentUid = currentUser.uid

        otherUid = intent.getStringExtra("otherUserUid").orEmpty()
        otherName = intent.getStringExtra("otherUserName").orEmpty()
        otherEmail = intent.getStringExtra("otherUserEmail").orEmpty()

        if (otherUid.isBlank() || otherUid == currentUid) {
            Toast.makeText(
                this,
                "Invalid chat user.",
                Toast.LENGTH_SHORT
            ).show()

            finish()
            return
        }

        binding.tvChatName.text = otherName
        binding.tvChatEmail.text = otherEmail

        binding.tvChatStatus.text = "Checking status..."
        binding.tvChatStatusDot.backgroundTintList =
            ColorStateList.valueOf(Color.GRAY)

        binding.tvTypingIndicator.visibility = View.GONE
        binding.layoutReplyPreview.visibility = View.GONE

        chatId = ChatRepository().createChatId(
            currentUid,
            otherUid
        )

        viewModel = ViewModelProvider(this)[ChatViewModel::class.java]

        adapter = MessageAdapter(
            chatId = chatId,
            currentUid = currentUid,
            onMessageLongClick = { message ->
                showMessageOptions(message)
            },
            onReactionClick = { message ->
                showReactionPicker(message)
            }
        )

        binding.rvMessages.layoutManager =
            LinearLayoutManager(this).apply {
                stackFromEnd = true
            }

        binding.rvMessages.adapter = adapter

        observeMessages()

        binding.etMessage.addTextChangedListener(typingTextWatcher)

        binding.btnSend.setOnClickListener {
            sendMessage()
        }

        binding.btnCancelReply.setOnClickListener {
            clearReply()
        }
    }

    private fun observeMessages() {

        viewModel.messages.observe(this) { messages ->

            adapter.submitList(messages)

            binding.tvEmptyMessages.visibility =
                if (messages.isEmpty()) View.VISIBLE else View.GONE

            if (messages.isNotEmpty()) {
                binding.rvMessages.scrollToPosition(messages.size - 1)
            }
        }

        viewModel.error.observe(this) { error ->

            if (!error.isNullOrBlank()) {
                Toast.makeText(
                    this,
                    error,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun sendMessage() {

        val text = binding.etMessage.text.toString().trim()

        if (text.isEmpty()) {
            binding.etMessage.error = "Write a message"
            return
        }

        stopMyTypingStatus()
        binding.btnSend.isEnabled = false

        val reply = replyingTo

        viewModel.sendMessage(
            chatId = chatId,
            participants = listOf(currentUid, otherUid),
            senderId = currentUid,
            text = text,
            replyToMessageId = reply?.id.orEmpty(),
            replyToText = reply?.text.orEmpty(),
            replyToSenderId = reply?.senderId.orEmpty()
        ) { success, error ->

            runOnUiThread {

                binding.btnSend.isEnabled = true

                if (success) {
                    binding.etMessage.text.clear()
                    clearReply()
                    stopMyTypingStatus()
                } else {
                    Toast.makeText(
                        this,
                        error ?: "Message sending failed.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // Message options
    private fun showMessageOptions(message: ChatMessage) {

        val options = if (message.senderId == currentUid) {
            arrayOf(
                "Reply",
                "Forward",
                "React",
                "Edit Message",
                "Delete Message"
            )
        } else {
            arrayOf("Reply", "Forward", "React")
        }

        AlertDialog.Builder(this)
            .setTitle("Message Options")
            .setItems(options) { _, which ->

                when (options[which]) {
                    "Reply" -> setReply(message)
                    "Forward" -> showForwardUserPicker(message)
                    "React" -> showReactionPicker(message)
                    "Edit Message" -> showEditMessageDialog(message)
                    "Delete Message" -> showDeleteMessageDialog(message)
                }
            }
            .show()
    }

    // Emoji picker
    private fun showReactionPicker(message: ChatMessage) {

        val emojis = arrayOf(
            "❤️",
            "👍",
            "😂",
            "😮",
            "😢",
            "🙏",
            "🔥",
            "👏",
            "😍",
            "😡",
            "🎉",
            "👎"
        )

        AlertDialog.Builder(this)
            .setTitle("Choose a reaction")
            .setItems(emojis) { _, index ->

                reactionRepository.setReaction(
                    chatId = chatId,
                    messageId = message.id,
                    userId = currentUid,
                    emoji = emojis[index]
                ) { success, error ->

                    runOnUiThread {

                        if (!success) {
                            Toast.makeText(
                                this,
                                error ?: "Could not add reaction.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            .setNeutralButton("Remove my reaction") { _, _ ->

                reactionRepository.setReaction(
                    chatId = chatId,
                    messageId = message.id,
                    userId = currentUid,
                    emoji = "REMOVE"
                ) { success, error ->

                    runOnUiThread {

                        if (!success) {
                            Toast.makeText(
                                this,
                                error ?: "Could not remove reaction.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // Reply
    private fun setReply(message: ChatMessage) {

        replyingTo = message

        val sender = if (message.senderId == currentUid) {
            "yourself"
        } else {
            otherName
        }

        binding.tvReplyPreview.text =
            "Replying to $sender: ${message.text}"

        binding.layoutReplyPreview.visibility = View.VISIBLE
        binding.etMessage.requestFocus()
    }

    private fun clearReply() {

        replyingTo = null

        binding.layoutReplyPreview.visibility = View.GONE
        binding.tvReplyPreview.text = ""
    }

    // Forward user picker
    private fun showForwardUserPicker(message: ChatMessage) {

        userRepository.getUsers(
            currentUid = currentUid,

            onSuccess = { users ->

                runOnUiThread {

                    if (isFinishing || isDestroyed) return@runOnUiThread

                    if (users.isEmpty()) {
                        Toast.makeText(
                            this,
                            "No users available to forward.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@runOnUiThread
                    }

                    val labels = users.map {
                        "${it.name} (${it.email})"
                    }.toTypedArray()

                    AlertDialog.Builder(this)
                        .setTitle("Forward to")
                        .setItems(labels) { _, index ->
                            forwardMessageTo(message, users[index])
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },

            onError = { error ->
                runOnUiThread {
                    Toast.makeText(
                        this,
                        error,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    // Forward message
    private fun forwardMessageTo(
        message: ChatMessage,
        target: ChatUser
    ) {

        val targetChatId = ChatRepository().createChatId(
            currentUid,
            target.uid
        )

        viewModel.sendMessage(
            chatId = targetChatId,
            participants = listOf(currentUid, target.uid),
            senderId = currentUid,
            text = message.text,
            forwarded = true,
            forwardedFromSenderId = message.senderId
        ) { success, error ->

            runOnUiThread {

                Toast.makeText(
                    this,
                    if (success) {
                        "Message forwarded to ${target.name}."
                    } else {
                        error ?: "Forward failed."
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Edit message
    private fun showEditMessageDialog(message: ChatMessage) {

        val editText = EditText(this).apply {
            setText(message.text)
            setSelection(text.length)
            hint = "Enter new message"
            maxLines = 5
            setPadding(40, 25, 40, 25)
        }

        AlertDialog.Builder(this)
            .setTitle("Edit Message")
            .setView(editText)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Update", null)
            .create()
            .apply {

                setOnShowListener {

                    getButton(AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener {

                            val newText = editText.text.toString().trim()

                            if (newText.isEmpty()) {
                                editText.error = "Message cannot be empty"
                                return@setOnClickListener
                            }

                            if (newText.length > 4000) {
                                editText.error = "Maximum 4000 characters"
                                return@setOnClickListener
                            }

                            viewModel.editMessage(
                                chatId,
                                message.id,
                                currentUid,
                                newText
                            ) { success, error ->

                                runOnUiThread {
                                    Toast.makeText(
                                        this@ChatActivity,
                                        if (success) {
                                            "Message updated."
                                        } else {
                                            error ?: "Message update failed."
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }

                            dismiss()
                        }
                }

                show()
            }
    }

    // Delete message
    private fun showDeleteMessageDialog(message: ChatMessage) {

        AlertDialog.Builder(this)
            .setTitle("Delete Message")
            .setMessage("Are you sure you want to delete this message?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->

                viewModel.deleteMessage(
                    chatId,
                    message.id
                ) { success, error ->

                    runOnUiThread {
                        Toast.makeText(
                            this@ChatActivity,
                            if (success) {
                                "Message deleted."
                            } else {
                                error ?: "Message deletion failed."
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .show()
    }

    // Presence
    private fun startPresenceListener() {

        if (presenceListener != null || otherUid.isBlank()) return

        presenceListener = presenceRepository.listenToUserStatus(
            uid = otherUid,

            onStatusChanged = { status ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        updatePresenceUI(status)
                    }
                }
            },

            onError = { error ->
                android.util.Log.e(
                    "ChatActivity",
                    "Presence error: $error"
                )
            }
        )
    }

    private fun updatePresenceUI(status: PresenceStatus) {

        latestPresenceStatus = status

        if (status.online && otherShowOnlineStatus) {

            binding.tvChatStatus.text = "Online"

            binding.tvChatStatusDot.backgroundTintList =
                ColorStateList.valueOf(
                    Color.parseColor("#4CAF50")
                )

        } else if (
            !status.online &&
            otherShowLastSeen &&
            status.lastSeen > 0L
        ) {

            binding.tvChatStatus.text =
                "Last seen: ${formatLastSeen(status.lastSeen)}"

            binding.tvChatStatusDot.backgroundTintList =
                ColorStateList.valueOf(Color.LTGRAY)

        } else {

            binding.tvChatStatus.text = "Offline"

            binding.tvChatStatusDot.backgroundTintList =
                ColorStateList.valueOf(Color.LTGRAY)
        }
    }

    private fun formatLastSeen(timestamp: Long): String {

        return SimpleDateFormat(
            "dd MMM, hh:mm a",
            Locale.getDefault()
        ).format(Date(timestamp))
    }

    private fun stopPresenceListener() {

        presenceListener?.let {
            presenceRepository.removeStatusListener(otherUid, it)
        }

        presenceListener = null
    }

    // Typing
    private fun startTypingListener() {

        if (
            typingListener != null ||
            otherUid.isBlank() ||
            !otherTypingEnabled
        ) return

        typingListener = typingRepository.listenTypingStatus(
            chatId = chatId,
            otherUid = otherUid,

            onTypingChanged = { isTyping ->

                runOnUiThread {

                    if (!isFinishing && !isDestroyed) {

                        binding.tvTypingIndicator.visibility =
                            if (isTyping && otherTypingEnabled) {
                                View.VISIBLE
                            } else {
                                View.GONE
                            }

                        binding.tvTypingIndicator.text =
                            if (isTyping && otherTypingEnabled) {
                                "$otherName is typing..."
                            } else {
                                ""
                            }
                    }
                }
            },

            onError = { error ->
                android.util.Log.e(
                    "ChatActivity",
                    "Typing listener error: $error"
                )
            }
        )
    }

    private fun stopTypingListener() {

        typingListener?.let {
            typingRepository.removeTypingListener(
                chatId,
                otherUid,
                it
            )
        }

        typingListener = null
        binding.tvTypingIndicator.visibility = View.GONE
    }

    private fun updateMyTypingStatus(isTyping: Boolean) {

        if (chatId.isBlank() || currentUid.isBlank()) return

        if (!myTypingEnabled) {
            stopMyTypingStatus()
            return
        }

        typingRunnable?.let {
            typingHandler.removeCallbacks(it)
        }

        if (isTyping) {

            if (!typingActive) {
                typingRepository.setTypingStatus(
                    chatId,
                    currentUid,
                    true
                )

                typingActive = true
            }

            typingRunnable = Runnable {
                stopMyTypingStatus()
            }

            typingHandler.postDelayed(
                typingRunnable!!,
                1500L
            )

        } else {
            stopMyTypingStatus()
        }
    }

    private fun stopMyTypingStatus() {

        typingRunnable?.let {
            typingHandler.removeCallbacks(it)
        }

        typingRunnable = null

        if (typingActive) {
            typingRepository.clearTypingStatus(
                chatId,
                currentUid
            )

            typingActive = false
        }
    }

    // Privacy Settings listeners
    private fun startPrivacySettingsListeners() {

        mySettingsListener?.remove()
        otherSettingsListener?.remove()

        mySettingsListener = userSettingsRepository.listenSettings(
            uid = currentUid,

            onChanged = { settings ->

                runOnUiThread {

                    if (isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }

                    myReadReceiptsEnabled = settings.readReceipts
                    myTypingEnabled = settings.typingIndicator

                    if (!myTypingEnabled) {
                        stopMyTypingStatus()
                    }

                    if (!chatSessionStarted) {

                        viewModel.startListening(
                            chatId = chatId,
                            currentUid = currentUid,
                            readReceiptsEnabled = settings.readReceipts
                        )

                        chatSessionStarted = true

                    } else {

                        viewModel.setReadReceiptsEnabled(
                            settings.readReceipts
                        )
                    }
                }
            },

            onError = { error ->

                android.util.Log.e(
                    "ChatActivity",
                    "My settings error: $error"
                )

                runOnUiThread {

                    if (!chatSessionStarted && !isFinishing && !isDestroyed) {

                        viewModel.startListening(
                            chatId = chatId,
                            currentUid = currentUid,
                            readReceiptsEnabled = true
                        )

                        chatSessionStarted = true
                    }
                }
            }
        )

        otherSettingsListener = userSettingsRepository.listenSettings(
            uid = otherUid,

            onChanged = { settings ->

                runOnUiThread {

                    if (isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }

                    otherTypingEnabled = settings.typingIndicator
                    otherShowOnlineStatus = settings.showOnlineStatus
                    otherShowLastSeen = settings.showLastSeen

                    latestPresenceStatus?.let {
                        updatePresenceUI(it)
                    }

                    if (otherTypingEnabled) {
                        startTypingListener()
                    } else {
                        stopTypingListener()
                    }
                }
            },

            onError = { error ->

                android.util.Log.e(
                    "ChatActivity",
                    "Other settings error: $error"
                )
            }
        )
    }

    override fun onStart() {
        super.onStart()

        if (otherUid.isNotBlank()) {
            startPresenceListener()
            startPrivacySettingsListeners()
        }
    }

    override fun onStop() {

        stopMyTypingStatus()
        stopPresenceListener()
        stopTypingListener()

        mySettingsListener?.remove()
        mySettingsListener = null

        otherSettingsListener?.remove()
        otherSettingsListener = null

        chatSessionStarted = false

        if (::viewModel.isInitialized) {
            viewModel.stopListening()
        }

        super.onStop()
    }

    override fun onDestroy() {

        stopMyTypingStatus()

        binding.etMessage.removeTextChangedListener(
            typingTextWatcher
        )

        super.onDestroy()
    }
}
