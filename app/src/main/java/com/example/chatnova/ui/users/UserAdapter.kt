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
import com.example.chatnova.databinding.ItemUserBinding
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UserAdapter(
    private val currentUid: String,
    private val onUserClick: (ChatUser) -> Unit
) : RecyclerView.Adapter<UserAdapter.UserViewHolder>() {

    private val users = mutableListOf<ChatUser>()

    private val presenceRepository = PresenceRepository()
    private val firestore = FirebaseFirestore.getInstance()

    private val statusMap = mutableMapOf<String, PresenceStatus>()
    private val unreadCountMap = mutableMapOf<String, Int>()

    private val presenceListeners =
        mutableMapOf<String, ValueEventListener>()

    private val chatDocumentListeners =
        mutableMapOf<String, ListenerRegistration>()

    private val unreadMessageListeners =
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
        binding.tvUserEmail.text = user.email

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
            showStatus(binding, status)
        }

        // Unread message count
        showUnreadCount(binding, user.uid)

        startStatusListener(user.uid)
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
        status: PresenceStatus
    ) {

        if (status.online) {

            binding.tvUserStatus.text = "Online"

            setDotColor(
                binding.tvUserStatusDot,
                Color.parseColor("#16A34A")
            )

        } else {

            binding.tvUserStatus.text =
                if (status.lastSeen > 0L) {
                    "Last seen: ${formatLastSeen(status.lastSeen)}"
                } else {
                    "Offline"
                }

            setDotColor(binding.tvUserStatusDot, Color.GRAY)
        }
    }

    private fun setDotColor(view: View, color: Int) {
        view.backgroundTintList = ColorStateList.valueOf(color)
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
        val sortedUids = listOf(currentUid, otherUid).sorted()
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
                Log.e("UserAdapter", "Chat listener error: ${error.message}")
                return@addSnapshotListener
            }

            if (document != null && document.exists()) {

                val participants =
                    document.get("participants") as? List<*>

                if (participants?.contains(currentUid) == true) {
                    startMessagesUnreadListener(otherUid, chatId)
                }

            } else {

                unreadMessageListeners[otherUid]?.remove()
                unreadMessageListeners.remove(otherUid)

                unreadCountMap[otherUid] = 0
                updateUnreadRow(otherUid)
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

                val unreadCount = snapshot?.documents?.count { message ->

                    val senderId = message.getString("senderId")
                    val seen = message.getBoolean("seen") ?: false

                    senderId == otherUid && !seen

                } ?: 0

                unreadCountMap[otherUid] = unreadCount
                updateUnreadRow(otherUid)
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
                        unreadMessageListeners.keys
                ).filter { it !in newUids }.toSet()

        removedUids.forEach { uid ->

            presenceListeners[uid]?.let { listener ->
                presenceRepository.removeStatusListener(uid, listener)
            }

            presenceListeners.remove(uid)

            chatDocumentListeners[uid]?.remove()
            chatDocumentListeners.remove(uid)

            unreadMessageListeners[uid]?.remove()
            unreadMessageListeners.remove(uid)

            statusMap.remove(uid)
            unreadCountMap.remove(uid)
        }

        users.clear()
        users.addAll(newUsers)

        newUsers.forEach { user ->
            startUnreadListener(user.uid)
        }

        notifyDataSetChanged()
    }

    override fun onDetachedFromRecyclerView(
        recyclerView: RecyclerView
    ) {
        super.onDetachedFromRecyclerView(recyclerView)

        presenceListeners.forEach { (uid, listener) ->
            presenceRepository.removeStatusListener(uid, listener)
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

        statusMap.clear()
        unreadCountMap.clear()
    }
}
