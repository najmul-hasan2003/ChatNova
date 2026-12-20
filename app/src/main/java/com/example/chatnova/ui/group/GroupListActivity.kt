package com.example.chatnova.ui.group

import com.example.chatnova.ThemePalette

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatnova.data.model.GroupChat
import com.example.chatnova.databinding.ActivityGroupListBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class GroupListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupListBinding
    private lateinit var groupAdapter: GroupAdapter

    private val firestore = FirebaseFirestore.getInstance()
    private var groupListener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityGroupListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemePalette.apply(this, binding.root)

        groupAdapter = GroupAdapter { group ->
            val intent = Intent(this, GroupChatActivity::class.java)
            intent.putExtra("groupId", group.id)
            startActivity(intent)
        }

        binding.rvGroups.layoutManager = LinearLayoutManager(this)
        binding.rvGroups.adapter = groupAdapter

        binding.btnBack.setOnClickListener { finish() }

        binding.btnCreateGroup.setOnClickListener {
            startActivity(
                Intent(this, CreateGroupActivity::class.java)
            )
        }

        loadGroups()
    }

    private fun loadGroups() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid

        if (uid == null) {
            finish()
            return
        }

        binding.progressGroups.visibility = View.VISIBLE

        groupListener = firestore.collection("groups")
            .whereArrayContains("members", uid)
            .addSnapshotListener { snapshot, error ->

                binding.progressGroups.visibility = View.GONE

                if (error != null) {
                    Toast.makeText(
                        this,
                        error.localizedMessage ?: "Unable to load groups.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@addSnapshotListener
                }

                val groups = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(GroupChat::class.java)?.copy(
                        id = document.id
                    )
                }?.sortedByDescending { it.updatedAt } ?: emptyList()

                groupAdapter.submitList(groups)
                ThemePalette.apply(this, binding.root)

                binding.tvEmptyGroups.visibility =
                    if (groups.isEmpty()) View.VISIBLE else View.GONE
            }
    }

    override fun onDestroy() {
        groupListener?.remove()
        super.onDestroy()
    }
}
