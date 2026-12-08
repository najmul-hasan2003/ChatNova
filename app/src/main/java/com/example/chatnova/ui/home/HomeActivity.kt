package com.example.chatnova.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.databinding.ActivityHomeBinding
import com.example.chatnova.notification.FcmTokenManager
import com.example.chatnova.ui.auth.LoginActivity
import com.example.chatnova.ui.chat.ChatActivity
import com.example.chatnova.ui.group.GroupListActivity
import com.example.chatnova.ui.profile.ProfileActivity
import com.example.chatnova.ui.users.UserAdapter
import com.example.chatnova.viewmodel.UsersUiState
import com.example.chatnova.viewmodel.UsersViewModel
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

class HomeActivity : ComponentActivity() {

    private lateinit var binding: ActivityHomeBinding
    private lateinit var usersViewModel: UsersViewModel
    private lateinit var userAdapter: UserAdapter

    private var allUsers: List<ChatUser> = emptyList()

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (!granted) {
                Toast.makeText(
                    this,
                    "Notifications are disabled. Enable them in app settings.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            openLogin()
            return
        }

        requestNotificationPermission()
        FcmTokenManager.syncCurrentUser(this)

        binding.tvWelcome.text =
            "Welcome, ${currentUser.displayName ?: "User"}!"

        binding.tvEmail.text = currentUser.email ?: ""

        userAdapter = UserAdapter(currentUser.uid) { user ->
            val intent = Intent(this, ChatActivity::class.java).apply {
                putExtra("otherUserUid", user.uid)
                putExtra("otherUserName", user.name)
                putExtra("otherUserEmail", user.email)
            }
            startActivity(intent)
        }

        binding.rvUsers.layoutManager = LinearLayoutManager(this)
        binding.rvUsers.adapter = userAdapter

        usersViewModel =
            ViewModelProvider(this)[UsersViewModel::class.java]

        binding.etSearchUsers.addTextChangedListener(
            object : TextWatcher {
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
                    filterUsers(s?.toString().orEmpty())
                }

                override fun afterTextChanged(s: Editable?) = Unit
            }
        )

        usersViewModel.usersState.observe(this) { state ->
            when (state) {
                is UsersUiState.Loading -> {
                    binding.progressUsers.visibility = View.VISIBLE
                    binding.tvEmptyUsers.visibility = View.GONE
                }

                is UsersUiState.Success -> {
                    binding.progressUsers.visibility = View.GONE
                    allUsers = state.users
                    filterUsers(binding.etSearchUsers.text.toString())
                }

                is UsersUiState.Empty -> {
                    binding.progressUsers.visibility = View.GONE
                    allUsers = emptyList()
                    userAdapter.submitList(emptyList())
                    binding.tvEmptyUsers.text = "No other users found yet."
                    binding.tvEmptyUsers.visibility = View.VISIBLE
                }

                is UsersUiState.Error -> {
                    binding.progressUsers.visibility = View.GONE
                    Toast.makeText(
                        this,
                        state.message,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        usersViewModel.loadUsers(currentUser.uid)

        binding.btnProfile.setOnClickListener {
            startActivity(
                Intent(this, ProfileActivity::class.java)
            )
        }

        binding.btnGroups.setOnClickListener {
            startActivity(
                Intent(this, GroupListActivity::class.java)
            )
        }

        binding.btnLogout.setOnClickListener {
            binding.btnLogout.isEnabled = false

            PresenceManager.stop {
                FirebaseAuth.getInstance().signOut()

                val intent = Intent(this, LoginActivity::class.java)
                intent.flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK

                startActivity(intent)
                finish()
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return

        val permission = Manifest.permission.POST_NOTIFICATIONS

        if (
            ContextCompat.checkSelfPermission(
                this,
                permission
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(permission)
        }
    }

    private fun filterUsers(query: String) {
        val searchText = query.trim().lowercase(Locale.getDefault())

        val filteredUsers = if (searchText.isEmpty()) {
            allUsers
        } else {
            allUsers.filter { user ->
                user.name.lowercase(Locale.getDefault())
                    .contains(searchText) ||
                        user.email.lowercase(Locale.getDefault())
                            .contains(searchText)
            }
        }

        userAdapter.submitList(filteredUsers)

        if (filteredUsers.isEmpty()) {
            binding.tvEmptyUsers.text =
                if (searchText.isEmpty()) {
                    "No other users found yet."
                } else {
                    "No matching users found."
                }

            binding.tvEmptyUsers.visibility = View.VISIBLE
        } else {
            binding.tvEmptyUsers.visibility = View.GONE
        }
    }

    private fun openLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(intent)
        finish()
    }
}
