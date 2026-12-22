package com.example.chatnova.ui.contacts

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.chatnova.LocalFeaturePreferences
import com.example.chatnova.ThemePalette
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.repository.ContactRepository
import com.example.chatnova.data.repository.ContactRequest
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.notification.InAppNotificationRepository
import com.example.chatnova.databinding.ActivityContactRequestsBinding
import com.example.chatnova.ui.chat.ChatActivity
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration

class ContactRequestsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityContactRequestsBinding
    private val contacts = ContactRepository()
    private val users = UserRepository()
    private val notifications = InAppNotificationRepository()
    private val listeners = mutableListOf<ListenerRegistration>()
    private var uid = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityContactRequestsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemePalette.apply(this, binding.root)
        uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isBlank()) {
            finish()
            return
        }
        binding.btnBackContacts.setOnClickListener { finish() }

        listeners += contacts.listenIncoming(
            uid,
            onRequests = { rows -> runOnUiThread { renderRequests(rows) } },
            onError = { showError(it) }
        )
        listeners += contacts.listenOutgoing(
            uid,
            onRequests = { rows -> runOnUiThread { renderOutgoing(rows) } },
            onError = { showError(it) }
        )
        listeners += contacts.listenContacts(
            uid,
            onContacts = { rows -> runOnUiThread { renderContacts(rows) } },
            onError = { showError(it) }
        )
        listeners += contacts.listenBlocked(
            uid,
            onBlocked = { rows -> runOnUiThread { renderBlocked(rows) } },
            onError = { showError(it) }
        )
    }

    private fun renderRequests(requests: List<ContactRequest>) {
        binding.layoutIncomingRequests.removeAllViews()
        binding.tvNoRequests.visibility = if (requests.isEmpty()) View.VISIBLE else View.GONE
        requests.sortedByDescending { it.updatedAt }.forEach { request ->
            userProfile(request.senderUid) { profile ->
                if (isFinishing || isDestroyed) return@userProfile
                val name = profile?.name?.takeIf(String::isNotBlank) ?: "ChatNova user"
                val status = request.status.uppercase()
                val description = when (status) {
                    "PENDING" -> "Sent you a contact request"
                    "ACCEPTED" -> "Accepted"
                    "DECLINED" -> "Declined"
                    "CANCELLED" -> "Cancelled"
                    else -> "Request status: $status"
                }
                val row = createCard(name, description)
                if (status == "PENDING") {
                    row.addView(button("Accept") {
                        contacts.respond(request.requestId, uid, true) { ok, error ->
                            if (!ok) {
                                showError(error ?: "Could not accept request.")
                            } else {
                                notifications.markRead(uid, "request_${request.requestId}")
                            }
                        }
                    })
                    row.addView(button("Decline") {
                        contacts.respond(request.requestId, uid, false) { ok, error ->
                            if (!ok) {
                                showError(error ?: "Could not decline request.")
                            } else {
                                notifications.markRead(uid, "request_${request.requestId}")
                            }
                        }
                    })
                }
                binding.layoutIncomingRequests.addView(row)
            }
        }
    }

    private fun renderOutgoing(requests: List<ContactRequest>) {
        binding.layoutOutgoingRequests.removeAllViews()
        binding.tvNoOutgoingRequests.visibility = if (requests.isEmpty()) View.VISIBLE else View.GONE
        requests.forEach { request ->
            userProfile(request.receiverUid) { profile ->
                if (isFinishing || isDestroyed) return@userProfile
                val row = createCard(
                    profile?.name?.takeIf(String::isNotBlank) ?: "ChatNova user",
                    "Request pending"
                )
                row.addView(button("Cancel") {
                    contacts.cancel(request.requestId, uid) { ok, error ->
                        if (!ok) showError(error ?: "Could not cancel request.")
                    }
                })
                binding.layoutOutgoingRequests.addView(row)
            }
        }
    }

    private fun renderContacts(rows: List<Pair<String, String>>) {
        binding.layoutContacts.removeAllViews()
        binding.tvNoContacts.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        rows.forEach { (otherUid, _) ->
            userProfile(otherUid) { profile ->
                if (isFinishing || isDestroyed) return@userProfile
                val name = profile?.name?.takeIf(String::isNotBlank) ?: "ChatNova user"
                val row = createCard(name, profile?.bio?.takeIf(String::isNotBlank) ?: profile?.email.orEmpty())
                row.addView(button("Message") {
                    contacts.checkCanCommunicate(uid, otherUid) { allowed, message ->
                        if (allowed) {
                            startActivity(Intent(this, ChatActivity::class.java).apply {
                                putExtra("otherUserUid", otherUid)
                                putExtra("otherUserName", name)
                                putExtra("otherUserEmail", profile?.email.orEmpty())
                            })
                        } else showError(message ?: "Chat unavailable.")
                    }
                })
                row.addView(button("More") {
                    showContactActions(otherUid, name)
                })
                binding.layoutContacts.addView(row)
            }
        }
    }

    private fun renderBlocked(blockedUids: List<String>) {
        binding.layoutBlocked.removeAllViews()
        binding.tvNoBlocked.visibility = if (blockedUids.isEmpty()) View.VISIBLE else View.GONE
        blockedUids.forEach { otherUid ->
            userProfile(otherUid) { profile ->
                if (isFinishing || isDestroyed) return@userProfile
                val row = createCard(
                    profile?.name?.takeIf(String::isNotBlank) ?: "ChatNova user",
                    "Blocked"
                )
                row.addView(button("Unblock") {
                    contacts.unblockUser(uid, otherUid) { ok, error ->
                        if (!ok) showError(error ?: "Could not unblock user.")
                    }
                })
                binding.layoutBlocked.addView(row)
            }
        }
    }

    private fun showContactActions(otherUid: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(arrayOf("Remove contact", "Block user", "Report user")) { _, which ->
                when (which) {
                    0 -> confirmAction("Remove contact?") {
                        contacts.removeContact(uid, otherUid) { ok, error ->
                            if (!ok) showError(error ?: "Could not remove contact.")
                        }
                    }
                    1 -> confirmAction("Block this user?") {
                        contacts.blockUser(uid, otherUid) { ok, error ->
                            if (!ok) showError(error ?: "Could not block user.")
                        }
                    }
                    2 -> showReportDialog(otherUid)
                }
            }.show()
    }

    private fun showReportDialog(otherUid: String) {
        val reasons = arrayOf("Spam", "Harassment", "Inappropriate content", "Other")
        AlertDialog.Builder(this)
            .setTitle("Report user")
            .setItems(reasons) { _, index ->
                val reason = arrayOf("SPAM", "HARASSMENT", "INAPPROPRIATE", "OTHER")[index]
                contacts.reportUser(uid, otherUid, reason, "") { ok, error ->
                    Toast.makeText(
                        this,
                        if (ok) "Report submitted." else error ?: "Could not submit report.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.show()
    }

    private fun confirmAction(title: String, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ -> action() }
            .show()
    }

    private fun createCard(title: String, subtitle: String): LinearLayout {
        val light = LocalFeaturePreferences.appTheme(this) != "default"
        val surface = if (light) Color.WHITE else Color.parseColor("#171F30")
        val primaryText = if (light) Color.parseColor("#17213B") else Color.WHITE
        val secondaryText = if (light) Color.parseColor("#58657B") else Color.parseColor("#B8C3DA")
        val border = if (light) Color.parseColor("#D8E0F2") else Color.parseColor("#33446A")
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(surface)
                setStroke(dp(1), border)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(TextView(this).apply {
            text = title
            setTextColor(primaryText)
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = subtitle
            setTextColor(secondaryText)
            textSize = 13f
            setPadding(0, dp(3), 0, dp(8))
        })
        return card
    }

    private fun button(label: String, action: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            minHeight = dp(42)
            setOnClickListener { action() }
        }

    private fun userProfile(otherUid: String, callback: (ChatUser?) -> Unit) {
        users.getUserProfile(
            otherUid,
            onSuccess = callback,
            onError = { callback(null) }
        )
    }

    private fun showError(message: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        listeners.forEach { it.remove() }
        listeners.clear()
        super.onDestroy()
    }
}
