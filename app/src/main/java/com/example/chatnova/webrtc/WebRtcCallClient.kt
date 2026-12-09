package com.example.chatnova.webrtc

import android.content.Context
import android.media.AudioManager
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

class WebRtcCallClient(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onLocalIceCandidate(candidate: IceCandidate)
        fun onConnectionStateChanged(state: PeerConnection.IceConnectionState)
        fun onRemoteVideoTrack(track: VideoTrack)
        fun onError(message: String)
    }

    companion object {
        private const val AUDIO_TRACK_ID = "chatnova_audio"
        private const val VIDEO_TRACK_ID = "chatnova_video"
        private const val STREAM_ID = "chatnova_stream"
    }

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null

    private var eglBase: EglBase? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null

    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private var audioManager: AudioManager? = null

    private var initialized = false
    private var videoEnabled = false
    private var speakerEnabled = false

    // --------------------------------------------------
    // INITIALIZE WEBRTC AND PEER CONNECTION
    // --------------------------------------------------

    fun initialize(
        isVideoCall: Boolean,
        localView: SurfaceViewRenderer? = null,
        remoteView: SurfaceViewRenderer? = null
    ): Boolean {

        if (initialized) return true

        try {
            eglBase = EglBase.create()

            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions
                    .builder(context.applicationContext)
                    .createInitializationOptions()
            )

            val audioModule =
                JavaAudioDeviceModule.builder(context.applicationContext)
                    .createAudioDeviceModule()

            factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioModule)
                .setVideoEncoderFactory(
                    DefaultVideoEncoderFactory(
                        eglBase!!.eglBaseContext,
                        true,
                        true
                    )
                )
                .setVideoDecoderFactory(
                    DefaultVideoDecoderFactory(
                        eglBase!!.eglBaseContext
                    )
                )
                .createPeerConnectionFactory()

            localRenderer = localView
            remoteRenderer = remoteView

            localRenderer?.let {
                it.init(eglBase!!.eglBaseContext, null)
                it.setEnableHardwareScaler(true)
                it.setMirror(true)
            }

            remoteRenderer?.let {
                it.init(eglBase!!.eglBaseContext, null)
                it.setEnableHardwareScaler(true)
                it.setMirror(false)
            }

            audioManager =
                context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION

            createAudioTrack()

            if (isVideoCall) {
                createVideoTrack()
            }

            // IMPORTANT:
            // PeerConnection creation requires initialized = true.
            initialized = true

            // Create PeerConnection automatically for both
            // outgoing and incoming calls.
            if (!createPeerConnection()) {
                throw IllegalStateException(
                    "Could not create PeerConnection."
                )
            }

            return true

        } catch (error: Exception) {

            listener.onError(
                error.localizedMessage ?: "WebRTC initialization failed."
            )

            release()
            return false
        }
    }

    // --------------------------------------------------
    // CREATE AUDIO TRACK
    // --------------------------------------------------

    private fun createAudioTrack() {

        val currentFactory = factory ?: return

        audioSource =
            currentFactory.createAudioSource(MediaConstraints())

        audioTrack =
            currentFactory.createAudioTrack(
                AUDIO_TRACK_ID,
                audioSource
            )

        audioTrack?.setEnabled(true)
    }

    // --------------------------------------------------
    // CREATE VIDEO TRACK
    // --------------------------------------------------

    private fun createVideoTrack() {

        val currentFactory = factory ?: return

        videoSource = currentFactory.createVideoSource(false)

        surfaceTextureHelper =
            SurfaceTextureHelper.create(
                "ChatNovaCameraThread",
                eglBase!!.eglBaseContext
            )

        val enumerator = Camera2Enumerator(context)

        var selectedCamera: String? = null

        for (name in enumerator.deviceNames) {
            if (enumerator.isFrontFacing(name)) {
                selectedCamera = name
                break
            }
        }

        if (selectedCamera == null) {
            selectedCamera = enumerator.deviceNames.firstOrNull()
        }

        if (selectedCamera == null) {
            listener.onError("No camera found on this device.")
            return
        }

        val capturer =
            enumerator.createCapturer(selectedCamera, null)

        if (capturer !is CameraVideoCapturer) {
            listener.onError("Could not initialize camera.")
            return
        }

        videoCapturer = capturer

        capturer.initialize(
            surfaceTextureHelper,
            context.applicationContext,
            videoSource!!.capturerObserver
        )

        capturer.startCapture(1280, 720, 24)

        videoTrack =
            currentFactory.createVideoTrack(
                VIDEO_TRACK_ID,
                videoSource
            )

        videoTrack?.setEnabled(true)

        localRenderer?.let { renderer ->
            videoTrack?.addSink(renderer)
        }

        videoEnabled = true
    }

    // --------------------------------------------------
    // CREATE PEER CONNECTION
    // --------------------------------------------------

    fun createPeerConnection(): Boolean {

        if (!initialized) {
            listener.onError("WebRTC is not initialized.")
            return false
        }

        if (peerConnection != null) return true

        val iceServers = listOf(
            PeerConnection.IceServer.builder(
                "stun:stun.l.google.com:19302"
            ).createIceServer()
        )

        val configuration =
            PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics =
                    PeerConnection.SdpSemantics.UNIFIED_PLAN
            }

        peerConnection =
            factory?.createPeerConnection(
                configuration,
                object : PeerConnection.Observer {

                    override fun onSignalingChange(
                        state: PeerConnection.SignalingState
                    ) = Unit

                    override fun onIceConnectionChange(
                        state: PeerConnection.IceConnectionState
                    ) {
                        listener.onConnectionStateChanged(state)
                    }

                    override fun onIceConnectionReceivingChange(
                        receiving: Boolean
                    ) = Unit

                    override fun onIceGatheringChange(
                        state: PeerConnection.IceGatheringState
                    ) = Unit

                    override fun onIceCandidate(
                        candidate: IceCandidate
                    ) {
                        listener.onLocalIceCandidate(candidate)
                    }

                    override fun onIceCandidatesRemoved(
                        candidates: Array<IceCandidate>
                    ) = Unit

                    override fun onAddStream(
                        stream: org.webrtc.MediaStream
                    ) = Unit

                    override fun onRemoveStream(
                        stream: org.webrtc.MediaStream
                    ) = Unit

                    override fun onDataChannel(
                        dataChannel: org.webrtc.DataChannel
                    ) = Unit

                    override fun onRenegotiationNeeded() = Unit

                    override fun onAddTrack(
                        receiver: RtpReceiver,
                        mediaStreams: Array<org.webrtc.MediaStream>
                    ) {
                        val track =
                            receiver.track() as? VideoTrack

                        track?.let {
                            remoteRenderer?.let { renderer ->
                                it.addSink(renderer)
                            }

                            listener.onRemoteVideoTrack(it)
                        }
                    }
                }
            )

        val connection = peerConnection

        if (connection == null) {
            listener.onError("Could not create PeerConnection.")
            return false
        }

        audioTrack?.let {
            connection.addTrack(it, listOf(STREAM_ID))
        }

        videoTrack?.let {
            connection.addTrack(it, listOf(STREAM_ID))
        }

        return true
    }

    // --------------------------------------------------
    // CREATE OFFER
    // --------------------------------------------------

    fun createOffer(callback: (String?) -> Unit) {

        val connection = peerConnection

        if (connection == null) {
            listener.onError("PeerConnection is not available.")
            callback(null)
            return
        }

        connection.createOffer(
            object : SdpObserver {

                override fun onCreateSuccess(
                    description: SessionDescription
                ) {

                    connection.setLocalDescription(
                        object : SdpObserver {

                            override fun onSetSuccess() {
                                callback(description.description)
                            }

                            override fun onSetFailure(error: String) {
                                listener.onError(
                                    "Set local offer failed: $error"
                                )
                                callback(null)
                            }

                            override fun onCreateSuccess(
                                description: SessionDescription
                            ) = Unit

                            override fun onCreateFailure(error: String) {
                                listener.onError(error)
                                callback(null)
                            }
                        },
                        description
                    )
                }

                override fun onSetSuccess() = Unit

                override fun onCreateFailure(error: String) {
                    listener.onError(
                        "Create offer failed: $error"
                    )
                    callback(null)
                }

                override fun onSetFailure(error: String) {
                    listener.onError(error)
                    callback(null)
                }
            },
            MediaConstraints()
        )
    }

    // --------------------------------------------------
    // CREATE ANSWER
    // --------------------------------------------------

    fun createAnswer(callback: (String?) -> Unit) {

        val connection = peerConnection

        if (connection == null) {
            listener.onError("PeerConnection is not available.")
            callback(null)
            return
        }

        connection.createAnswer(
            object : SdpObserver {

                override fun onCreateSuccess(
                    description: SessionDescription
                ) {

                    connection.setLocalDescription(
                        object : SdpObserver {

                            override fun onSetSuccess() {
                                callback(description.description)
                            }

                            override fun onSetFailure(error: String) {
                                listener.onError(
                                    "Set local answer failed: $error"
                                )
                                callback(null)
                            }

                            override fun onCreateSuccess(
                                description: SessionDescription
                            ) = Unit

                            override fun onCreateFailure(error: String) {
                                listener.onError(error)
                                callback(null)
                            }
                        },
                        description
                    )
                }

                override fun onSetSuccess() = Unit

                override fun onCreateFailure(error: String) {
                    listener.onError(
                        "Create answer failed: $error"
                    )
                    callback(null)
                }

                override fun onSetFailure(error: String) {
                    listener.onError(error)
                    callback(null)
                }
            },
            MediaConstraints()
        )
    }

    // --------------------------------------------------
    // SET REMOTE DESCRIPTION
    // --------------------------------------------------

    fun setRemoteDescription(
        isOffer: Boolean,
        sdp: String,
        callback: (Boolean) -> Unit
    ) {

        val connection = peerConnection

        if (connection == null || sdp.isBlank()) {
            callback(false)
            return
        }

        val type = if (isOffer) {
            SessionDescription.Type.OFFER
        } else {
            SessionDescription.Type.ANSWER
        }

        val description =
            SessionDescription(type, sdp)

        connection.setRemoteDescription(
            object : SdpObserver {

                override fun onSetSuccess() {
                    callback(true)
                }

                override fun onSetFailure(error: String) {
                    listener.onError(error)
                    callback(false)
                }

                override fun onCreateSuccess(
                    description: SessionDescription
                ) = Unit

                override fun onCreateFailure(error: String) {
                    listener.onError(error)
                    callback(false)
                }
            },
            description
        )
    }

    // --------------------------------------------------
    // ADD REMOTE ICE CANDIDATE
    // --------------------------------------------------

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    // --------------------------------------------------
    // MICROPHONE CONTROL
    // --------------------------------------------------

    fun setMicrophoneEnabled(enabled: Boolean) {
        audioTrack?.setEnabled(enabled)
    }

    // --------------------------------------------------
    // CAMERA CONTROL
    // --------------------------------------------------

    fun setCameraEnabled(enabled: Boolean) {
        videoEnabled = enabled
        videoTrack?.setEnabled(enabled)
    }

    // --------------------------------------------------
    // SWITCH FRONT / BACK CAMERA
    // --------------------------------------------------

    fun switchCamera() {
        videoCapturer?.switchCamera(null)
    }

    // --------------------------------------------------
    // SPEAKER CONTROL
    // --------------------------------------------------

    fun setSpeakerEnabled(enabled: Boolean) {
        speakerEnabled = enabled
        audioManager?.isSpeakerphoneOn = enabled
    }

    // --------------------------------------------------
    // GET EGL CONTEXT
    // --------------------------------------------------

    fun getEglContext(): EglBase.Context? {
        return eglBase?.eglBaseContext
    }

    // --------------------------------------------------
    // RELEASE WEBRTC RESOURCES
    // --------------------------------------------------

    fun release() {

        try {
            peerConnection?.close()
            peerConnection?.dispose()
            peerConnection = null

            videoCapturer?.stopCapture()
            videoCapturer?.dispose()
            videoCapturer = null

            videoTrack?.dispose()
            videoTrack = null

            videoSource?.dispose()
            videoSource = null

            audioTrack?.dispose()
            audioTrack = null

            audioSource?.dispose()
            audioSource = null

            surfaceTextureHelper?.dispose()
            surfaceTextureHelper = null

            localRenderer?.release()
            localRenderer = null

            remoteRenderer?.release()
            remoteRenderer = null

            factory?.dispose()
            factory = null

            eglBase?.release()
            eglBase = null

            audioManager?.mode = AudioManager.MODE_NORMAL
            audioManager?.isSpeakerphoneOn = false
            audioManager = null

        } catch (error: Exception) {

            listener.onError(
                error.localizedMessage ?: "WebRTC cleanup failed."
            )
        }

        initialized = false
        videoEnabled = false
        speakerEnabled = false
    }
}
