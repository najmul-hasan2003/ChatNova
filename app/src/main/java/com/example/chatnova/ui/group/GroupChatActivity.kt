package com.example.chatnova.ui.group

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.model.GroupMessage
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.databinding.ActivityGroupChatBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class GroupChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupChatBinding
    private lateinit var adapter: GroupMessageAdapter

    private val firestore = FirebaseFirestore.getInstance()
    private val userRepository = UserRepository()

    private var groupListener: ListenerRegistration? = null
    private var messageListener: ListenerRegistration? = null

    private lateinit var groupId: String
    private lateinit var currentUid: String
    private var currentName = "User"
    private var isAdmin = false
    private var groupMembers = emptyList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityGroupChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        groupId = intent.getStringExtra("groupId").orEmpty()
        currentUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        currentName = FirebaseAuth.getInstance().currentUser?.displayName
            ?: FirebaseAuth.getInstance().currentUser?.email?.substringBefore("@")
                    ?: "User"

        if (groupId.isBlank() || currentUid.isBlank()) {
            finish()
            return
        }

        adapter = GroupMessageAdapter(currentUid) { message ->
            showMessageOptions(message)
        }

        binding.rvGroupMessages.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        binding.rvGroupMessages.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnMembers.setOnClickListener { showMembers() }
        binding.btnSendGroupMessage.setOnClickListener { sendMessage() }
        binding.etGroupMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else {
                false
            }
        }

        listenGroup()
        listenMessages()
    }

    private fun listenGroup() {
        groupListener = firestore.collection("groups")
            .document(groupId)
            .addSnapshotListener { snapshot, error ->

                if (error != null || snapshot == null || !snapshot.exists()) {
                    Toast.makeText(
                        this,
                        error?.localizedMessage ?: "Group not found.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return@addSnapshotListener
                }

                groupMembers = snapshot.get("members") as? List<String> ?: emptyList()
                isAdmin = snapshot.getString("createdBy") == currentUid

                if (currentUid !in groupMembers) {
                    Toast.makeText(
                        this,
                        "You are no longer a member of this group.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return@addSnapshotListener
                }

                binding.tvGroupName.text = snapshot.getString("name") ?: "Group"
                binding.tvGroupMemberCount.text = "${groupMembers.size} members"
            }
    }

    private fun listenMessages() {
        binding.progressGroupMessages.visibility = View.VISIBLE

        messageListener = firestore.collection("groups")
            .document(groupId)
            .collection("messages")
            .orderBy("timestamp")
            .addSnapshotListener { snapshot, error ->

                binding.progressGroupMessages.visibility = View.GONE

                if (error != null) {
                    Toast.makeText(
                        this,
                        error.localizedMessage ?: "Unable to load messages.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@addSnapshotListener
                }

                val messages = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(GroupMessage::class.java)?.copy(
                        id = document.id
                    )
                } ?: emptyList()

                adapter.submitList(messages)

                binding.tvEmptyGroupMessages.visibility =
                    if (messages.isEmpty()) View.VISIBLE else View.GONE

                if (messages.isNotEmpty()) {
                    binding.rvGroupMessages.scrollToPosition(messages.lastIndex)
                }
            }
    }

    private fun sendMessage() {
        val text = binding.etGroupMessage.text.toString().trim()

        if (text.isEmpty()) return

        if (text.length > 4000) {
            binding.etGroupMessage.error = "Message is too long."
            return
        }

        binding.btnSendGroupMessage.isEnabled = false
        binding.btnSendGroupMessage.alpha = 0.55f

        val now = System.currentTimeMillis()
        val groupRef = firestore.collection("groups").document(groupId)
        val messageRef = groupRef.collection("messages").document()

        val message = hashMapOf(
            "senderId" to currentUid,
            "senderName" to currentName,
            "text" to text,
            "timestamp" to now,
            "edited" to false,
            "editedAt" to 0L
        )

        val batch = firestore.batch()
        batch.set(messageRef, message)
        batch.update(
            groupRef,
            mapOf(
                "lastMessage" to text,
                "lastMessageAt" to now,
                "updatedAt" to now
            )
        )

        batch.commit()
            .addOnSuccessListener {
                binding.etGroupMessage.text?.clear()
                binding.btnSendGroupMessage.isEnabled = true
                binding.btnSendGroupMessage.alpha = 1f
            }
            .addOnFailureListener { error ->
                binding.btnSendGroupMessage.isEnabled = true
                binding.btnSendGroupMessage.alpha = 1f
                Toast.makeText(
                    this,
                    error.localizedMessage ?: "Message send failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun showMessageOptions(message: GroupMessage) {
        if (message.senderId != currentUid) return

        val options = arrayOf("Edit message", "Delete message")

        AlertDialog.Builder(this)
            .setTitle("Message options")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> editMessage(message)
                    1 -> confirmDelete(message)
                }
            }
            .show()
    }

    private fun editMessage(message: GroupMessage) {
        val input = android.widget.EditText(this)
        input.setText(message.text)

        AlertDialog.Builder(this)
            .setTitle("Edit message")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val newText = input.text.toString().trim()

                if (newText.isEmpty() || newText.length > 4000) {
                    Toast.makeText(
                        this,
                        "Message must contain 1-4000 characters.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setPositiveButton
                }

                firestore.collection("groups")
                    .document(groupId)
                    .collection("messages")
                    .document(message.id)
                    .update(
                        mapOf(
                            "text" to newText,
                            "edited" to true,
                            "editedAt" to System.currentTimeMillis()
                        )
                    )
                    .addOnFailureListener {
                        Toast.makeText(
                            this,
                            it.localizedMessage ?: "Edit failed.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .show()
    }

    private fun confirmDelete(message: GroupMessage) {
        AlertDialog.Builder(this)
            .setTitle("Delete message?")
            .setMessage("This message will be permanently deleted.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                firestore.collection("groups")
                    .document(groupId)
                    .collection("messages")
                    .document(message.id)
                    .delete()
                    .addOnFailureListener {
                        Toast.makeText(
                            this,
                            it.localizedMessage ?: "Delete failed.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .show()
    }

    private fun showMembers() {
        val namesMap = firestore.collection("groups")
            .document(groupId)
            .get()

        namesMap.addOnSuccessListener { document ->
            val memberNames =
                document.get("memberNames") as? Map<String, String> ?: emptyMap()

            val names = groupMembers.map { uid ->
                val label = memberNames[uid] ?: uid
                if (uid == document.getString("createdBy")) {
                    "$label (Admin)"
                } else {
                    label
                }
            }.toMutableList()

            if (isAdmin) names.add("＋ Add members")

            AlertDialog.Builder(this)
                .setTitle("Group Members")
                .setItems(names.toTypedArray()) { _, which ->
                    if (isAdmin && which == names.lastIndex) {
                        showAddMembers()
                    }
                }
                .setPositiveButton("Close", null)
                .show()
        }.addOnFailureListener {
            Toast.makeText(
                this,
                it.localizedMessage ?: "Unable to load members.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showAddMembers() {
        userRepository.getUsers(
            currentUid = currentUid,
            onSuccess = { users ->
                val availableUsers = users.filter {
                    it.uid !in groupMembers
                }

                if (availableUsers.isEmpty()) {
                    Toast.makeText(
                        this,
                        "No new users available.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@getUsers
                }

                val names = availableUsers.map {
                    "${it.name} (${it.email})"
                }.toTypedArray()

                val selected = BooleanArray(availableUsers.size)

                AlertDialog.Builder(this)
                    .setTitle("Select new members")
                    .setMultiChoiceItems(names, selected) { _, index, checked ->
                        selected[index] = checked
                    }
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Add") { _, _ ->
                        val chosen = availableUsers.filterIndexed { index, _ ->
                            selected[index]
                        }

                        addSelectedMembers(chosen)
                    }
                    .show()
            },
            onError = { error ->
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun addSelectedMembers(users: List<ChatUser>) {
        if (users.isEmpty()) return

        if (groupMembers.size + users.size > 50) {
            Toast.makeText(
                this,
                "A group can have maximum 50 members.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val groupRef = firestore.collection("groups").document(groupId)

        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(groupRef)
            val existingMembers =
                snapshot.get("members") as? List<String> ?: emptyList()

            val memberNames =
                snapshot.get("memberNames") as? Map<String, String>
                    ?: emptyMap()

            val updatedMembers = existingMembers.toMutableList()
            val updatedNames = memberNames.toMutableMap()

            users.forEach { user ->
                if (user.uid !in updatedMembers) {
                    updatedMembers.add(user.uid)
                    updatedNames[user.uid] = user.name
                }
            }

            if (updatedMembers.size > 50) {
                throw IllegalStateException("Maximum 50 members allowed.")
            }

            transaction.update(
                groupRef,
                mapOf(
                    "members" to updatedMembers,
                    "memberNames" to updatedNames,
                    "updatedAt" to System.currentTimeMillis()
                )
            )
        }.addOnSuccessListener {
            Toast.makeText(
                this,
                "Members added successfully.",
                Toast.LENGTH_SHORT
            ).show()
        }.addOnFailureListener {
            Toast.makeText(
                this,
                it.localizedMessage ?: "Unable to add members.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onDestroy() {
        groupListener?.remove()
        messageListener?.remove()
        super.onDestroy()
    }
}
