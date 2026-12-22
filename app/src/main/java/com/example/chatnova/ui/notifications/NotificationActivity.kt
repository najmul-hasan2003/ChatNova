package com.example.chatnova.ui.notifications

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.chatnova.ThemePalette
import com.example.chatnova.data.repository.ContactRepository
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.databinding.ActivityNotificationsBinding
import com.example.chatnova.notification.ChatNovaNotification
import com.example.chatnova.notification.InAppNotificationRepository
import com.example.chatnova.ui.call.CallActivity
import com.example.chatnova.ui.chat.ChatActivity
import com.example.chatnova.ui.contacts.ContactRequestsActivity
import com.example.chatnova.ui.group.GroupChatActivity
import com.example.chatnova.ui.home.HomeActivity
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.DateFormat
import java.util.Date

class NotificationActivity : AppCompatActivity() {
    private lateinit var binding: ActivityNotificationsBinding
    private val notificationRepository = InAppNotificationRepository()
    private val contacts = ContactRepository()
    private val users = UserRepository()
    private var listener: ListenerRegistration? = null
    private var uid = ""
    private var allNotifications: List<ChatNovaNotification> = emptyList()
    private var filter = FILTER_ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNotificationsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemePalette.apply(this, binding.root)
        uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isBlank()) {
            finish()
            return
        }

        binding.btnBackNotifications.setOnClickListener { finish() }
        binding.btnManageContacts.setOnClickListener {
            startActivity(Intent(this, ContactRequestsActivity::class.java))
        }
        binding.btnMarkAllRead.setOnClickListener {
            notificationRepository.markAllRead(uid) { ok, error ->
                if (!ok) showMessage(error ?: "Could not mark notifications read.")
            }
        }
        binding.btnClearNotifications.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear all notifications?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear") { _, _ ->
                    notificationRepository.clearAll(uid) { ok, error ->
                        if (!ok) showMessage(error ?: "Could not clear notifications.")
                    }
                }.show()
        }

        binding.notificationFilters.check(binding.filterAll.id)
        binding.notificationFilters.addOnButtonCheckedListener { _, checkedId, checked ->
            if (!checked) return@addOnButtonCheckedListener
            filter = when (checkedId) {
                binding.filterRequests.id -> FILTER_REQUESTS
                binding.filterMessages.id -> FILTER_MESSAGES
                binding.filterCalls.id -> FILTER_CALLS
                binding.filterUnread.id -> FILTER_UNREAD
                binding.filterRead.id -> FILTER_READ
                else -> FILTER_ALL
            }
            render()
        }

        listener = notificationRepository.listen(
            uid,
            onItems = { items ->
                runOnUiThread {
                    allNotifications = items
                    render()
                }
            },
            onError = { showMessage(it) }
        )
    }

    private fun render() {
        val visible = allNotifications.filter { item ->
            when (filter) {
                FILTER_REQUESTS -> item.category.startsWith("CONTACT_REQUEST")
                FILTER_MESSAGES -> item.category == "NEW_MESSAGE"
                FILTER_CALLS -> item.category.contains("CALL")
                FILTER_UNREAD -> !item.read
                FILTER_READ -> item.read
                else -> true
            }
        }
        binding.layoutNotifications.removeAllViews()
        binding.tvNoNotifications.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        visible.forEach { addNotificationRow(it) }
    }

    private fun addNotificationRow(item: ChatNovaNotification) {
        val light = com.example.chatnova.LocalFeaturePreferences.appTheme(this) != "default"
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (light) Color.WHITE else Color.parseColor("#171F30"))
                setStroke(
                    dp(1),
                    if (!item.read) Color.parseColor("#8B9AFF")
                    else if (light) Color.parseColor("#D8E0F2")
                    else Color.parseColor("#33446A")
                )
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val heading = TextView(this).apply {
            text = item.title.ifBlank { categoryTitle(item.category) }
            setTextColor(if (light) Color.parseColor("#17213B") else Color.WHITE)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        }
        card.addView(heading)
        card.addView(TextView(this).apply {
            text = item.body
            setTextColor(if (light) Color.parseColor("#58657B") else Color.parseColor("#B8C3DA"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(5))
        })
        card.addView(TextView(this).apply {
            text = DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM,
                DateFormat.SHORT
            ).format(Date(item.createdAt))
            setTextColor(if (light) Color.parseColor("#68758B") else Color.parseColor("#91A0BF"))
            textSize = 11f
        })

        if (item.category == "CONTACT_REQUEST") {
            val requestActions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            requestActions.addView(actionButton("Accept") {
                contacts.respond(item.relatedId, uid, true) { ok, error ->
                    if (!ok) showMessage(error ?: "Could not accept request.")
                    else notificationRepository.markRead(uid, item.id)
                }
            })
            requestActions.addView(actionButton("Decline") {
                contacts.respond(item.relatedId, uid, false) { ok, error ->
                    if (!ok) showMessage(error ?: "Could not decline request.")
                    else notificationRepository.markRead(uid, item.id)
                }
            })
            card.addView(requestActions)
        } else {
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (!item.read) actions.addView(actionButton("Mark read") {
                notificationRepository.markRead(uid, item.id) { _, error ->
                    if (error != null) showMessage(error)
                }
            })
            actions.addView(actionButton("Open") {
                notificationRepository.markRead(uid, item.id)
                openNotification(item)
            })
            actions.addView(actionButton("Remove") {
                notificationRepository.remove(uid, item.id) { _, error ->
                    if (error != null) showMessage(error)
                }
            })
            card.addView(actions)
        }
        binding.layoutNotifications.addView(card)
    }

    private fun openNotification(item: ChatNovaNotification) {
        if (item.category.startsWith("CONTACT_REQUEST")) {
            startActivity(Intent(this, ContactRequestsActivity::class.java))
            return
        }
        if (item.category == "NEW_MESSAGE") {
            openChat(item.chatId)
            return
        }
        if (item.category == "GROUP_INVITE" || item.category == "GROUP_ACTIVITY") {
            startActivity(Intent(this, GroupChatActivity::class.java).apply {
                putExtra("groupId", item.relatedId)
            })
            return
        }
        if (item.category.contains("CALL")) {
            FirebaseFirestore.getInstance().collection("calls")
                .document(item.relatedId).get()
                .addOnSuccessListener { call ->
                    val caller = call.getString("callerUid").orEmpty()
                    val receiver = call.getString("receiverUid").orEmpty()
                    val otherUid = if (uid == caller) receiver else caller
                    if (caller.isBlank() || receiver.isBlank() || otherUid.isBlank()) {
                        startActivity(Intent(this, HomeActivity::class.java))
                        return@addOnSuccessListener
                    }
                    if (item.category == "MISSED_CALL" ||
                        call.getString("status") != "RINGING"
                    ) {
                        openChatForUser(otherUid)
                        return@addOnSuccessListener
                    }
                    users.getUserProfile(otherUid, onSuccess = { profile ->
                        startActivity(Intent(this, CallActivity::class.java).apply {
                            putExtra(CallActivity.EXTRA_IS_CALLER, uid == caller)
                            putExtra(CallActivity.EXTRA_CALL_ID, item.relatedId)
                            putExtra(CallActivity.EXTRA_OTHER_UID, otherUid)
                            putExtra(CallActivity.EXTRA_OTHER_NAME, profile?.name.orEmpty())
                            putExtra(CallActivity.EXTRA_CALL_TYPE, call.getString("callType").orEmpty())
                            putExtra(CallActivity.EXTRA_NOTIFICATION_ACCEPT, uid == receiver)
                        })
                    }, onError = { openChatForUser(otherUid) })
                }
                .addOnFailureListener { showMessage(it.localizedMessage ?: "Could not open call.") }
        }
    }

    private fun openChat(chatId: String) {
        FirebaseFirestore.getInstance().collection("chats").document(chatId)
            .get().addOnSuccessListener { chat ->
                val members = chat.get("participants") as? List<*> ?: return@addOnSuccessListener
                val otherUid = members.filterIsInstance<String>().firstOrNull { it != uid }
                    ?: return@addOnSuccessListener
                openChatForUser(otherUid)
            }
            .addOnFailureListener { showMessage(it.localizedMessage ?: "Could not open chat.") }
    }

    private fun openChatForUser(otherUid: String) {
        users.getUserProfile(otherUid, onSuccess = { profile ->
            startActivity(Intent(this, ChatActivity::class.java).apply {
                putExtra("otherUserUid", otherUid)
                putExtra("otherUserName", profile?.name.orEmpty())
                putExtra("otherUserEmail", profile?.email.orEmpty())
            })
        }, onError = { showMessage(it) })
    }

    private fun actionButton(label: String, action: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            minHeight = dp(40)
            setOnClickListener { action() }
        }

    private fun categoryTitle(category: String): String = when (category) {
        "CONTACT_REQUEST" -> "Contact request"
        "CONTACT_REQUEST_ACCEPTED" -> "Request accepted"
        "NEW_MESSAGE" -> "New message"
        "GROUP_INVITE" -> "Group invitation"
        "GROUP_ACTIVITY" -> "Group activity"
        "INCOMING_AUDIO_CALL" -> "Incoming audio call"
        "INCOMING_VIDEO_CALL" -> "Incoming video call"
        "MISSED_CALL" -> "Missed call"
        else -> "ChatNova update"
    }

    private fun showMessage(message: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        listener?.remove()
        listener = null
        super.onDestroy()
    }

    private companion object {
        const val FILTER_ALL = 0
        const val FILTER_REQUESTS = 1
        const val FILTER_MESSAGES = 2
        const val FILTER_CALLS = 3
        const val FILTER_UNREAD = 4
        const val FILTER_READ = 5
    }
}
