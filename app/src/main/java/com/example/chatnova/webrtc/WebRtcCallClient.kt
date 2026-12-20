package com.example.chatnova.webrtc

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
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
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceViewRenderer
import org.webrtc.RendererCommon
import org.webrtc.VideoSource
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

class WebRtcCallClient(
    private val context: Context,
    @Volatile private var listener: Listener
) {

    interface Listener {
        fun onLocalIceCandidate(candidate: IceCandidate)
        fun onConnectionStateChanged(state: PeerConnection.IceConnectionState)
        fun onRemoteVideoTrack(track: VideoTrack)
        fun onError(message: String)
    }

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null

    private var eglBase: EglBase? = null

    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null

    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var localPreviewSink: VideoSink? = null

    companion object {
        private const val TAG = "ChatNovaPreview"
        private const val AUDIO_TRACK_ID = "chatnova_audio"
        private const val VIDEO_TRACK_ID = "chatnova_video"
        private const val STREAM_ID = "chatnova_stream"
    }

    private var audioManager: AudioManager? = null

    private var initialized = false
    private var videoEnabled = false
    private var speakerEnabled = false

    // --------------------------------------------------
    // INITIALIZE WEBRTC
    // --------------------------------------------------

    fun initialize(
        isVideoCall: Boolean,
        localView: SurfaceViewRenderer? = null,
        remoteView: SurfaceViewRenderer? = null
    ): Boolean {

        if (initialized) return true

        try {
            val currentEglBase = EglBase.create()
            eglBase = currentEglBase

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
                        currentEglBase.eglBaseContext,
                        true,
                        true
                    )
                )
                .setVideoDecoderFactory(
                    DefaultVideoDecoderFactory(
                        currentEglBase.eglBaseContext
                    )
                )
                .createPeerConnectionFactory()

            localRenderer = localView
            remoteRenderer = remoteView

            // Renderers are initialized here, but their SurfaceView Z-order is
            // configured in CallActivity BEFORE setContentView(). Do not change
            // SurfaceView Z-order after it has been attached to the window.
            localRenderer?.let { renderer ->
                renderer.init(
                    currentEglBase.eglBaseContext,
                    object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() {
                            Log.d(TAG, "LOCAL RENDERER FIRST FRAME RENDERED")
                        }

                        override fun onFrameResolutionChanged(
                            videoWidth: Int,
                            videoHeight: Int,
                            rotation: Int
                        ) {
                            Log.d(TAG, "LOCAL RENDERER SIZE: ${videoWidth}x${videoHeight}, rotation=$rotation")
                        }
                    }
                )
                renderer.setEnableHardwareScaler(false)
                renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer.setMirror(true)
                Log.d(TAG, "Local SurfaceViewRenderer initialized")
            }

            remoteRenderer?.let { renderer ->
                renderer.init(
                    currentEglBase.eglBaseContext,
                    object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() {
                            Log.d(TAG, "REMOTE RENDERER FIRST FRAME RENDERED")
                        }

                        override fun onFrameResolutionChanged(
                            videoWidth: Int,
                            videoHeight: Int,
                            rotation: Int
                        ) {
                            Log.d(TAG, "REMOTE RENDERER SIZE: ${videoWidth}x${videoHeight}, rotation=$rotation")
                        }
                    }
                )
                renderer.setEnableHardwareScaler(false)
                renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer.setMirror(false)
                Log.d(TAG, "Remote SurfaceViewRenderer initialized")
            }

            audioManager =
                context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION

            createAudioTrack()

            if (isVideoCall) {
                createVideoTrack()
            }

            initialized = true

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
    // CREATE LOCAL VIDEO TRACK AND CAMERA PREVIEW
    // --------------------------------------------------

    private fun createVideoTrack() {

        val currentFactory = factory
            ?: throw IllegalStateException("PeerConnectionFactory unavailable.")

        val renderer = localRenderer
            ?: throw IllegalStateException("Local video preview renderer is missing.")
        val currentEglBase = eglBase
            ?: throw IllegalStateException("WebRTC EGL context is unavailable.")

        val currentVideoSource = currentFactory.createVideoSource(false)
        videoSource = currentVideoSource

        surfaceTextureHelper =
            SurfaceTextureHelper.create(
                "ChatNovaCameraThread",
                currentEglBase.eglBaseContext
            )

        val enumerator = Camera2Enumerator(context)

        var selectedCamera: String? = null

        // Prefer front camera.
        for (name in enumerator.deviceNames) {
            if (enumerator.isFrontFacing(name)) {
                selectedCamera = name
                break
            }
        }

        // Use another available camera if front camera is unavailable.
        if (selectedCamera == null) {
            selectedCamera = enumerator.deviceNames.firstOrNull()
        }

        val cameraName = selectedCamera
            ?: throw IllegalStateException("No camera found on this device.")

        val capturer =
            enumerator.createCapturer(cameraName, null)

        if (capturer !is CameraVideoCapturer) {
            throw IllegalStateException("Could not initialize camera.")
        }

        videoCapturer = capturer

        capturer.initialize(
            surfaceTextureHelper,
            context.applicationContext,
            currentVideoSource.capturerObserver
        )

        // Create the local video track first.
        videoTrack =
            currentFactory.createVideoTrack(
                VIDEO_TRACK_ID,
                videoSource
            )

        videoTrack?.setEnabled(true)

        // Attach the renderer directly to the local track so WebRTC delivers
        // camera frames through its normal VideoSink path.
        videoTrack?.addSink(renderer)
        localPreviewSink = renderer
        Log.d(TAG, "Local preview renderer attached to video track")

        // Start camera only after attaching the preview sink.
        capturer.startCapture(1280, 720, 24)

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

                        track?.let { remoteTrack ->
                            remoteVideoTrack = remoteTrack
                            remoteRenderer?.let { renderer ->
                                remoteTrack.addSink(renderer)
                            }
                            listener.onRemoteVideoTrack(remoteTrack)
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
                                listener.onError("Set local offer failed: $error")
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
                    listener.onError("Create offer failed: $error")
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
                                listener.onError("Set local answer failed: $error")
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
                    listener.onError("Create answer failed: $error")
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

        val description = SessionDescription(type, sdp)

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

    fun detachUi() {
        listener = object : Listener {
            override fun onLocalIceCandidate(candidate: IceCandidate) = Unit
            override fun onConnectionStateChanged(state: PeerConnection.IceConnectionState) = Unit
            override fun onRemoteVideoTrack(track: VideoTrack) = Unit
            override fun onError(message: String) = Unit
        }
        localPreviewSink?.let { sink -> videoTrack?.removeSink(sink) }
        localPreviewSink = null
        remoteVideoTrack?.let { track -> remoteRenderer?.let(track::removeSink) }
        runCatching { localRenderer?.release() }
        runCatching { remoteRenderer?.release() }
        localRenderer = null
        remoteRenderer = null
    }

    fun reattachUi(
        newListener: Listener,
        localView: SurfaceViewRenderer?,
        remoteView: SurfaceViewRenderer?
    ): Boolean {
        val currentEglBase = eglBase ?: return false
        if (!initialized) return false

        detachUi()
        listener = newListener
        localRenderer = localView
        remoteRenderer = remoteView

        try {
            localView?.let { renderer ->
                renderer.init(currentEglBase.eglBaseContext, rendererEvents("LOCAL"))
                renderer.setEnableHardwareScaler(false)
                renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer.setMirror(true)
            }
            remoteView?.let { renderer ->
                renderer.init(currentEglBase.eglBaseContext, rendererEvents("REMOTE"))
                renderer.setEnableHardwareScaler(false)
                renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer.setMirror(false)
            }
            videoTrack?.let { track ->
                localView?.let { renderer ->
                    track.addSink(renderer)
                    localPreviewSink = renderer
                }
            }
            remoteVideoTrack?.let { track ->
                remoteView?.let(track::addSink)
            }
            remoteVideoTrack?.let(listener::onRemoteVideoTrack)
            return true
        } catch (error: Exception) {
            Log.e(TAG, "Could not attach call UI renderers", error)
            detachUi()
            return false
        }
    }

    private fun rendererEvents(label: String) = object : RendererCommon.RendererEvents {
        override fun onFirstFrameRendered() {
            Log.d(TAG, "$label RENDERER FIRST FRAME RENDERED")
        }

        override fun onFrameResolutionChanged(videoWidth: Int, videoHeight: Int, rotation: Int) {
            Log.d(TAG, "$label RENDERER SIZE: ${videoWidth}x$videoHeight, rotation=$rotation")
        }
    }

    // --------------------------------------------------
    // ADD REMOTE ICE CANDIDATE
    // --------------------------------------------------

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun startScreenShare(permissionData: Intent): Boolean {
        if (!videoEnabled || screenCapturer != null) return false
        val source = videoSource ?: return false
        val helper = surfaceTextureHelper ?: return false
        val camera = videoCapturer ?: return false
        return try {
            camera.stopCapture()
            val capturer = ScreenCapturerAndroid(
                permissionData,
                object : android.media.projection.MediaProjection.Callback() {
                    override fun onStop() {
                        stopScreenShare()
                    }
                }
            )
            capturer.initialize(helper, context.applicationContext, source.capturerObserver)
            capturer.startCapture(1280, 720, 15)
            screenCapturer = capturer
            true
        } catch (error: Exception) {
            runCatching { camera.startCapture(1280, 720, 24) }
            listener.onError(error.localizedMessage ?: "Could not start screen sharing.")
            false
        }
    }

    fun stopScreenShare() {
        val capturer = screenCapturer ?: return
        screenCapturer = null
        runCatching { capturer.stopCapture() }
        capturer.dispose()
        runCatching { videoCapturer?.startCapture(1280, 720, 24) }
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

            videoTrack?.let { track ->
                localPreviewSink?.let { sink ->
                    track.removeSink(sink)
                }
                track.dispose()
            }
            localPreviewSink = null
            remoteVideoTrack?.let { track ->
                remoteRenderer?.let(track::removeSink)
            }
            remoteVideoTrack = null
            videoTrack = null

            screenCapturer?.let { capturer ->
                runCatching { capturer.stopCapture() }
                capturer.dispose()
            }
            screenCapturer = null

            videoCapturer?.let { capturer ->
                try {
                    capturer.stopCapture()
                } catch (_: Exception) {
                    // Camera may already be stopped.
                }
                capturer.dispose()
            }
            videoCapturer = null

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
