package com.example.chatnova.ui.home

import com.example.chatnova.ThemePalette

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
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.network.InternetConnectivityMonitor
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.data.repository.ContactRepository
import com.google.firebase.firestore.ListenerRegistration
import com.example.chatnova.databinding.ActivityHomeBinding
import com.example.chatnova.notification.FcmTokenManager
import com.example.chatnova.notification.InAppNotificationRepository
import com.example.chatnova.notification.IncomingCallRouter
import com.example.chatnova.ui.auth.LoginActivity
import com.example.chatnova.ui.chat.ChatActivity
import com.example.chatnova.ui.contacts.ContactRequestsActivity
import com.example.chatnova.ui.notifications.NotificationActivity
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
    private val contactRepository = ContactRepository()
    private val inAppNotifications = InAppNotificationRepository()
    private var notificationListener: ListenerRegistration? = null
    private lateinit var internetMonitor: InternetConnectivityMonitor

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
        ThemePalette.apply(this, binding.root)

        internetMonitor = InternetConnectivityMonitor(this) { connected ->
            binding.tvHomeNetworkStatus.text =
                if (connected) "Internet connected" else "No internet"
            binding.tvHomeNetworkStatus.setTextColor(
                if (connected) android.graphics.Color.parseColor("#20A86B")
                else ContextCompat.getColor(this, com.example.chatnova.R.color.error)
            )
        }

        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            openLogin()
            return
        }

        val pendingIncomingCall = IncomingCallRouter.createIntent(this, intent)
        if (pendingIncomingCall == null) {
            requestNotificationPermission()
        }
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

            openUserOrRequest(user)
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
            ThemePalette.apply(this, binding.root)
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

        binding.btnOpenUserSearch.setOnClickListener {
            openUserSearch()
        }

        binding.btnNotifications.setOnClickListener {
            startActivity(Intent(this, NotificationActivity::class.java))
        }

        notificationListener = inAppNotifications.listenUnreadCount(
            currentUser.uid,
            onCount = { count ->
                runOnUiThread {
                    binding.tvNotificationBadge.visibility =
                        if (count == 0) View.GONE else View.VISIBLE
                    binding.tvNotificationBadge.text =
                        if (count > 99) "99+" else count.toString()
                }
            },
            onError = { error ->
                android.util.Log.w("HomeActivity", "Notification badge unavailable: $error")
            }
        )

        binding.btnCloseUserSearch.setOnClickListener {
            closeUserSearch()
        }

        binding.etSearchUsers.setOnEditorActionListener { view, _, _ ->
            getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(view.windowToken, 0)
            view.clearFocus()
            true
        }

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

        binding.btnChat.setOnClickListener {
            binding.rvUsers.smoothScrollToPosition(0)
        }

        binding.btnProfile.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        binding.btnGroups.setOnClickListener {
            startActivity(Intent(this, GroupListActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        pendingIncomingCall?.let { callIntent ->
            binding.root.post {
                if (!isFinishing && !isDestroyed) {
                    startActivity(callIntent)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::internetMonitor.isInitialized) internetMonitor.start()
    }

    override fun onStop() {
        if (::internetMonitor.isInitialized) internetMonitor.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingCallRouter.createIntent(this, intent)?.let { callIntent ->
            startActivity(callIntent)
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
        // Re-prompt once after the full-screen call access flow was updated.
        if (preferences.getBoolean("full_screen_prompted_v2", false)) return
        preferences.edit().putBoolean("full_screen_prompted_v2", true).apply()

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

    private fun openUserOrRequest(user: ChatUser) {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        contactRepository.checkCanCommunicate(currentUid, user.uid) { allowed, reason ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (allowed) {
                    openChat(user)
                    return@runOnUiThread
                }
                val requestRequired =
                    reason == "You need to accept a contact request before starting a conversation."
                if (!requestRequired) {
                    Toast.makeText(
                        this,
                        reason ?: "Could not verify contact access.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }

                AlertDialog.Builder(this)
                    .setTitle(user.name)
                    .setMessage(reason)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Send request") { _, _ ->
                        contactRepository.sendRequest(currentUid, user.uid) { sent, error ->
                            runOnUiThread {
                                if (!sent && error?.contains("already connected", ignoreCase = true) == true) {
                                    openChat(user)
                                    return@runOnUiThread
                                }
                                Toast.makeText(
                                    this,
                                    if (sent) "Contact request sent." else error ?: "Could not send request.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    .setNeutralButton("Report") { _, _ ->
                        contactRepository.reportUser(
                            currentUid, user.uid, "OTHER", ""
                        ) { _, error ->
                            if (error != null) runOnUiThread {
                                Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .show()
            }
        }
    }

    private fun openChat(user: ChatUser) {
        startActivity(Intent(this, ChatActivity::class.java).apply {
            putExtra("otherUserUid", user.uid)
            putExtra("otherUserName", user.name)
            putExtra("otherUserEmail", user.email)
        })
    }

    private fun openUserSearch() {
        binding.tvHomeTitle.visibility = View.GONE
        binding.btnOpenUserSearch.visibility = View.GONE
        binding.etSearchUsers.visibility = View.VISIBLE
        binding.btnCloseUserSearch.visibility = View.VISIBLE
        binding.etSearchUsers.requestFocus()

        binding.etSearchUsers.post {
            getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(binding.etSearchUsers, 0)
        }
    }

    private fun closeUserSearch() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(binding.etSearchUsers.windowToken, 0)

        binding.etSearchUsers.setText("")
        binding.etSearchUsers.clearFocus()
        binding.etSearchUsers.visibility = View.GONE
        binding.btnCloseUserSearch.visibility = View.GONE
        binding.btnOpenUserSearch.visibility = View.VISIBLE
        binding.tvHomeTitle.visibility = View.VISIBLE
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

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) ThemePalette.apply(this, binding.root)
        updateUserProfileHeader()
    }

    private fun updateUserProfileHeader() {
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        UserRepository().getUserProfile(
            uid = currentUser.uid,
            onSuccess = { profile ->
                runOnUiThread {
                    val displayName = profile?.name?.takeIf { it.isNotBlank() }
                        ?: currentUser.displayName?.takeIf { it.isNotBlank() }
                        ?: currentUser.email?.substringBefore("@")
                        ?: "User"

                    binding.tvWelcome.text = "Welcome, $displayName!"

                    val photoUrl = profile?.photoUrl?.takeIf { it.isNotBlank() }
                        ?: currentUser.photoUrl?.toString().orEmpty()

                    if (photoUrl.isNotBlank()) {
                        binding.ivHomeAvatar.visibility = View.VISIBLE
                        binding.tvHomeInitial.visibility = View.GONE
                        Glide.with(this)
                            .load(photoUrl)
                            .circleCrop()
                            .into(binding.ivHomeAvatar)
                    } else {
                        binding.ivHomeAvatar.visibility = View.GONE
                        binding.tvHomeInitial.visibility = View.VISIBLE
                        binding.tvHomeInitial.text = displayName.firstOrNull()
                            ?.uppercaseChar()
                            ?.toString() ?: "C"
                    }
                }
            },
            onError = { _ -> }
        )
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

    override fun onDestroy() {
        notificationListener?.remove()
        notificationListener = null
        super.onDestroy()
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
