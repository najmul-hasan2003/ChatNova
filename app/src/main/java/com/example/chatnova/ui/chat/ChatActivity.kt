package com.example.chatnova.ui.chat

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.PopupMenu
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatnova.LocalFeaturePreferences
import com.example.chatnova.ThemePalette
import com.example.chatnova.data.model.ChatMessage
import com.bumptech.glide.Glide
import com.example.chatnova.data.network.InternetConnectivityMonitor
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
import com.example.chatnova.ui.settings.SettingsActivity
import com.google.android.material.snackbar.Snackbar
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var viewModel: ChatViewModel
    private lateinit var adapter: MessageAdapter

    private val presenceRepository = PresenceRepository()
    private val typingRepository = TypingRepository()
    private val userRepository = UserRepository()
    private val reactionRepository = ReactionRepository()
    private val userSettingsRepository = UserSettingsRepository()

    private var presenceListener: ValueEventListener? = null
    private var typingListener: ListenerRegistration? = null

    private var mySettingsListener: ListenerRegistration? = null

    private var currentUid = ""
    private var otherUid = ""
    private var otherName = ""
    private var otherEmail = ""
    private var chatId = ""

    private var replyingTo: ChatMessage? = null

    private var myReadReceiptsEnabled = true
    private var myTypingEnabled = true


    private var chatSessionStarted = false

    private var latestPresenceStatus: PresenceStatus? = null
    private lateinit var internetMonitor: InternetConnectivityMonitor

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
        applyLocalChatAppearance()
        internetMonitor = InternetConnectivityMonitor(this) { connected ->
            binding.tvInternetBanner.visibility =
                if (connected) View.GONE else View.VISIBLE
            binding.tvInternetBanner.text =
                if (connected) "" else "No internet connection"
        }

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
        binding.tvChatInitial.text = otherName.trim()
            .firstOrNull()
            ?.uppercaseChar()
            ?.toString() ?: "U"

        loadOtherUserProfileAvatar(otherUid)

        binding.tvChatStatus.text = "Checking status..."
        binding.tvChatStatusDot.backgroundTintList =
            ColorStateList.valueOf(Color.GRAY)

        binding.tvTypingIndicator.visibility = View.GONE
        binding.layoutReplyPreview.visibility = View.GONE

        chatId = ChatRepository().createChatId(
            currentUid,
            otherUid
        )
        ChatRepository().ensureChatExists(
            chatId,
            listOf(currentUid, otherUid)
        ) { allowed, error ->
            if (!allowed) runOnUiThread {
                Toast.makeText(
                    this,
                    error ?: "You need to accept a contact request before starting a conversation.",
                    Toast.LENGTH_LONG
                ).show()
                finish()
            }
        }

        viewModel = ViewModelProvider(this)[ChatViewModel::class.java]

        adapter = MessageAdapter(
            chatId = chatId,
            currentUid = currentUid,
            messageTextScale = LocalFeaturePreferences.messageTextScale(this),
            outgoingBubbleBackground = LocalFeaturePreferences.chatSentBubbleDrawable(this),
            incomingBubbleBackground = LocalFeaturePreferences.chatReceivedBubbleDrawable(this),
            onMessageLongClick = { message ->
                showMessageOptions(message)
            },
            onReactionClick = { message ->
                showReactionPicker(message)
            },
            onReceivedSwipeReply = { message ->
                setReply(message)
            }
        )

        binding.rvMessages.layoutManager =
            LinearLayoutManager(this).apply {
                stackFromEnd = true
            }

        binding.rvMessages.adapter = adapter

        observeMessages()

        binding.etMessage.addTextChangedListener(typingTextWatcher)

        binding.btnBackChat.setOnClickListener { finish() }
        binding.btnSearchMessages.setOnClickListener { showChatMenu(it) }

        binding.btnSend.setOnClickListener {
            sendMessage()
        }
        binding.etMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else {
                false
            }
        }

        binding.btnCancelReply.setOnClickListener {
            clearReply()
        }

        binding.btnUnpinMessage.setOnClickListener {
            LocalFeaturePreferences.unpinMessage(this, chatId)
            updatePinnedMessageBanner(emptyList())
        }
    }

    private fun observeMessages() {

        viewModel.messages.observe(this) { messages ->

            adapter.submitList(messages)
            updatePinnedMessageBanner(messages)

            binding.tvEmptyMessages.text =
                if (messages.isEmpty()) "Start your conversation" else "No matching messages"
            binding.tvEmptyMessages.visibility =
                if (adapter.itemCount == 0) View.VISIBLE else View.GONE

            if (adapter.itemCount > 0) {
                binding.rvMessages.scrollToPosition(adapter.itemCount - 1)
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

    private fun showChatMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val notificationsMuted =
            LocalFeaturePreferences.muteMessageNotifications(this)

        popup.menu.add("Search messages").setOnMenuItemClickListener {
            showMessageSearch()
            true
        }
        popup.menu.add(
            if (notificationsMuted) "Unmute notifications" else "Mute notifications"
        ).setOnMenuItemClickListener {
            LocalFeaturePreferences.setMuteMessageNotifications(
                this,
                !notificationsMuted
            )
            Toast.makeText(
                this,
                if (notificationsMuted) "Chat notifications unmuted."
                else "Chat notifications muted.",
                Toast.LENGTH_SHORT
            ).show()
            true
        }
        popup.menu.add("Appearance & wallpapers").setOnMenuItemClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        popup.show()
    }

    private fun showMessageSearch() {
        val searchInput = EditText(this).apply {
            hint = "Search messages"
            isSingleLine = true
            setPadding(48, 16, 48, 16)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Search in chat")
            .setView(searchInput)
            .setNegativeButton("Close", null)
            .create()

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val matchCount = adapter.filterMessages(s?.toString().orEmpty())
                binding.tvEmptyMessages.text =
                    if (s.isNullOrBlank()) "Start your conversation" else "No matching messages"
                binding.tvEmptyMessages.visibility =
                    if (matchCount == 0) View.VISIBLE else View.GONE
                if (matchCount > 0) {
                    binding.rvMessages.scrollToPosition(matchCount - 1)
                }
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })

        dialog.setOnDismissListener {
            val messageCount = adapter.filterMessages("")
            binding.tvEmptyMessages.text = "Start your conversation"
            binding.tvEmptyMessages.visibility =
                if (messageCount == 0) View.VISIBLE else View.GONE
            if (messageCount > 0) {
                binding.rvMessages.scrollToPosition(messageCount - 1)
            }
        }
        dialog.show()
    }

    private fun sendMessage() {

        val text = binding.etMessage.text.toString().trim()

        if (text.isEmpty()) {
            binding.etMessage.error = "Write a message"
            return
        }

        stopMyTypingStatus()
        binding.btnSend.isEnabled = false
        binding.btnSend.alpha = 0.55f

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
                binding.btnSend.alpha = 1f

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
                    Snackbar.make(
                        binding.root,
                        "Message not sent. Your text is still here.",
                        Snackbar.LENGTH_LONG
                    ).setAction("Retry") {
                        sendMessage()
                    }.show()
                }
            }
        }
    }

    private fun applyLocalChatAppearance() {
        binding.root.setBackgroundResource(
            LocalFeaturePreferences.chatWallpaperDrawable(this)
        )
        ThemePalette.applyComponents(this, binding.root)
    }

    private fun updatePinnedMessageBanner(messages: List<ChatMessage>) {
        val pinnedId = LocalFeaturePreferences.pinnedMessageId(this, chatId)
        if (pinnedId.isBlank()) {
            binding.layoutPinnedMessage.visibility = View.GONE
            return
        }

        val preview = LocalFeaturePreferences.pinnedMessageText(this, chatId)
        binding.layoutPinnedMessage.visibility = View.VISIBLE
        binding.tvPinnedMessage.text = "Pinned on this device · $preview"
        binding.tvPinnedMessage.setOnClickListener {
            adapter.filterMessages("")
            val position = messages.indexOfFirst { it.id == pinnedId }
            if (position >= 0) binding.rvMessages.scrollToPosition(position)
        }
    }

    private fun toggleLocalPin(message: ChatMessage) {
        val currentlyPinned =
            LocalFeaturePreferences.pinnedMessageId(this, chatId) == message.id
        if (currentlyPinned) {
            LocalFeaturePreferences.unpinMessage(this, chatId)
            Toast.makeText(this, "Message unpinned on this device.", Toast.LENGTH_SHORT).show()
        } else {
            LocalFeaturePreferences.pinMessage(this, chatId, message.id, message.text)
            Toast.makeText(this, "Message pinned on this device.", Toast.LENGTH_SHORT).show()
        }
        updatePinnedMessageBanner(viewModel.messages.value.orEmpty())
    }

    // Own messages keep the existing actions. Holding a received message opens
    // quick reactions plus Copy/Delete.
    private fun showMessageOptions(message: ChatMessage) {
        if (message.senderId == currentUid) {
            val pinAction = if (
                LocalFeaturePreferences.pinnedMessageId(this, chatId) == message.id
            ) "Unpin from this device" else "Pin on this device"
            val options = arrayOf(
                "Reply",
                "Forward",
                "React",
                "Edit Message",
                "Delete Message",
                pinAction
            )
            AlertDialog.Builder(this)
                .setTitle("Message Options")
                .setItems(options) { _, which ->
                    when (options[which]) {
                        "Reply" -> setReply(message)
                        "Forward" -> showForwardUserPicker(message)
                        "React" -> showReactionPicker(message)
                        "Edit Message" -> showEditMessageDialog(message)
                        "Delete Message" -> showDeleteMessageDialog(message)
                        "Pin on this device",
                        "Unpin from this device" -> toggleLocalPin(message)
                    }
                }
                .show()
            return
        }

        val content = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        val reactions = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }
        val emojis = listOf("❤️", "👍", "😂", "😮", "😢", "🙏", "🔥")
        val dialog = AlertDialog.Builder(this)
            .setTitle("React to message")
            .setView(content)
            .create()

        emojis.forEach { emoji ->
            val item = android.widget.TextView(this).apply {
                text = emoji
                textSize = 24f
                gravity = android.view.Gravity.CENTER
                setPadding(5, 12, 5, 12)
                setOnClickListener {
                    reactionRepository.setReaction(chatId, message.id, currentUid, emoji) { success, error ->
                        if (!success) runOnUiThread {
                            Toast.makeText(this@ChatActivity, error ?: "Reaction failed.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    dialog.dismiss()
                }
            }
            reactions.addView(item, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(reactions)

        val actions = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }
        val copy = android.widget.Button(this).apply {
            text = "Copy"
            setOnClickListener {
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Message", message.text))
                Toast.makeText(this@ChatActivity, "Copied", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }
        val forward = android.widget.Button(this).apply {
            text = "Forward"
            setOnClickListener {
                dialog.dismiss()
                showForwardUserPicker(message)
            }
        }
        val delete = android.widget.Button(this).apply {
            text = "Delete"
            setOnClickListener {
                dialog.dismiss()
                showDeleteMessageDialog(message)
            }
        }
        val pin = android.widget.Button(this).apply {
            text = if (
                LocalFeaturePreferences.pinnedMessageId(this@ChatActivity, chatId) == message.id
            ) "Unpin" else "Pin"
            setOnClickListener {
                dialog.dismiss()
                toggleLocalPin(message)
            }
        }
        actions.addView(copy, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(forward, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(pin, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(delete, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(actions)
        dialog.show()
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
            .setTitle("Delete message for everyone?")
            .setMessage("This message will be removed for every participant.")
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

        if (status.online && status.showOnlineStatus) {

            binding.tvChatStatus.text = "Online"

            binding.tvChatStatusDot.backgroundTintList =
                ColorStateList.valueOf(
                    Color.parseColor("#4CAF50")
                )

        } else if (
            !status.online &&
            status.showLastSeen &&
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

        if (typingListener != null || otherUid.isBlank()) return

        typingListener = typingRepository.listenTypingStatus(
            chatId = chatId,
            otherUid = otherUid,

            onTypingChanged = { isTyping ->

                runOnUiThread {

                    if (!isFinishing && !isDestroyed) {

                        binding.tvTypingIndicator.visibility =
                            if (isTyping) {
                                View.VISIBLE
                            } else {
                                View.GONE
                            }

                        binding.tvTypingIndicator.text =
                            if (isTyping) {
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

        typingListener?.let(typingRepository::removeTypingListener)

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

            val typingTask = Runnable {
                stopMyTypingStatus()
            }
            typingRunnable = typingTask
            typingHandler.postDelayed(typingTask, 1500L)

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

    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) applyLocalChatAppearance()
    }

    override fun onStart() {
        super.onStart()
        if (::internetMonitor.isInitialized) internetMonitor.start()

        if (otherUid.isNotBlank()) {
            startPresenceListener()
            startPrivacySettingsListeners()
            startTypingListener()
        }
    }

    override fun onStop() {
        if (::internetMonitor.isInitialized) internetMonitor.stop()

        stopMyTypingStatus()
        stopPresenceListener()
        stopTypingListener()

        mySettingsListener?.remove()
        mySettingsListener = null


        chatSessionStarted = false

        if (::viewModel.isInitialized) {
            viewModel.stopListening()
        }

        super.onStop()
    }

    private fun loadOtherUserProfileAvatar(uid: String) {
        UserRepository().getUserProfile(
            uid = uid,
            onSuccess = { profile ->
                val photoUrl = profile?.photoUrl?.takeIf { it.isNotBlank() } ?: return@getUserProfile
                runOnUiThread {
                    binding.ivChatAvatar.visibility = View.VISIBLE
                    binding.tvChatInitial.visibility = View.GONE
                    Glide.with(this)
                        .load(photoUrl)
                        .circleCrop()
                        .into(binding.ivChatAvatar)
                }
            },
            onError = { _ -> }
        )
    }

    override fun onDestroy() {

        stopMyTypingStatus()

        binding.etMessage.removeTextChangedListener(
            typingTextWatcher
        )

        super.onDestroy()
    }
}
