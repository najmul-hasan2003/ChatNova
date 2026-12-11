package com.example.chatnova.ui.users

import android.content.res.ColorStateList
import android.graphics.Color
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.model.PresenceStatus
import com.example.chatnova.data.repository.PresenceRepository
import com.example.chatnova.data.repository.UserPrivacySettings
import com.example.chatnova.data.repository.UserSettingsRepository
import com.example.chatnova.databinding.ItemUserBinding
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UserAdapter(
    private val currentUid: String,
    private val onDisplayListChanged: (Int) -> Unit = {},
    private val onUserClick: (ChatUser) -> Unit
) : RecyclerView.Adapter<UserAdapter.UserViewHolder>() {

    private val users = mutableListOf<ChatUser>()
    private val sourceUsers = mutableListOf<ChatUser>()
    private var recentChatsOnly = true

    private val presenceRepository = PresenceRepository()
    private val userSettingsRepository = UserSettingsRepository()
    private val firestore = FirebaseFirestore.getInstance()

    private val statusMap = mutableMapOf<String, PresenceStatus>()
    private val unreadCountMap = mutableMapOf<String, Int>()
    private val hasChatMap = mutableMapOf<String, Boolean>()
    private val latestMessageMap = mutableMapOf<String, String>()
    private val latestMessageTimeMap = mutableMapOf<String, Long>()

    private val privacySettingsMap =
        mutableMapOf<String, UserPrivacySettings>()

    private val presenceListeners =
        mutableMapOf<String, ValueEventListener>()

    private val chatDocumentListeners =
        mutableMapOf<String, ListenerRegistration>()

    private val unreadMessageListeners =
        mutableMapOf<String, ListenerRegistration>()

    private val privacySettingsListeners =
        mutableMapOf<String, ListenerRegistration>()

    inner class UserViewHolder(
        val binding: ItemUserBinding
    ) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): UserViewHolder {

        val binding = ItemUserBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )

        return UserViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: UserViewHolder,
        position: Int
    ) {

        val user = users[position]
        val binding = holder.binding

        binding.tvUserName.text = user.name
        binding.tvUserEmail.text = latestMessageMap[user.uid]
            ?.takeIf { it.isNotBlank() } ?: user.email
        val lastMessageTime = latestMessageTimeMap[user.uid] ?: 0L
        binding.tvUserLastMessageTime.visibility =
            if (recentChatsOnly && lastMessageTime > 0L) View.VISIBLE else View.GONE
        if (lastMessageTime > 0L) {
            val pattern = if (isToday(lastMessageTime)) "hh:mm a" else "dd MMM"
            binding.tvUserLastMessageTime.text = SimpleDateFormat(
                pattern,
                Locale.getDefault()
            ).format(Date(lastMessageTime))
        }

        binding.tvUserInitial.text =
            user.name.trim()
                .firstOrNull()
                ?.uppercaseChar()
                ?.toString() ?: "?"

        binding.root.setOnClickListener {
            onUserClick(user)
        }

        // Presence status
        val status = statusMap[user.uid]

        if (status == null) {
            binding.tvUserStatus.text = "Checking status..."
            setDotColor(binding.tvUserStatusDot, Color.GRAY)
        } else {
            showStatus(binding, user.uid, status)
        }

        // Unread message count
        showUnreadCount(binding, user.uid)

        startStatusListener(user.uid)
        startPrivacySettingsListener(user.uid)
        startUnreadListener(user.uid)
    }

    // ------------------------------------
    // ONLINE / OFFLINE PRESENCE
    // ------------------------------------

    private fun startStatusListener(uid: String) {

        if (presenceListeners.containsKey(uid)) return

        val listener = presenceRepository.listenToUserStatus(
            uid = uid,

            onStatusChanged = { status ->

                statusMap[uid] = status

                val index = users.indexOfFirst {
                    it.uid == uid
                }

                if (index != -1) {
                    notifyItemChanged(index)
                }
            },

            onError = { error ->
                Log.e("UserAdapter", "Presence error: $error")
            }
        )

        presenceListeners[uid] = listener
    }

    private fun showStatus(
        binding: ItemUserBinding,
        uid: String,
        status: PresenceStatus
    ) {

        val privacy =
            privacySettingsMap[uid] ?: UserPrivacySettings()

        if (status.online && privacy.showOnlineStatus) {

            binding.tvUserStatus.text = "Online"

            setDotColor(
                binding.tvUserStatusDot,
                Color.parseColor("#16A34A")
            )

        } else if (
            !status.online &&
            privacy.showLastSeen &&
            status.lastSeen > 0L
        ) {

            binding.tvUserStatus.text =
                "Last seen: ${formatLastSeen(status.lastSeen)}"

            setDotColor(
                binding.tvUserStatusDot,
                Color.GRAY
            )

        } else {

            binding.tvUserStatus.text = "Offline"

            setDotColor(
                binding.tvUserStatusDot,
                Color.GRAY
            )
        }
    }

    private fun startPrivacySettingsListener(uid: String) {

        if (privacySettingsListeners.containsKey(uid)) return

        val listener = userSettingsRepository.listenSettings(
            uid = uid,

            onChanged = { settings ->

                privacySettingsMap[uid] = settings

                val index = users.indexOfFirst {
                    it.uid == uid
                }

                if (index != -1) {
                    notifyItemChanged(index)
                }
            },

            onError = { error ->
                Log.e(
                    "UserAdapter",
                    "Privacy settings error: $error"
                )
            }
        )

        privacySettingsListeners[uid] = listener
    }

    private fun setDotColor(view: View, color: Int) {
        view.backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun isToday(timestamp: Long): Boolean {
        val now = java.util.Calendar.getInstance()
        val messageDate = java.util.Calendar.getInstance().apply {
            timeInMillis = timestamp
        }
        return now.get(java.util.Calendar.YEAR) == messageDate.get(java.util.Calendar.YEAR) &&
            now.get(java.util.Calendar.DAY_OF_YEAR) == messageDate.get(java.util.Calendar.DAY_OF_YEAR)
    }

    private fun formatLastSeen(timestamp: Long): String {

        val formatter = SimpleDateFormat(
            "dd MMM, hh:mm a",
            Locale.getDefault()
        )

        return formatter.format(Date(timestamp))
    }

    // ------------------------------------
    // UNREAD MESSAGE COUNT
    // ------------------------------------

    private fun createChatId(otherUid: String): String {

        val sortedUids = listOf(
            currentUid,
            otherUid
        ).sorted()

        return "chat_${sortedUids[0]}_${sortedUids[1]}"
    }

    private fun startUnreadListener(otherUid: String) {

        if (chatDocumentListeners.containsKey(otherUid)) return

        val chatId = createChatId(otherUid)

        val chatRef = firestore.collection("chats")
            .document(chatId)

        // First listen to chat document.
        // This avoids reading messages from a chat that does not exist.
        val chatListener = chatRef.addSnapshotListener { document, error ->

            if (error != null) {
                Log.e(
                    "UserAdapter",
                    "Chat listener error: ${error.message}"
                )
                return@addSnapshotListener
            }

            if (document != null && document.exists()) {

                val participants =
                    document.get("participants") as? List<*>

                if (participants?.contains(currentUid) == true) {
                    hasChatMap[otherUid] = true
                    startMessagesUnreadListener(otherUid, chatId)
                } else {
                    hasChatMap[otherUid] = false
                }
                applyDisplayList()

            } else {

                unreadMessageListeners[otherUid]?.remove()
                unreadMessageListeners.remove(otherUid)

                unreadCountMap[otherUid] = 0
                hasChatMap[otherUid] = false
                latestMessageMap.remove(otherUid)
                latestMessageTimeMap.remove(otherUid)
                applyDisplayList()
            }
        }

        chatDocumentListeners[otherUid] = chatListener
    }

    private fun startMessagesUnreadListener(
        otherUid: String,
        chatId: String
    ) {

        if (unreadMessageListeners.containsKey(otherUid)) return

        val listener = firestore.collection("chats")
            .document(chatId)
            .collection("messages")
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    Log.e(
                        "UserAdapter",
                        "Unread message listener error: ${error.message}"
                    )
                    return@addSnapshotListener
                }

                val messages = snapshot?.documents.orEmpty()
                val unreadCount = messages.count { message ->
                    val senderId = message.getString("senderId")
                    val seen = message.getBoolean("seen") ?: false
                    senderId == otherUid && !seen
                }
                val latestMessage = messages.maxByOrNull {
                    it.getLong("timestamp") ?: 0L
                }
                latestMessageMap[otherUid] =
                    latestMessage?.getString("text").orEmpty()
                latestMessageTimeMap[otherUid] =
                    latestMessage?.getLong("timestamp") ?: 0L

                unreadCountMap[otherUid] = unreadCount
                applyDisplayList()
            }

        unreadMessageListeners[otherUid] = listener
    }

    private fun showUnreadCount(
        binding: ItemUserBinding,
        uid: String
    ) {

        val count = unreadCountMap[uid] ?: 0

        if (count > 0) {

            binding.tvUnreadCount.text =
                if (count > 99) "99+" else count.toString()

            binding.tvUnreadCount.visibility = View.VISIBLE

        } else {

            binding.tvUnreadCount.visibility = View.GONE
        }
    }

    private fun updateUnreadRow(uid: String) {

        val index = users.indexOfFirst {
            it.uid == uid
        }

        if (index != -1) {
            notifyItemChanged(index)
        }
    }

    // ------------------------------------
    // LIST MANAGEMENT
    // ------------------------------------

    override fun getItemCount(): Int = users.size

    fun submitList(newUsers: List<ChatUser>) {

        val newUids = newUsers.map { it.uid }.toSet()

        val removedUids = (
                presenceListeners.keys +
                        chatDocumentListeners.keys +
                        unreadMessageListeners.keys +
                        privacySettingsListeners.keys
                ).filter {
                it !in newUids
            }.toSet()

        removedUids.forEach { uid ->

            presenceListeners[uid]?.let { listener ->
                presenceRepository.removeStatusListener(
                    uid,
                    listener
                )
            }

            presenceListeners.remove(uid)

            chatDocumentListeners[uid]?.remove()
            chatDocumentListeners.remove(uid)

            unreadMessageListeners[uid]?.remove()
            unreadMessageListeners.remove(uid)

            privacySettingsListeners[uid]?.remove()
            privacySettingsListeners.remove(uid)

            statusMap.remove(uid)
            unreadCountMap.remove(uid)
            privacySettingsMap.remove(uid)
        }

        sourceUsers.clear()
        sourceUsers.addAll(newUsers)

        newUsers.forEach { user ->
            startUnreadListener(user.uid)
        }

        applyDisplayList()
    }

    fun setRecentChatsOnly(enabled: Boolean) {
        recentChatsOnly = enabled
        applyDisplayList()
    }

    private fun applyDisplayList() {
        val displayedUsers = sourceUsers
            .filter { !recentChatsOnly || hasChatMap[it.uid] == true }
            .let { candidates ->
                if (recentChatsOnly) {
                    candidates.sortedByDescending { latestMessageTimeMap[it.uid] ?: 0L }
                } else {
                    candidates
                }
            }
        users.clear()
        users.addAll(displayedUsers)
        notifyDataSetChanged()
        onDisplayListChanged(users.size)
    }

    override fun onDetachedFromRecyclerView(
        recyclerView: RecyclerView
    ) {
        super.onDetachedFromRecyclerView(recyclerView)

        presenceListeners.forEach { (uid, listener) ->
            presenceRepository.removeStatusListener(
                uid,
                listener
            )
        }

        presenceListeners.clear()

        chatDocumentListeners.values.forEach {
            it.remove()
        }

        chatDocumentListeners.clear()

        unreadMessageListeners.values.forEach {
            it.remove()
        }

        unreadMessageListeners.clear()

        privacySettingsListeners.values.forEach {
            it.remove()
        }

        privacySettingsListeners.clear()

        statusMap.clear()
        unreadCountMap.clear()
        hasChatMap.clear()
        latestMessageMap.clear()
        latestMessageTimeMap.clear()
        privacySettingsMap.clear()
        sourceUsers.clear()
        users.clear()
    }
}
