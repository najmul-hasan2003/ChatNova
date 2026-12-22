package com.example.chatnova.ui.group

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.notification.InAppNotificationRepository
import com.example.chatnova.databinding.ActivityCreateGroupBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class CreateGroupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreateGroupBinding

    private val firestore = FirebaseFirestore.getInstance()
    private val userRepository = UserRepository()
    private val inAppNotifications = InAppNotificationRepository()

    private val selectedUsers = mutableListOf<ChatUser>()
    private var allUsers: List<ChatUser> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityCreateGroupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSelectMembers.setOnClickListener {
            showMemberSelection()
        }

        binding.btnCreateGroup.setOnClickListener {
            createGroup()
        }

        binding.btnBack.setOnClickListener {
            finish()
        }

        loadUsers()
    }

    private fun loadUsers() {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return

        userRepository.getUsers(
            currentUid = currentUid,
            onSuccess = { users ->
                allUsers = users
            },
            onError = { error ->
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun showMemberSelection() {
        if (allUsers.isEmpty()) {
            Toast.makeText(this, "No users available.", Toast.LENGTH_SHORT).show()
            return
        }

        val names = allUsers.map {
            "${it.name} (${it.email})"
        }.toTypedArray()

        val checked = BooleanArray(allUsers.size) { index ->
            selectedUsers.any { it.uid == allUsers[index].uid }
        }

        AlertDialog.Builder(this)
            .setTitle("Select Group Members")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                val user = allUsers[which]

                if (isChecked) {
                    if (selectedUsers.none { it.uid == user.uid }) {
                        selectedUsers.add(user)
                    }
                } else {
                    selectedUsers.removeAll { it.uid == user.uid }
                }

                updateSelectedText()
            }
            .setPositiveButton("Done", null)
            .show()
    }

    private fun updateSelectedText() {
        binding.tvSelectedMembers.text =
            if (selectedUsers.isEmpty()) {
                "No members selected"
            } else {
                "${selectedUsers.size} member(s) selected"
            }
    }

    private fun createGroup() {
        val name = binding.etGroupName.text.toString().trim()
        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            finish()
            return
        }

        if (name.length < 3 || name.length > 40) {
            binding.etGroupName.error = "Group name must be 3-40 characters."
            return
        }

        if (selectedUsers.isEmpty()) {
            Toast.makeText(
                this,
                "Select at least one member.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (selectedUsers.size > 49) {
            Toast.makeText(
                this,
                "A group can have maximum 50 members including you.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        binding.btnCreateGroup.isEnabled = false
        binding.btnCreateGroup.text = "Creating..."

        val uid = currentUser.uid
        val currentName = currentUser.displayName
            ?: currentUser.email?.substringBefore("@")
            ?: "User"

        val members = mutableListOf(uid)
        val memberNames = hashMapOf<String, String>()

        memberNames[uid] = currentName

        selectedUsers.forEach { user ->
            members.add(user.uid)
            memberNames[user.uid] = user.name
        }

        val now = System.currentTimeMillis()
        val groupRef = firestore.collection("groups").document()

        val groupData = hashMapOf(
            "name" to name,
            "createdBy" to uid,
            "members" to members,
            "admins" to listOf(uid),
            "memberNames" to memberNames,
            "createdAt" to now,
            "updatedAt" to now,
            "lastMessage" to "",
            "lastMessageAt" to 0L
        )

        groupRef.set(groupData)
            .addOnSuccessListener {
                var pendingNotifications = selectedUsers.size
                var failedNotifications = 0

                selectedUsers.forEach { member ->
                    inAppNotifications.save(
                        recipientUid = member.uid,
                        id = "group_invite_${groupRef.id}_${member.uid}",
                        category = "GROUP_INVITE",
                        actorUid = uid,
                        relatedId = groupRef.id,
                        chatId = groupRef.id,
                        title = "Group invitation",
                        body = "$currentName added you to $name."
                    ) { success, _ ->
                        if (!success) failedNotifications++
                        pendingNotifications--

                        if (pendingNotifications == 0 && !isFinishing && !isDestroyed) {
                            val message = if (failedNotifications == 0) {
                                "Group created and members notified."
                            } else {
                                "Group created; $failedNotifications invite notification(s) failed."
                            }
                            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                            finish()
                        }
                    }
                }
            }
            .addOnFailureListener { error ->
                binding.btnCreateGroup.isEnabled = true
                binding.btnCreateGroup.text = "Create Group"

                Toast.makeText(
                    this,
                    error.localizedMessage ?: "Group creation failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }
}
