package com.example.chatnova.data.repository

import com.example.chatnova.data.model.GroupChat
import com.example.chatnova.data.model.GroupMessage
import com.google.firebase.auth.FirebaseAuth
import com.example.chatnova.notification.InAppNotificationRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query

class GroupRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val inAppNotifications = InAppNotificationRepository()

    private val groupsRef = firestore.collection("groups")

    fun createGroup(
        name: String,
        currentUid: String,
        currentName: String,
        selectedMembers: List<Pair<String, String>>,
        callback: (Boolean, String?) -> Unit
    ) {
        val cleanName = name.trim()

        if (cleanName.length < 3 || cleanName.length > 40) {
            callback(false, "Group name must be 3 to 40 characters.")
            return
        }

        if (currentUid.isBlank()) {
            callback(false, "Invalid current user.")
            return
        }

        val allMembers = mutableMapOf<String, String>()

        allMembers[currentUid] = currentName.trim().ifEmpty { "Admin" }

        selectedMembers.forEach { member ->
            if (member.first.isNotBlank()) {
                allMembers[member.first] = member.second.trim()
                    .ifEmpty { "Member" }
            }
        }

        if (allMembers.size < 2) {
            callback(false, "Select at least one other member.")
            return
        }

        if (allMembers.size > 50) {
            callback(false, "A group can have at most 50 members.")
            return
        }

        val groupRef = groupsRef.document()
        val currentTime = System.currentTimeMillis()

        val groupData = hashMapOf(
            "name" to cleanName,
            "createdBy" to currentUid,
            "members" to allMembers.keys.toList(),
            "admins" to listOf(currentUid),
            "memberNames" to allMembers,
            "createdAt" to currentTime,
            "updatedAt" to currentTime,
            "lastMessage" to "",
            "lastMessageAt" to 0L
        )

        groupRef.set(groupData)
            .addOnSuccessListener {
                callback(true, groupRef.id)
            }
            .addOnFailureListener { error ->
                callback(
                    false,
                    error.localizedMessage ?: "Group creation failed."
                )
            }
    }

    fun listenGroups(
        currentUid: String,
        onGroups: (List<GroupChat>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return groupsRef
            .whereArrayContains("members", currentUid)
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    onError(
                        error.localizedMessage ?: "Unable to load groups."
                    )
                    return@addSnapshotListener
                }

                val groups = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(GroupChat::class.java)
                        ?.copy(id = document.id)
                } ?: emptyList()

                onGroups(groups.sortedByDescending { it.updatedAt })
            }
    }

    fun listenMessages(
        groupId: String,
        onMessages: (List<GroupMessage>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return groupsRef
            .document(groupId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    onError(
                        error.localizedMessage ?: "Unable to load group messages."
                    )
                    return@addSnapshotListener
                }

                val messages = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(GroupMessage::class.java)
                        ?.copy(id = document.id)
                } ?: emptyList()

                onMessages(messages)
            }
    }

    fun sendMessage(
        groupId: String,
        senderUid: String,
        senderName: String,
        messageText: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val text = messageText.trim()

        if (text.isEmpty()) {
            callback(false, "Message cannot be empty.")
            return
        }

        if (text.length > 4000) {
            callback(false, "Message is too long.")
            return
        }

        if (groupId.isBlank() || senderUid.isBlank()) {
            callback(false, "Invalid group information.")
            return
        }

        val groupRef = groupsRef.document(groupId)

        groupRef.get()
            .addOnSuccessListener { groupSnapshot ->

                if (!groupSnapshot.exists()) {
                    callback(false, "Group does not exist.")
                    return@addOnSuccessListener
                }

                val members = groupSnapshot.get("members") as? List<*>
                    ?: emptyList<Any>()

                if (senderUid !in members) {
                    callback(false, "You are not a member of this group.")
                    return@addOnSuccessListener
                }

                val messageRef = groupRef.collection("messages").document()
                val currentTime = System.currentTimeMillis()

                val messageData = hashMapOf(
                    "senderId" to senderUid,
                    "senderName" to senderName.trim().take(80),
                    "text" to text,
                    "timestamp" to currentTime,
                    "edited" to false,
                    "editedAt" to 0L
                )

                val batch = firestore.batch()

                batch.set(messageRef, messageData)

                batch.update(
                    groupRef,
                    mapOf(
                        "lastMessage" to text,
                        "lastMessageAt" to currentTime,
                        "updatedAt" to currentTime
                    )
                )

                batch.commit()
                    .addOnSuccessListener {
                        members.filterIsInstance<String>()
                            .filter { it != senderUid }
                            .forEach { recipientUid ->
                                inAppNotifications.save(
                                    recipientUid = recipientUid,
                                    id = "group_${groupId}_${messageRef.id}",
                                    category = "GROUP_ACTIVITY",
                                    actorUid = senderUid,
                                    relatedId = groupId,
                                    chatId = groupId,
                                    messageId = messageRef.id,
                                    title = "Group activity",
                                    body = "${senderName.take(80)}: $text"
                                )
                            }
                        callback(true, null)
                    }
                    .addOnFailureListener { error ->
                        callback(
                            false,
                            error.localizedMessage ?: "Message sending failed."
                        )
                    }
            }
            .addOnFailureListener { error ->
                callback(
                    false,
                    error.localizedMessage ?: "Unable to access group."
                )
            }
    }

    fun updateGroupName(
        groupId: String,
        newName: String,
        currentUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val cleanName = newName.trim()

        if (cleanName.length < 3 || cleanName.length > 40) {
            callback(false, "Group name must be 3 to 40 characters.")
            return
        }

        groupsRef.document(groupId)
            .update(
                mapOf(
                    "name" to cleanName,
                    "updatedAt" to System.currentTimeMillis()
                )
            )
            .addOnSuccessListener {
                callback(true, null)
            }
            .addOnFailureListener { error ->
                callback(
                    false,
                    error.localizedMessage ?: "Group name update failed."
                )
            }
    }

    fun addMembers(
        groupId: String,
        newMembers: List<Pair<String, String>>,
        callback: (Boolean, String?) -> Unit
    ) {
        val groupRef = groupsRef.document(groupId)

        firestore.runTransaction { transaction ->

            val snapshot = transaction.get(groupRef)

            if (!snapshot.exists()) {
                throw IllegalStateException("Group not found.")
            }

            val members = (
                    snapshot.get("members") as? List<String>
                    )?.toMutableSet() ?: mutableSetOf()

            val names = (
                    snapshot.get("memberNames") as? Map<String, String>
                    )?.toMutableMap() ?: mutableMapOf()

            newMembers.forEach { member ->
                if (member.first.isNotBlank()) {
                    members.add(member.first)
                    names[member.first] = member.second
                        .trim()
                        .ifEmpty { "Member" }
                }
            }

            if (members.size > 50) {
                throw IllegalStateException(
                    "A group can have at most 50 members."
                )
            }

            transaction.update(
                groupRef,
                mapOf(
                    "members" to members.toList(),
                    "memberNames" to names,
                    "updatedAt" to System.currentTimeMillis()
                )
            )

            null
        }.addOnSuccessListener {
            callback(true, null)
        }.addOnFailureListener { error ->
            callback(
                false,
                error.localizedMessage ?: "Could not add members."
            )
        }
    }

    fun removeMember(
        groupId: String,
        memberUid: String,
        callback: (Boolean, String?) -> Unit
    ) {
        val groupRef = groupsRef.document(groupId)

        firestore.runTransaction { transaction ->

            val snapshot = transaction.get(groupRef)

            if (!snapshot.exists()) {
                throw IllegalStateException("Group not found.")
            }

            val ownerUid = snapshot.getString("createdBy").orEmpty()
            if (memberUid == ownerUid) {
                throw IllegalStateException("The group owner cannot be removed.")
            }

            val members = (
                    snapshot.get("members") as? List<String>
                    )?.toMutableSet() ?: mutableSetOf()

            val names = (
                    snapshot.get("memberNames") as? Map<String, String>
                    )?.toMutableMap() ?: mutableMapOf()
            val storedAdmins = snapshot.get("admins") as? List<String>
            val admins = (storedAdmins ?: listOf(ownerUid)).toMutableSet()
            val callerUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

            if (memberUid in admins && callerUid != ownerUid) {
                throw IllegalStateException("Only the owner can remove an admin.")
            }

            members.remove(memberUid)
            names.remove(memberUid)
            if (members.size < 2) {
                throw IllegalStateException(
                    "A group must keep at least two members."
                )
            }

            val updates = mutableMapOf<String, Any>(
                "members" to members.toList(),
                "memberNames" to names,
                "updatedAt" to System.currentTimeMillis()
            )
            if (storedAdmins != null && memberUid in admins) {
                admins.remove(memberUid)
                updates["admins"] = admins.toList()
            }
            transaction.update(groupRef, updates)

            null
        }.addOnSuccessListener {
            callback(true, null)
        }.addOnFailureListener { error ->
            callback(
                false,
                error.localizedMessage ?: "Could not remove member."
            )
        }
    }
}
