package com.example.chatnova.ui.call

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.chatnova.data.call.CallIceCandidate
import com.example.chatnova.data.call.CallRepository
import com.example.chatnova.data.call.CallSession
import com.example.chatnova.databinding.ActivityCallBinding
import com.example.chatnova.webrtc.CallPermissionHelper
import com.example.chatnova.webrtc.WebRtcCallClient
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.VideoTrack

class CallActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IS_CALLER = "isCaller"
        const val EXTRA_CALL_ID = "callId"
        const val EXTRA_OTHER_UID = "otherUid"
        const val EXTRA_OTHER_NAME = "otherName"
        const val EXTRA_CALL_TYPE = "callType"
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
    private var speakerEnabled = true
    private var cameraEnabled = true

    private var callStartedAt = 0L

    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null

    // Runtime permission result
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

                initializeCall()

                if (!isCaller && acceptingIncoming) {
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

        binding = ActivityCallBinding.inflate(layoutInflater)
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

        if (isCaller) {
            requestCallPermissions()
        } else {
            listenForIncomingCall()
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

        binding.layoutVideoControls.visibility =
            if (isVideoCall) View.VISIBLE else View.GONE

        binding.btnAccept.visibility =
            if (isCaller) View.GONE else View.VISIBLE

        binding.btnReject.visibility =
            if (isCaller) View.GONE else View.VISIBLE
    }

    private fun setupCallButtons() {

        binding.btnMute.setOnClickListener {

            microphoneEnabled = !microphoneEnabled

            webRtcClient?.setMicrophoneEnabled(
                microphoneEnabled
            )

            binding.btnMute.text =
                if (microphoneEnabled) "Mute" else "Unmute"
        }

        binding.btnSpeaker.setOnClickListener {

            speakerEnabled = !speakerEnabled

            webRtcClient?.setSpeakerEnabled(
                speakerEnabled
            )

            binding.btnSpeaker.text =
                if (speakerEnabled) "Speaker" else "Earpiece"
        }

        binding.btnCamera.setOnClickListener {

            cameraEnabled = !cameraEnabled

            webRtcClient?.setCameraEnabled(
                cameraEnabled
            )

            binding.btnCamera.text =
                if (cameraEnabled) "Camera Off" else "Camera On"
        }

        binding.btnSwitchCamera.setOnClickListener {
            webRtcClient?.switchCamera()
        }

        binding.btnEndCall.setOnClickListener {
            endCall(CallSession.STATUS_ENDED)
        }

        binding.btnReject.setOnClickListener {
            endCall(CallSession.STATUS_REJECTED)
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
            initializeCall()
        } else {
            permissionLauncher.launch(
                missingPermissions.toTypedArray()
            )
        }
    }

    // ---------------------------------------------------------
    // WEBRTC INITIALIZATION
    // ---------------------------------------------------------

    private fun initializeCall() {

        if (callFinished || isFinishing || webRtcInitialized) {
            return
        }

        val listener = object : WebRtcCallClient.Listener {

            override fun onLocalIceCandidate(
                candidate: IceCandidate
            ) {
                runOnUiThread {
                    sendLocalIceCandidate(candidate)
                }
            }

            override fun onConnectionStateChanged(
                state: PeerConnection.IceConnectionState
            ) {

                runOnUiThread {

                    if (callFinished) return@runOnUiThread

                    when (state) {

                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {

                            binding.tvCallStatus.text = "Connected"
                            startCallTimer()
                        }

                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            binding.tvCallStatus.text =
                                "Connection interrupted"
                        }

                        PeerConnection.IceConnectionState.FAILED -> {
                            binding.tvCallStatus.text =
                                "Connection failed"
                        }

                        PeerConnection.IceConnectionState.CLOSED -> {
                            binding.tvCallStatus.text = "Call closed"
                        }

                        else -> Unit
                    }
                }
            }

            override fun onRemoteVideoTrack(
                track: VideoTrack
            ) {
                runOnUiThread {
                    binding.tvAudioPlaceholder.visibility = View.GONE
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    showError(message)
                }
            }
        }

        val client = WebRtcCallClient(
            this,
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

                    binding.tvCallStatus.text = "Ringing..."

                    listenToCallDocument()

                    // Caller receives callee ICE candidates.
                    listenToRemoteIceCandidates(
                        listenToCaller = false
                    )

                    // Upload candidates created before callId existed.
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
                            finishAfterDelay()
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

        if (!CallPermissionHelper.hasAudioPermission(this) ||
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
                        finishAfterDelay()
                    }
                }
            },

            onError = { error ->

                runOnUiThread {
                    showError(error)
                }
            }
        )

        // Callee receives caller ICE candidates.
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

            // Apply queued remote ICE candidates.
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

                        binding.btnAccept.visibility = View.GONE
                        binding.btnReject.visibility = View.GONE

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

                            if (
                                !remoteDescriptionSet &&
                                session.answerSdp.isNotBlank()
                            ) {
                                setRemoteAnswer(session.answerSdp)
                            }
                        }

                        CallSession.STATUS_REJECTED -> {
                            binding.tvCallStatus.text = "Call rejected"
                            finishAfterDelay()
                        }

                        CallSession.STATUS_BUSY -> {
                            binding.tvCallStatus.text = "User is busy"
                            finishAfterDelay()
                        }

                        CallSession.STATUS_MISSED -> {
                            binding.tvCallStatus.text = "Missed call"
                            finishAfterDelay()
                        }

                        CallSession.STATUS_ENDED -> {
                            binding.tvCallStatus.text = "Call ended"
                            finishAfterDelay()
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

        // Upload local ICE candidates.
        val localCandidates =
            pendingLocalIceCandidates.toList()

        pendingLocalIceCandidates.clear()

        localCandidates.forEach { candidate ->
            uploadLocalIceCandidate(candidate)
        }

        // Apply remote ICE candidates only after remote SDP is set.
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

    private fun endCall(status: String) {

        if (callFinished) {
            finish()
            return
        }

        callFinished = true

        binding.tvCallStatus.text = "Ending call..."

        timerRunnable?.let {
            timerHandler.removeCallbacks(it)
        }

        if (callId.isBlank()) {
            finish()
            return
        }

        callRepository.updateCallStatus(
            callId,
            status
        ) { _, _ ->

            runOnUiThread {
                finish()
            }
        }
    }

    private fun finishAfterDelay() {

        binding.root.postDelayed({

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

        callFinished = true

        timerRunnable?.let {
            timerHandler.removeCallbacks(it)
        }

        callListener?.remove()
        iceListener?.remove()

        callListener = null
        iceListener = null

        pendingLocalIceCandidates.clear()
        pendingRemoteIceCandidates.clear()

        webRtcClient?.release()
        webRtcClient = null

        webRtcInitialized = false

        super.onDestroy()
    }
}
