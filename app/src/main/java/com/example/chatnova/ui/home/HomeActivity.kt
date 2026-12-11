package com.example.chatnova.ui.home

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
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
import com.example.chatnova.ui.settings.SettingsActivity
import com.example.chatnova.ui.users.UserAdapter
import com.example.chatnova.viewmodel.UsersUiState
import com.example.chatnova.viewmodel.UsersViewModel
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

class HomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding
    private lateinit var usersViewModel: UsersViewModel
    private lateinit var userAdapter: UserAdapter

    private var allUsers: List<ChatUser> = emptyList()
    private var showingRecentChats = true

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {
                requestFullScreenCallAccess()
            } else {
                Toast.makeText(
                    this,
                    "Notifications are disabled. You can enable them in app settings.",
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

        val displayName = currentUser.displayName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: currentUser.email
                ?.substringBefore("@")
                ?.takeIf { it.isNotBlank() }
            ?: "User"

        binding.tvWelcome.text = "Welcome, $displayName!"
        binding.tvEmail.text = currentUser.email ?: ""

        binding.tvHomeInitial.text =
            displayName.firstOrNull()
                ?.uppercaseChar()
                ?.toString() ?: "C"

        userAdapter = UserAdapter(
            currentUser.uid,
            onDisplayListChanged = { count ->
                updateHomeEmptyState(count, binding.etSearchUsers.text.toString())
            }
        ) { user ->

            val intent = Intent(this, ChatActivity::class.java).apply {
                putExtra("otherUserUid", user.uid)
                putExtra("otherUserName", user.name)
                putExtra("otherUserEmail", user.email)
            }

            startActivity(intent)
        }

        binding.rvUsers.layoutManager = LinearLayoutManager(this)
        binding.rvUsers.adapter = userAdapter
        userAdapter.setRecentChatsOnly(true)

        binding.homeListToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            showingRecentChats = checkedId == binding.btnRecentChats.id
            binding.tvHomeSectionTitle.text =
                if (showingRecentChats) "Recent chats" else "People on ChatNova"
            userAdapter.setRecentChatsOnly(showingRecentChats)
            filterUsers(binding.etSearchUsers.text.toString())
        }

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
                    binding.progressUsers.visibility = View.GONE
                    binding.layoutUsersLoading.visibility = View.VISIBLE
                    binding.tvEmptyUsers.visibility = View.GONE
                }

                is UsersUiState.Success -> {
                    binding.progressUsers.visibility = View.GONE
                    binding.layoutUsersLoading.visibility = View.GONE
                    allUsers = state.users
                    filterUsers(binding.etSearchUsers.text.toString())
                }

                is UsersUiState.Empty -> {
                    binding.progressUsers.visibility = View.GONE
                    binding.layoutUsersLoading.visibility = View.GONE
                    allUsers = emptyList()
                    userAdapter.submitList(emptyList())
                    updateHomeEmptyState(0, binding.etSearchUsers.text.toString())
                }

                is UsersUiState.Error -> {
                    binding.progressUsers.visibility = View.GONE
                    binding.layoutUsersLoading.visibility = View.GONE
                    binding.tvEmptyUsers.text = "Could not load people. Check your connection."
                    binding.tvEmptyUsers.visibility = View.VISIBLE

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
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        binding.btnGroups.setOnClickListener {
            startActivity(Intent(this, GroupListActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }


    }

    private fun requestNotificationPermission() {

        if (Build.VERSION.SDK_INT < 33) {
            requestFullScreenCallAccess()
            return
        }

        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (
            ContextCompat.checkSelfPermission(this, permission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(permission)
        } else {
            requestFullScreenCallAccess()
        }
    }

    private fun requestFullScreenCallAccess() {
        if (Build.VERSION.SDK_INT < 34) return

        val notificationManager = getSystemService(NotificationManager::class.java)
        if (notificationManager.canUseFullScreenIntent()) return

        val preferences = getSharedPreferences("call_access", MODE_PRIVATE)
        if (preferences.getBoolean("full_screen_prompted", false)) return
        preferences.edit().putBoolean("full_screen_prompted", true).apply()

        AlertDialog.Builder(this)
            .setTitle("Show incoming calls full screen?")
            .setMessage("Allow ChatNova to open the call screen when someone calls, even while your phone is locked.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Allow") { _, _ ->
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            .show()
    }

    private fun filterUsers(query: String) {

        val searchText = query.trim().lowercase(Locale.getDefault())

        val filteredUsers = if (searchText.isEmpty()) {
            allUsers
        } else {
            allUsers.filter { user ->
                user.name.lowercase(Locale.getDefault()).contains(searchText) ||
                        user.email.lowercase(Locale.getDefault()).contains(searchText)
            }
        }

        userAdapter.submitList(filteredUsers)
        updateHomeEmptyState(userAdapter.itemCount, query)
    }

    private fun updateHomeEmptyState(displayCount: Int, query: String) {
        if (displayCount > 0) {
            binding.tvEmptyUsers.visibility = View.GONE
            return
        }

        val searching = query.isNotBlank()
        binding.tvEmptyUsers.text = when {
            showingRecentChats && searching -> "No matching conversations found."
            showingRecentChats -> "No conversations yet. Choose People to start chatting."
            searching -> "No matching people found."
            else -> "No other users found yet."
        }
        binding.tvEmptyUsers.visibility = View.VISIBLE
    }

    private fun openLogin() {

        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }
}
