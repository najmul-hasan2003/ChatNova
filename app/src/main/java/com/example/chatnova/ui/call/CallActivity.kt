package com.example.chatnova.ui.call

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.chatnova.data.call.CallIceCandidate
import com.example.chatnova.data.call.CallRepository
import com.example.chatnova.R
import com.example.chatnova.data.call.CallSession
import com.example.chatnova.data.repository.ChatRepository
import com.example.chatnova.databinding.ActivityCallBinding
import com.example.chatnova.webrtc.CallPermissionHelper
import com.example.chatnova.webrtc.WebRtcCallClient
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.VideoTrack

class CallActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IS_CALLER = "isCaller"
        const val EXTRA_CALL_ID = "callId"
        const val EXTRA_OTHER_UID = "otherUid"
        const val EXTRA_OTHER_NAME = "otherName"
        const val EXTRA_CALL_TYPE = "callType"
        const val EXTRA_NOTIFICATION_ACCEPT = "notificationAccept"
        const val EXTRA_NOTIFICATION_DECLINE = "notificationDecline"
        const val EXTRA_RESTORE_ACTIVE_CALL = "restoreActiveCall"
    }

    private lateinit var binding: ActivityCallBinding

    private val callRepository = CallRepository()

    private var webRtcClient: WebRtcCallClient? = null

    private var currentUid = ""
    private var currentName = ""
    private var otherUid = ""
    private var otherName = ""
    private var callId = ""

    private var isCaller = false
    private var isVideoCall = false

    private var acceptingIncoming = false
    private var webRtcInitialized = false
    private var remoteDescriptionSet = false
    private var callFinished = false

    private var callListener: ListenerRegistration? = null
    private var iceListener: ListenerRegistration? = null

    private val pendingLocalIceCandidates =
        mutableListOf<IceCandidate>()

    private val pendingRemoteIceCandidates =
        mutableListOf<IceCandidate>()

    private var microphoneEnabled = true
    private var speakerEnabled = false
    private var cameraEnabled = true

    private var callStartedAt = 0L
    private var callLogWritten = false
    private var screenSharing = false
    private var restoreActiveCall = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val permissionData = result.data
        if (result.resultCode != RESULT_OK || permissionData == null) return@registerForActivityResult
        CallForegroundService.setScreenShareMode(this, true)
        timerHandler.postDelayed({
            if (callFinished || isDestroyed) return@postDelayed
            val started = webRtcClient?.startScreenShare(permissionData) == true
            if (started) {
                screenSharing = true
                binding.btnScreenShare.setIconResource(R.drawable.ic_stop_screen_share)
                binding.btnScreenShare.contentDescription = "Stop screen sharing"
            } else {
                CallForegroundService.setScreenShareMode(this, false)
                Toast.makeText(this, "Could not start screen sharing.", Toast.LENGTH_LONG).show()
            }
        }, 500L)
    }

    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null
    private var controlsConnected = false
    private var callAccepted = false
    private var controlsVisible = false
    private var controlsAutoHideRunnable: Runnable? = null

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->

            val audioGranted =
                result[Manifest.permission.RECORD_AUDIO] == true ||
                        CallPermissionHelper.hasAudioPermission(this)

            val cameraGranted =
                !isVideoCall ||
                        result[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED

            if (audioGranted && cameraGranted) {

                if (restoreActiveCall) resumeOngoingCall() else initializeCall()

                if (!restoreActiveCall && !isCaller && acceptingIncoming) {
                    acceptingIncoming = false
                    beginAcceptIncomingCall()
                }

            } else {

                Toast.makeText(
                    this,
                    "Microphone and camera permissions are required.",
                    Toast.LENGTH_LONG
                ).show()

                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })

        binding = ActivityCallBinding.inflate(layoutInflater)

        // Keep the local camera surface above the remote SurfaceView. Set this
        // before attaching either renderer to the window.
        binding.localVideoView.setZOrderOnTop(true)
        binding.remoteVideoView.setZOrderMediaOverlay(false)

        setContentView(binding.root)

        val user = FirebaseAuth.getInstance().currentUser

        if (user == null) {
            finish()
            return
        }

        currentUid = user.uid

        currentName = user.displayName
            ?: user.email?.substringBefore("@")
                    ?: "ChatNova User"

        isCaller = intent.getBooleanExtra(
            EXTRA_IS_CALLER,
            false
        )

        callId = intent.getStringExtra(
            EXTRA_CALL_ID
        ).orEmpty()
        restoreActiveCall = intent.getBooleanExtra(EXTRA_RESTORE_ACTIVE_CALL, false)
        if (callId.isNotBlank()) {
            getSystemService(NotificationManager::class.java)
                .cancel(callId.hashCode())
        }

        otherUid = intent.getStringExtra(
            EXTRA_OTHER_UID
        ).orEmpty()

        otherName = intent.getStringExtra(
            EXTRA_OTHER_NAME
        ).orEmpty()

        isVideoCall =
            intent.getStringExtra(EXTRA_CALL_TYPE)
                ?.equals(CallSession.TYPE_VIDEO, true) == true

        if (otherUid.isBlank() || otherUid == currentUid) {
            // Ignore a stale/self incoming-call notification silently.
            if (!isCaller && otherUid == currentUid && callId.isNotBlank()) {
                getSystemService(NotificationManager::class.java)
                    .cancel(callId.hashCode())
                finish()
                return
            }

            Toast.makeText(
                this,
                "Invalid call user.",
                Toast.LENGTH_SHORT
            ).show()

            finish()
            return
        }

        if (!isCaller && callId.isBlank()) {
            finish()
            return
        }

        setupCallScreen()
        setupCallButtons()

        when {
            restoreActiveCall -> requestCallPermissions()
            isCaller -> requestCallPermissions()
            intent.getBooleanExtra(EXTRA_NOTIFICATION_DECLINE, false) ->
                rejectIncomingCall()
            intent.getBooleanExtra(EXTRA_NOTIFICATION_ACCEPT, false) ->
                acceptIncomingCall()
            else -> listenForIncomingCall()
        }
    }

    // ---------------------------------------------------------
    // CALL SCREEN
    // ---------------------------------------------------------

    private fun setupCallScreen() {

        binding.tvCallName.text = otherName

        binding.tvCallStatus.text =
            if (isCaller) "Calling..." else "Incoming call"

        binding.tvAudioPlaceholder.visibility =
            if (isVideoCall) View.GONE else View.VISIBLE

        binding.localVideoView.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE

        binding.remoteVideoView.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE

        binding.btnCamera.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE
        binding.btnScreenShare.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE
        binding.btnSwitchCamera.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE

        binding.btnAccept.visibility =
            if (isCaller) View.GONE else View.VISIBLE
        binding.btnReject.visibility =
            if (isCaller) View.GONE else View.VISIBLE

        binding.layoutIncomingActions.visibility =
            if (isCaller) View.GONE else View.VISIBLE
        binding.layoutCallControls.visibility =
            if (isCaller) View.VISIBLE else View.GONE
        controlsVisible = isCaller

        updateCallControlIcons()
        setupPreviewDragging()
        binding.remoteVideoView.setOnClickListener { toggleCallControls() }
        binding.tvAudioPlaceholder.setOnClickListener { toggleCallControls() }
        binding.tvCallName.setOnClickListener { toggleCallControls() }
        binding.tvCallStatus.setOnClickListener { toggleCallControls() }
    }

    private fun setupPreviewDragging() {
        val preview = binding.localVideoView
        var lastRawX = 0f
        var lastRawY = 0f

        preview.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val root = binding.root
                    val dx = event.rawX - lastRawX
                    val dy = event.rawY - lastRawY
                    val minX = -view.left.toFloat()
                    val maxX = (root.width - view.right).toFloat()
                    val minY = -view.top.toFloat()
                    val maxY = (root.height - view.bottom).toFloat()
                    view.translationX = (view.translationX + dx).coerceIn(minX, maxX)
                    view.translationY = (view.translationY + dy).coerceIn(minY, maxY)
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    showCallControls()
                    view.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun updateCallControlIcons() {
        binding.btnMute.setIconResource(
            if (microphoneEnabled) R.drawable.ic_call_mic_on else R.drawable.ic_call_mic_off
        )
        binding.btnMute.contentDescription =
            if (microphoneEnabled) "Mute microphone" else "Turn microphone on"
        binding.btnMute.backgroundTintList = ColorStateList.valueOf(
            android.graphics.Color.parseColor(if (microphoneEnabled) "#344256" else "#C43D4B")
        )

        binding.btnSpeaker.setIconResource(
            if (speakerEnabled) R.drawable.ic_call_speaker_on else R.drawable.ic_call_speaker_off
        )
        binding.btnSpeaker.contentDescription =
            if (speakerEnabled) "Turn speaker off" else "Turn speaker on"
        binding.btnSpeaker.backgroundTintList = ColorStateList.valueOf(
            android.graphics.Color.parseColor(if (speakerEnabled) "#596BFF" else "#344256")
        )

        binding.btnCamera.setIconResource(
            if (cameraEnabled) R.drawable.ic_call_camera_on else R.drawable.ic_call_camera_off
        )
        binding.btnCamera.contentDescription =
            if (cameraEnabled) "Turn camera off" else "Turn camera on"
        binding.btnCamera.backgroundTintList = ColorStateList.valueOf(
            android.graphics.Color.parseColor(if (cameraEnabled) "#344256" else "#C43D4B")
        )
    }

    private fun toggleCallControls() {
        if (!isCaller && !webRtcInitialized) return
        if (controlsVisible) hideCallControls() else showCallControls()
    }

    private fun showCallControls() {
        if (!::binding.isInitialized || callFinished) return
        binding.layoutCallControls.visibility = View.VISIBLE
        controlsVisible = true
        scheduleCallControlsAutoHide()
    }

    private fun hideCallControls() {
        controlsAutoHideRunnable?.let(timerHandler::removeCallbacks)
        controlsAutoHideRunnable = null
        binding.layoutCallControls.visibility = View.GONE
        controlsVisible = false
    }

    private fun scheduleCallControlsAutoHide() {
        controlsAutoHideRunnable?.let(timerHandler::removeCallbacks)
        if (!callAccepted || !controlsVisible) return
        controlsAutoHideRunnable = Runnable {
            if (callAccepted && !callFinished) {
                binding.layoutCallControls.visibility = View.GONE
                controlsVisible = false
            }
        }.also { timerHandler.postDelayed(it, 3_500L) }
    }

    private fun setupCallButtons() {

        binding.btnMute.setOnClickListener {
            microphoneEnabled = !microphoneEnabled
            webRtcClient?.setMicrophoneEnabled(microphoneEnabled)
            updateCallControlIcons()
        }

        binding.btnSpeaker.setOnClickListener {
            speakerEnabled = !speakerEnabled
            webRtcClient?.setSpeakerEnabled(speakerEnabled)
            updateCallControlIcons()
        }

        binding.btnCamera.setOnClickListener {
            cameraEnabled = !cameraEnabled
            webRtcClient?.setCameraEnabled(cameraEnabled)
            updateCallControlIcons()
        }

        binding.btnSwitchCamera.setOnClickListener {
            webRtcClient?.switchCamera()
        }

        binding.btnScreenShare.setOnClickListener {
            if (!isVideoCall || !callAccepted) {
                Toast.makeText(this, "Screen sharing is available after the call connects.", Toast.LENGTH_SHORT).show()
            } else if (screenSharing) {
                webRtcClient?.stopScreenShare()
                screenSharing = false
                binding.btnScreenShare.setIconResource(R.drawable.ic_screen_share)
            binding.btnScreenShare.contentDescription = "Share screen"
                CallForegroundService.setScreenShareMode(this, false)
            } else {
                val manager = getSystemService(android.media.projection.MediaProjectionManager::class.java)
                screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            }
        }

        binding.layoutCallControls.setOnClickListener { /* Keep taps on controls from toggling the bar. */ }
        binding.layoutIncomingActions.setOnClickListener { /* Keep taps on actions local. */ }

        binding.btnEndCall.setOnClickListener {
            endCall()
        }

        binding.btnReject.setOnClickListener {
            rejectIncomingCall()
        }

        binding.btnAccept.setOnClickListener {
            acceptIncomingCall()
        }
    }

    // ---------------------------------------------------------
    // PERMISSIONS
    // ---------------------------------------------------------

    private fun requestCallPermissions() {

        val permissions =
            CallPermissionHelper.requiredPermissions(
                isVideoCall
            )

        val missingPermissions = permissions.filter { permission ->

            ContextCompat.checkSelfPermission(
                this,
                permission
            ) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isEmpty()) {
            if (restoreActiveCall) resumeOngoingCall() else initializeCall()
        } else {
            permissionLauncher.launch(
                missingPermissions.toTypedArray()
            )
        }
    }

    // ---------------------------------------------------------
    // WEBRTC INITIALIZATION
    // ---------------------------------------------------------

    private fun createWebRtcListener() = object : WebRtcCallClient.Listener {
        override fun onLocalIceCandidate(candidate: IceCandidate) {
            runOnUiThread { sendLocalIceCandidate(candidate) }
        }

        override fun onConnectionStateChanged(state: PeerConnection.IceConnectionState) {
            runOnUiThread {
                if (callFinished || isDestroyed) return@runOnUiThread
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        binding.tvCallStatus.text = "Connected"
                        controlsConnected = true
                        callAccepted = true
                        startCallTimer()
                        scheduleCallControlsAutoHide()
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED ->
                        binding.tvCallStatus.text = "Connection interrupted"
                    PeerConnection.IceConnectionState.FAILED ->
                        binding.tvCallStatus.text = "Connection failed"
                    PeerConnection.IceConnectionState.CLOSED ->
                        binding.tvCallStatus.text = "Call closed"
                    else -> Unit
                }
            }
        }

        override fun onRemoteVideoTrack(track: VideoTrack) {
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                binding.tvAudioPlaceholder.visibility = View.GONE
                binding.remoteVideoView.visibility = View.VISIBLE
            }
        }

        override fun onError(message: String) {
            runOnUiThread { showError(message) }
        }
    }

    private fun resumeOngoingCall() {
        if (callFinished || isFinishing || webRtcInitialized) return
        val localView = if (isVideoCall) binding.localVideoView else null
        val remoteView = if (isVideoCall) binding.remoteVideoView else null
        val client = CallForegroundService.reattachRetainedClient(
            createWebRtcListener(),
            localView,
            remoteView
        )
        if (client == null) {
            showError("The ongoing call could not be restored. End it from the call notification and call again.")
            return
        }

        webRtcClient = client
        webRtcInitialized = true
        callAccepted = true
        controlsConnected = true
        binding.tvCallStatus.text = "Reconnected"
        if (isVideoCall) {
            binding.tvAudioPlaceholder.visibility = View.GONE
            binding.localVideoView.visibility = View.VISIBLE
            binding.remoteVideoView.visibility = View.VISIBLE
        }
        CallForegroundService.retainClient(client)
        CallForegroundService.start(this, isVideoCall, otherName, otherUid, isCaller, callId)

        callListener = callRepository.listenCall(
            callId = callId,
            onCallUpdated = { session ->
                runOnUiThread {
                    if (session == null || callFinished || isDestroyed) return@runOnUiThread
                    when (session.status) {
                        CallSession.STATUS_ACCEPTED -> {
                            binding.tvCallStatus.text = "Connected"
                            callAccepted = true
                        }
                        CallSession.STATUS_ENDED,
                        CallSession.STATUS_REJECTED,
                        CallSession.STATUS_MISSED,
                        CallSession.STATUS_BUSY -> finishAfterDelay(session.status)
                    }
                }
            },
            onError = { error -> runOnUiThread { showError(error) } }
        )
        listenToRemoteIceCandidates(listenToCaller = !isCaller)
    }

    private fun initializeCall() {

        if (callFinished || isFinishing || webRtcInitialized) {
            return
        }

        val listener = createWebRtcListener()

        val client = WebRtcCallClient(
            applicationContext,
            listener
        )

        val initialized = client.initialize(
            isVideoCall = isVideoCall,
            localView = if (isVideoCall) {
                binding.localVideoView
            } else {
                null
            },
            remoteView = if (isVideoCall) {
                binding.remoteVideoView
            } else {
                null
            }
        )

        if (!initialized) {
            client.release()
            showError("Unable to initialize WebRTC.")
            return
        }

        webRtcClient = client
        webRtcInitialized = true
        CallForegroundService.retainClient(client)
        try {
            CallForegroundService.start(this, isVideoCall, otherName, otherUid, isCaller, callId)
        } catch (error: Exception) {
            CallForegroundService.releaseRetainedClient()
            showError(error.localizedMessage ?: "Could not keep the call active in background.")
        }

        // initialize() already creates the PeerConnection
        // in the current WebRtcCallClient implementation.
        // Do not create it a second time.

        if (isVideoCall) {
            binding.localVideoView.visibility = View.VISIBLE
            binding.remoteVideoView.visibility = View.VISIBLE

        }

        if (isCaller) {
            createOutgoingCall()
        } else {
            binding.tvCallStatus.text = "Ready to answer"
        }
    }

    // ---------------------------------------------------------
    // OUTGOING CALL
    // ---------------------------------------------------------

    private fun createOutgoingCall() {

        if (callFinished) return

        binding.tvCallStatus.text = "Creating call..."

        webRtcClient?.createOffer { offerSdp ->

            if (callFinished) return@createOffer

            if (offerSdp.isNullOrBlank()) {
                showError("Could not create call offer.")
                return@createOffer
            }

            callRepository.createCall(
                callerUid = currentUid,
                callerName = currentName,
                receiverUid = otherUid,
                receiverName = otherName,
                callType = if (isVideoCall) {
                    CallSession.TYPE_VIDEO
                } else {
                    CallSession.TYPE_AUDIO
                },
                offerSdp = offerSdp
            ) { success, newCallId, error ->

                runOnUiThread {

                    if (callFinished) return@runOnUiThread

                    if (!success) {
                        showError(
                            error ?: "Could not start call."
                        )
                        return@runOnUiThread
                    }

                    callId = newCallId
                    CallForegroundService.start(this, isVideoCall, otherName, otherUid, isCaller, callId)

                    binding.tvCallStatus.text = "Ringing..."

                    listenToCallDocument()

                    listenToRemoteIceCandidates(
                        listenToCaller = false
                    )

                    flushPendingIceCandidates()
                }
            }
        }
    }

    // ---------------------------------------------------------
    // INCOMING CALL
    // ---------------------------------------------------------

    private fun listenForIncomingCall() {

        binding.tvCallStatus.text = "Incoming call"

        callListener?.remove()

        callListener = callRepository.listenCall(
            callId = callId,

            onCallUpdated = { session ->

                runOnUiThread {

                    if (session == null || callFinished) {
                        return@runOnUiThread
                    }

                    when (session.status) {

                        CallSession.STATUS_ENDED,
                        CallSession.STATUS_REJECTED,
                        CallSession.STATUS_MISSED,
                        CallSession.STATUS_BUSY -> {

                            binding.tvCallStatus.text = "Call ended"
                            finishAfterDelay(session.status)
                        }

                        else -> Unit
                    }
                }
            },

            onError = { error ->

                runOnUiThread {
                    showError(error)
                }
            }
        )
    }

    private fun acceptIncomingCall() {

        if (callFinished) return

        if (
            !CallPermissionHelper.hasAudioPermission(this) ||
            (
                    isVideoCall &&
                            !CallPermissionHelper.hasVideoPermissions(this)
                    )
        ) {

            acceptingIncoming = true
            requestCallPermissions()
            return
        }

        initializeCall()
        beginAcceptIncomingCall()
    }

    private fun beginAcceptIncomingCall() {

        if (callFinished || !webRtcInitialized) {
            return
        }

        binding.btnAccept.isEnabled = false
        binding.btnReject.isEnabled = false
        binding.layoutIncomingActions.visibility = View.GONE
        showCallControls()

        binding.tvCallStatus.text = "Connecting..."

        callListener?.remove()

        callListener = callRepository.listenCall(
            callId = callId,

            onCallUpdated = { session ->

                if (session == null || callFinished) {
                    return@listenCall
                }

                if (
                    session.offerSdp.isNotBlank() &&
                    !remoteDescriptionSet
                ) {
                    runOnUiThread {
                        handleIncomingOffer(session.offerSdp)
                    }
                }

                if (
                    session.status == CallSession.STATUS_ENDED ||
                    session.status == CallSession.STATUS_REJECTED
                ) {
                    runOnUiThread {
                        binding.tvCallStatus.text = "Call ended"
                        finishAfterDelay(session.status)
                    }
                }
            },

            onError = { error ->

                runOnUiThread {
                    showError(error)
                }
            }
        )

        listenToRemoteIceCandidates(
            listenToCaller = true
        )
    }

    // ---------------------------------------------------------
    // SDP OFFER / ANSWER
    // ---------------------------------------------------------

    private fun handleIncomingOffer(
        offerSdp: String
    ) {

        val client = webRtcClient ?: return

        if (remoteDescriptionSet || callFinished) {
            return
        }

        client.setRemoteDescription(
            isOffer = true,
            sdp = offerSdp
        ) { success ->

            if (callFinished) return@setRemoteDescription

            if (!success) {
                showError("Could not receive call offer.")
                return@setRemoteDescription
            }

            remoteDescriptionSet = true

            flushPendingIceCandidates()

            client.createAnswer { answerSdp ->

                if (callFinished) return@createAnswer

                if (answerSdp.isNullOrBlank()) {
                    showError("Could not create call answer.")
                    return@createAnswer
                }

                callRepository.acceptCall(
                    callId = callId,
                    answerSdp = answerSdp
                ) { accepted, error ->

                    runOnUiThread {

                        if (callFinished) {
                            return@runOnUiThread
                        }

                        if (!accepted) {
                            showError(
                                error ?: "Could not accept call."
                            )
                            return@runOnUiThread
                        }

                        binding.tvCallStatus.text = "Connecting..."
                        callAccepted = true

                        binding.btnAccept.visibility = View.GONE
                        binding.btnReject.visibility = View.GONE
                        binding.layoutIncomingActions.visibility = View.GONE
                        showCallControls()

                        flushPendingIceCandidates()
                    }
                }
            }
        }
    }

    private fun listenToCallDocument() {

        callListener?.remove()

        callListener = callRepository.listenCall(
            callId = callId,

            onCallUpdated = { session ->

                if (session == null || callFinished) {
                    return@listenCall
                }

                runOnUiThread {

                    when (session.status) {

                        CallSession.STATUS_ACCEPTED -> {
                            callAccepted = true
                            getSystemService(NotificationManager::class.java)
                                .cancel(callId.hashCode() + 10)
                            scheduleCallControlsAutoHide()

                            if (
                                !remoteDescriptionSet &&
                                session.answerSdp.isNotBlank()
                            ) {
                                setRemoteAnswer(session.answerSdp)
                            }
                        }

                        CallSession.STATUS_REJECTED -> {
                            binding.tvCallStatus.text = "Call rejected"
                            finishAfterDelay(CallSession.STATUS_REJECTED)
                        }

                        CallSession.STATUS_BUSY -> {
                            binding.tvCallStatus.text = "User is busy"
                            finishAfterDelay(CallSession.STATUS_BUSY)
                        }

                        CallSession.STATUS_MISSED -> {
                            binding.tvCallStatus.text = "Missed call"
                            finishAfterDelay(CallSession.STATUS_MISSED)
                        }

                        CallSession.STATUS_ENDED -> {
                            binding.tvCallStatus.text = "Call ended"
                            finishAfterDelay(session.status)
                        }
                    }
                }
            },

            onError = { error ->

                runOnUiThread {
                    showError(error)
                }
            }
        )
    }

    private fun setRemoteAnswer(
        answerSdp: String
    ) {

        if (remoteDescriptionSet || callFinished) {
            return
        }

        webRtcClient?.setRemoteDescription(
            isOffer = false,
            sdp = answerSdp
        ) { success ->

            runOnUiThread {

                if (callFinished) return@runOnUiThread

                if (success) {

                    remoteDescriptionSet = true

                    binding.tvCallStatus.text = "Connecting..."

                    flushPendingIceCandidates()

                } else {
                    showError("Could not connect the call.")
                }
            }
        }
    }

    // ---------------------------------------------------------
    // ICE CANDIDATES
    // ---------------------------------------------------------

    private fun listenToRemoteIceCandidates(
        listenToCaller: Boolean
    ) {

        iceListener?.remove()

        iceListener = callRepository.listenIceCandidates(
            callId = callId,
            listenToCallerCandidates = listenToCaller,

            onCandidate = { candidate ->

                val ice = IceCandidate(
                    candidate.sdpMid,
                    candidate.sdpMLineIndex,
                    candidate.sdp
                )

                runOnUiThread {

                    if (callFinished) return@runOnUiThread

                    if (remoteDescriptionSet) {
                        webRtcClient?.addRemoteIceCandidate(ice)
                    } else {
                        pendingRemoteIceCandidates.add(ice)
                    }
                }
            },

            onError = { error ->

                runOnUiThread {
                    android.util.Log.e(
                        "ChatNovaCall",
                        error
                    )
                }
            }
        )
    }

    private fun sendLocalIceCandidate(
        candidate: IceCandidate
    ) {

        if (callFinished) return

        if (callId.isBlank()) {
            pendingLocalIceCandidates.add(candidate)
            return
        }

        uploadLocalIceCandidate(candidate)
    }

    private fun uploadLocalIceCandidate(
        candidate: IceCandidate
    ) {

        val item = CallIceCandidate(
            sdp = candidate.sdp,
            sdpMid = candidate.sdpMid,
            sdpMLineIndex = candidate.sdpMLineIndex,
            createdAt = System.currentTimeMillis()
        )

        callRepository.addIceCandidate(
            callId = callId,
            isCaller = isCaller,
            candidate = item
        ) { success, error ->

            if (!success) {
                android.util.Log.e(
                    "ChatNovaCall",
                    error ?: "ICE candidate upload failed."
                )
            }
        }
    }

    private fun flushPendingIceCandidates() {

        if (callId.isBlank() || callFinished) {
            return
        }

        val localCandidates =
            pendingLocalIceCandidates.toList()

        pendingLocalIceCandidates.clear()

        localCandidates.forEach { candidate ->
            uploadLocalIceCandidate(candidate)
        }

        if (remoteDescriptionSet) {

            val remoteCandidates =
                pendingRemoteIceCandidates.toList()

            pendingRemoteIceCandidates.clear()

            remoteCandidates.forEach { candidate ->
                webRtcClient?.addRemoteIceCandidate(candidate)
            }
        }
    }

    // ---------------------------------------------------------
    // CALL DURATION
    // ---------------------------------------------------------

    private fun startCallTimer() {

        if (callStartedAt != 0L || callFinished) {
            return
        }

        callStartedAt = System.currentTimeMillis()

        binding.tvCallDuration.visibility = View.VISIBLE

        val runnable = object : Runnable {

            override fun run() {

                if (callFinished) return

                val seconds =
                    (
                            System.currentTimeMillis() -
                                    callStartedAt
                            ) / 1000L

                val minutes = seconds / 60
                val remainingSeconds = seconds % 60

                binding.tvCallDuration.text =
                    String.format(
                        java.util.Locale.getDefault(),
                        "%02d:%02d",
                        minutes,
                        remainingSeconds
                    )

                timerHandler.postDelayed(
                    this,
                    1000L
                )
            }
        }

        timerRunnable = runnable

        timerHandler.post(runnable)
    }

    // ---------------------------------------------------------
    // END / REJECT CALL
    // ---------------------------------------------------------

    private fun rejectIncomingCall() {
        if (callFinished || isCaller || callId.isBlank()) return

        callFinished = true
        binding.tvCallStatus.text = "Declining call..."

        callRepository.rejectIncomingCall(
            callId = callId,
            receiverUid = currentUid
        ) { rejected, error ->
            runOnUiThread {
                if (!rejected) {
                    android.util.Log.w(
                        "ChatNovaCall",
                        "Incoming call reject was blocked: ${error.orEmpty()}"
                    )
                } else {
                    recordCallLog(CallSession.STATUS_REJECTED)
                }
                finish()
            }
        }
    }

    private fun endCall() {

        if (callFinished) {
            finish()
            return
        }

        callFinished = true
        recordCallLog(CallSession.STATUS_ENDED)
        CallForegroundService.stop(this)

        binding.tvCallStatus.text = "Ending call..."

        timerRunnable?.let {
            timerHandler.removeCallbacks(it)
        }
        controlsAutoHideRunnable?.let {
            timerHandler.removeCallbacks(it)
        }

        if (callId.isBlank()) {
            finish()
            return
        }

        callRepository.updateCallStatus(
            callId,
            CallSession.STATUS_ENDED
        ) { _, _ ->

            runOnUiThread {
                finish()
            }
        }
    }

    private fun recordCallLog(status: String) {
        if (callLogWritten || callId.isBlank() || otherUid.isBlank()) return
        callLogWritten = true

        val durationMs = if (callStartedAt > 0L) {
            (System.currentTimeMillis() - callStartedAt).coerceAtLeast(0L)
        } else {
            0L
        }
        val kind = if (isVideoCall) "Video call" else "Audio call"
        val label = when (status) {
            CallSession.STATUS_REJECTED -> "$kind declined"
            CallSession.STATUS_MISSED -> "$kind missed"
            CallSession.STATUS_BUSY -> "$kind · busy"
            else -> kind
        }

        ChatRepository().sendCallLog(
            chatId = ChatRepository().createChatId(currentUid, otherUid),
            participants = listOf(currentUid, otherUid),
            // Store call history on the caller's side for both participants.
            senderId = if (isCaller) currentUid else otherUid,
            callId = callId,
            callType = if (isVideoCall) CallSession.TYPE_VIDEO else CallSession.TYPE_AUDIO,
            durationMs = durationMs,
            resultLabel = label
        ) { success, error ->
            if (!success) {
                android.util.Log.e("ChatNovaCall", "Could not save call log: ${error.orEmpty()}")
                callLogWritten = false
            }
        }
    }

    private fun finishAfterDelay(status: String = CallSession.STATUS_ENDED) {
        callFinished = true
        recordCallLog(status)
        callListener?.remove()
        iceListener?.remove()
        callListener = null
        iceListener = null
        pendingLocalIceCandidates.clear()
        pendingRemoteIceCandidates.clear()
        timerHandler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }, 1200L)
    }

    // ---------------------------------------------------------
    // ERROR
    // ---------------------------------------------------------

    private fun showError(message: String) {

        if (isFinishing || isDestroyed) {
            return
        }

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()

        binding.tvCallStatus.text = message
    }

    // ---------------------------------------------------------
    // CLEANUP
    // ---------------------------------------------------------

    override fun onDestroy() {

        val keepCallInForeground = webRtcInitialized && !callFinished

        timerRunnable?.let {
            timerHandler.removeCallbacks(it)
        }
        controlsAutoHideRunnable?.let {
            timerHandler.removeCallbacks(it)
        }

        if (keepCallInForeground) {
            // Keep media and signaling alive; detach dead Activity surfaces so the
            // ongoing-call notification can safely reattach them later.
            callListener?.remove()
            iceListener?.remove()
            callListener = null
            iceListener = null
            webRtcClient?.detachUi()
            webRtcClient?.let(CallForegroundService::retainClient)
        } else {
            callListener?.remove()
            iceListener?.remove()
            callListener = null
            iceListener = null
            pendingLocalIceCandidates.clear()
            pendingRemoteIceCandidates.clear()
            CallForegroundService.stop(this)
            webRtcClient = null
            webRtcInitialized = false
        }

        super.onDestroy()
    }
}
