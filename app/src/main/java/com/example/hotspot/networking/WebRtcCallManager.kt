package com.example.hotspot.networking

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.media.MediaRecorder
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.RendererCommon
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * WebRTC media engine for calls over the existing encrypted TCP signaling channel.
 * Host ICE candidates are retained for offline same-hotspot use. A public STUN server is
 * included as an optional additional candidate source when the LAN has Internet access;
 * calls do not depend on STUN being reachable, but no TURN relay is provided.
 */
class WebRtcCallManager(
    context: Context,
    private val sendSignal: (ChatEvent.CallSignal) -> Unit,
    private val onState: (String) -> Unit
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val eglBase: EglBase = EglBase.create()
    private val audioDeviceModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val closed = AtomicBoolean(false)

    @Volatile private var peerConnection: PeerConnection? = null
    @Volatile private var callId: String = ""
    @Volatile private var videoCall = false
    @Volatile private var remoteDescriptionSet = false

    private val remoteCandidateLock = Any()
    private val pendingCandidates = mutableListOf<IceCandidate>()
    private val localCandidateLock = Any()
    private val pendingLocalCandidates = mutableListOf<IceCandidate>()
    private var localDescriptionSignaled = false

    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    @Volatile private var remoteAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    @Volatile private var remoteVideoTrack: VideoTrack? = null
    private var cameraCapturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null

    private var previousAudioMode: Int? = null
    private var previousSpeakerphone: Boolean? = null
    private var previousCommunicationDeviceId: Int? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            onState("Call audio focus was taken by another app.")
        }
    }

    private val localRenderers = Collections.synchronizedSet(mutableSetOf<SurfaceViewRenderer>())
    private val remoteRenderers = Collections.synchronizedSet(mutableSetOf<SurfaceViewRenderer>())

    val isVideoCall: Boolean get() = videoCall
    val isInCall: Boolean get() = peerConnection != null

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )

        audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setUseLowLatency(true)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .setAudioRecordStateCallback(object : JavaAudioDeviceModule.AudioRecordStateCallback {
                override fun onWebRtcAudioRecordStart() {
                    onState("Microphone capture active")
                }
                override fun onWebRtcAudioRecordStop() {
                    if (isInCall) onState("Microphone capture stopped")
                }
            })
            .setAudioTrackStateCallback(object : JavaAudioDeviceModule.AudioTrackStateCallback {
                override fun onWebRtcAudioTrackStart() {
                    onState("Remote audio playback active")
                }
                override fun onWebRtcAudioTrackStop() {
                    if (isInCall) onState("Remote audio playback stopped")
                }
            })
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(errorMessage: String) {
                    onState("Microphone initialization failed: $errorMessage")
                }
                override fun onWebRtcAudioRecordStartError(
                    errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode,
                    errorMessage: String
                ) {
                    onState("Microphone could not start ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioRecordError(errorMessage: String) {
                    onState("Microphone error: $errorMessage")
                }
            })
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(errorMessage: String) {
                    onState("Speaker initialization failed: $errorMessage")
                }
                override fun onWebRtcAudioTrackStartError(
                    errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode,
                    errorMessage: String
                ) {
                    onState("Speaker playback could not start ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioTrackError(errorMessage: String) {
                    onState("Speaker playback error: $errorMessage")
                }
            })
            .createAudioDeviceModule()

        factory = try {
            PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(
                    DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
                )
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                .createPeerConnectionFactory()
        } catch (failure: Throwable) {
            audioDeviceModule.release()
            eglBase.release()
            throw failure
        }
    }

    fun startOutgoingCall(withVideo: Boolean) {
        check(!closed.get()) { "Call manager is closed" }
        check(peerConnection == null) { "A call is already active" }
        callId = UUID.randomUUID().toString()
        videoCall = withVideo
        failingCall.set(false)
        resetSignalingState()
        try {
            createPeerConnection(withVideo)
        } catch (failure: Throwable) {
            endLocalResources()
            throw failure
        }
        onState(if (withVideo) "Preparing video call…" else "Preparing audio call…")

        // addTrack() creates send/receive transceivers for the local tracks. The offer will
        // therefore contain audio on both call types and video only on a video call.
        peerConnection?.createOffer(object : EmptySdpObserver() {
            override fun onCreateSuccess(description: SessionDescription) {
                val pc = peerConnection ?: return
                pc.setLocalDescription(object : EmptySdpObserver() {
                    override fun onSetSuccess() {
                        signalLocalDescription("offer", description)
                    }
                    override fun onSetFailure(error: String) = failCall("Offer setup failed: $error")
                }, description)
            }
            override fun onCreateFailure(error: String) = failCall("Could not create call offer: $error")
            override fun onSetFailure(error: String) = failCall("Could not create call offer: $error")
        }, MediaConstraints())
    }

    fun acceptIncoming(signal: ChatEvent.CallSignal) {
        check(signal.action == "offer" && !signal.sdp.isNullOrBlank()) {
            "Invalid incoming call offer"
        }
        check(!closed.get()) { "Call manager is closed" }
        endLocalResources()
        callId = signal.callId
        videoCall = signal.isVideo
        failingCall.set(false)
        resetSignalingState()
        try {
            createPeerConnection(videoCall)
        } catch (failure: Throwable) {
            endLocalResources()
            throw failure
        }
        onState(if (videoCall) "Preparing to receive video call…" else "Preparing to receive audio call…")

        val remote = SessionDescription(
            SessionDescription.Type.fromCanonicalForm(signal.sdpType ?: "offer"),
            signal.sdp!!
        )
        peerConnection?.setRemoteDescription(object : EmptySdpObserver() {
            override fun onSetSuccess() {
                markRemoteDescriptionReady()
                peerConnection?.createAnswer(object : EmptySdpObserver() {
                    override fun onCreateSuccess(description: SessionDescription) {
                        val pc = peerConnection ?: return
                        pc.setLocalDescription(object : EmptySdpObserver() {
                            override fun onSetSuccess() {
                                signalLocalDescription("answer", description)
                            }
                            override fun onSetFailure(error: String) = failCall("Answer setup failed: $error")
                        }, description)
                    }
                    override fun onCreateFailure(error: String) = failCall("Could not create call answer: $error")
                    override fun onSetFailure(error: String) = failCall("Could not create call answer: $error")
                }, MediaConstraints())
            }
            override fun onSetFailure(error: String) = failCall("Incoming call setup failed: $error")
        }, remote)
    }

    fun handleRemoteSignal(signal: ChatEvent.CallSignal) {
        if (signal.action == "reject" || signal.action == "hangup") {
            if (signal.callId == callId || callId.isBlank()) {
                endLocalResources()
                onState(if (signal.action == "reject") "Call declined" else "Call ended")
            }
            return
        }
        if (signal.callId != callId) return

        when (signal.action) {
            "answer" -> {
                val sdp = signal.sdp ?: return
                val type = signal.sdpType ?: "answer"
                peerConnection?.setRemoteDescription(object : EmptySdpObserver() {
                    override fun onSetSuccess() = markRemoteDescriptionReady()
                    override fun onSetFailure(error: String) = failCall("Call answer failed: $error")
                }, SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp))
            }
            "candidate" -> {
                val candidate = signal.candidate ?: return
                val ice = IceCandidate(
                    signal.sdpMid ?: "0",
                    signal.sdpMLineIndex ?: 0,
                    candidate
                )
                addRemoteCandidateOrQueue(ice)
            }
        }
    }

    fun hangUp(notifyPeer: Boolean = true) {
        if (notifyPeer && callId.isNotBlank()) {
            runCatching { sendSignal(ChatEvent.CallSignal(callId, "hangup", videoCall)) }
        }
        endLocalResources()
        onState("Call ended")
    }

    fun attachRenderer(renderer: SurfaceViewRenderer, local: Boolean) {
        renderer.init(eglBase.eglBaseContext, null)
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        renderer.setEnableHardwareScaler(true)
        renderer.setMirror(local)
        if (local) {
            localRenderers.add(renderer)
            videoTrack?.addSink(renderer)
        } else {
            remoteRenderers.add(renderer)
            remoteVideoTrack?.addSink(renderer)
        }
    }

    fun detachRenderer(renderer: SurfaceViewRenderer, local: Boolean) {
        if (local) {
            videoTrack?.removeSink(renderer)
            localRenderers.remove(renderer)
        } else {
            remoteVideoTrack?.removeSink(renderer)
            remoteRenderers.remove(renderer)
        }
        runCatching { renderer.release() }
    }

    private fun resetSignalingState() {
        synchronized(remoteCandidateLock) {
            remoteDescriptionSet = false
            pendingCandidates.clear()
        }
        synchronized(localCandidateLock) {
            localDescriptionSignaled = false
            pendingLocalCandidates.clear()
        }
    }

    private fun createPeerConnection(withVideo: Boolean) {
        // Host candidates keep same-hotspot calling working without Internet. STUN adds
        // server-reflexive candidates when Internet is available; it is never required.
        val stunServer = PeerConnection.IceServer.builder("stun:stun.l.google.com:19302")
            .createIceServer()
        val config = PeerConnection.RTCConfiguration(listOf(stunServer)).apply {
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            candidateNetworkPolicy = PeerConnection.CandidateNetworkPolicy.ALL
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            iceCandidatePoolSize = 2
            audioJitterBufferMaxPackets = 50
            audioJitterBufferFastAccelerate = true
        }

        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED ->
                        onState("Media transport connected · ${if (videoCall) "video" else "audio"} · waiting for remote media")
                    PeerConnection.IceConnectionState.FAILED ->
                        failCall("ICE failed: enable local Wi-Fi peer access; ensure both phones are on the same hotspot/Wi-Fi.")
                    PeerConnection.IceConnectionState.DISCONNECTED -> onState("Call media reconnecting…")
                    PeerConnection.IceConnectionState.CLOSED -> onState("Call transport closed")
                    else -> Unit
                }
            }

            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED ->
                        onState("Peer connection ready · ${if (videoCall) "audio + video" else "audio"}")
                    PeerConnection.PeerConnectionState.FAILED -> onState("Peer connection failed")
                    PeerConnection.PeerConnectionState.DISCONNECTED -> onState("Peer connection interrupted…")
                    else -> Unit
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) {
                    onState("Network candidates gathered")
                }
            }

            override fun onIceCandidate(candidate: IceCandidate) {
                if (callId.isBlank() || closed.get()) return
                val sendNow = synchronized(localCandidateLock) {
                    if (localDescriptionSignaled) true
                    else {
                        pendingLocalCandidates.add(candidate)
                        false
                    }
                }
                if (sendNow) sendLocalCandidate(candidate)
            }

            override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit

            override fun onAddStream(stream: org.webrtc.MediaStream) {
                stream.audioTracks.firstOrNull()?.let(::setRemoteAudioTrack)
                stream.videoTracks.firstOrNull()?.let(::setRemoteVideoTrack)
            }

            override fun onRemoveStream(stream: org.webrtc.MediaStream) {
                setRemoteAudioTrack(null)
                setRemoteVideoTrack(null)
            }

            override fun onDataChannel(channel: org.webrtc.DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit

            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {
                handleRemoteTrack(receiver.track())
            }

            override fun onTrack(transceiver: RtpTransceiver) {
                handleRemoteTrack(transceiver.receiver.track())
            }

            override fun onRemoveTrack(receiver: RtpReceiver) {
                when (val track = receiver.track()) {
                    is AudioTrack -> if (remoteAudioTrack === track) setRemoteAudioTrack(null)
                    is VideoTrack -> if (remoteVideoTrack === track) setRemoteVideoTrack(null)
                }
            }
        }

        peerConnection = factory.createPeerConnection(config, observer)
            ?: error("Could not create WebRTC peer connection")

        prepareAudioRoute()

        val source = factory.createAudioSource(MediaConstraints())
        audioSource = source
        val localAudioTrack = factory.createAudioTrack("HOTSPOT_AUDIO", source)
            ?: error("Could not create microphone audio track")
        localAudioTrack.setEnabled(true)
        audioTrack = localAudioTrack
        audioDeviceModule.setMicrophoneMute(false)
        audioDeviceModule.setSpeakerMute(false)
        val audioSender = peerConnection?.addTrack(localAudioTrack, listOf("HOTSPOT_CALL"))
        check(audioSender != null) { "Could not add the microphone track to WebRTC" }
        onState("Microphone track added to call")

        if (withVideo) startCameraTrack()
    }

    private fun handleRemoteTrack(track: org.webrtc.MediaStreamTrack?) {
        when (track) {
            is AudioTrack -> setRemoteAudioTrack(track)
            is VideoTrack -> setRemoteVideoTrack(track)
        }
    }

    private fun prepareAudioRoute() {
        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        previousAudioMode = manager.mode
        @Suppress("DEPRECATION")
        previousSpeakerphone = manager.isSpeakerphoneOn
        manager.mode = AudioManager.MODE_IN_COMMUNICATION

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
            audioFocusRequest = request
            val result = manager.requestAudioFocus(request)
            if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                onState("Call started without exclusive audio focus")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            previousCommunicationDeviceId = manager.communicationDevice?.id
            val speaker = manager.availableCommunicationDevices.firstOrNull {
                it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
            if (speaker != null) manager.setCommunicationDevice(speaker)
        } else {
            @Suppress("DEPRECATION")
            runCatching { manager.isSpeakerphoneOn = true }
        }
    }

    private fun restoreAudioRoute() {
        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val previousId = previousCommunicationDeviceId
                if (previousId != null) {
                    manager.availableCommunicationDevices.firstOrNull { it.id == previousId }
                        ?.let(manager::setCommunicationDevice)
                        ?: manager.clearCommunicationDevice()
                } else {
                    manager.clearCommunicationDevice()
                }
            } else if (previousSpeakerphone != null) {
                @Suppress("DEPRECATION")
                manager.isSpeakerphoneOn = previousSpeakerphone == true
            }
            manager.mode = previousAudioMode ?: AudioManager.MODE_NORMAL
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { runCatching { manager.abandonAudioFocusRequest(it) } }
        }
        audioFocusRequest = null
        previousAudioMode = null
        previousSpeakerphone = null
        previousCommunicationDeviceId = null
    }

    private fun startCameraTrack() {
        val enumerators: List<CameraEnumerator> = listOf(
            Camera2Enumerator(appContext),
            Camera1Enumerator(true)
        )
        val capturer = enumerators.firstNotNullOfOrNull { enumerator ->
            val preferredNames = buildList {
                enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }?.let(::add)
                enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }?.let(::add)
            }
            preferredNames.firstNotNullOfOrNull { name ->
                runCatching { enumerator.createCapturer(name, null) as? CameraVideoCapturer }.getOrNull()
            }
        } ?: error("No usable front or rear camera is available")

        val helper = SurfaceTextureHelper.create("HotspotCallCamera", eglBase.eglBaseContext)
            ?: error("Could not initialize camera texture")
        val source = factory.createVideoSource(false)
        cameraCapturer = capturer
        textureHelper = helper
        videoSource = source

        capturer.initialize(helper, appContext, source.capturerObserver)
        val localVideoTrack = factory.createVideoTrack("HOTSPOT_VIDEO", source)
            ?: error("Could not create camera video track")
        localVideoTrack.setEnabled(true)
        videoTrack = localVideoTrack
        val videoSender = peerConnection?.addTrack(localVideoTrack, listOf("HOTSPOT_CALL"))
        check(videoSender != null) { "Could not add the camera track to WebRTC" }
        synchronized(localRenderers) { localRenderers.forEach(localVideoTrack::addSink) }

        // Start capture only after the track is attached to a live sender.
        capturer.startCapture(640, 480, 24)
        onState("Camera capture active · sending video")
    }

    private fun signalLocalDescription(action: String, description: SessionDescription) {
        if (callId.isBlank() || closed.get()) return
        sendSignal(
            ChatEvent.CallSignal(
                callId = callId,
                action = action,
                isVideo = videoCall,
                sdpType = description.type.canonicalForm(),
                sdp = description.description
            )
        )
        val queued = synchronized(localCandidateLock) {
            localDescriptionSignaled = true
            pendingLocalCandidates.toList().also { pendingLocalCandidates.clear() }
        }
        queued.forEach(::sendLocalCandidate)
    }

    private fun sendLocalCandidate(candidate: IceCandidate) {
        sendSignal(
            ChatEvent.CallSignal(
                callId = callId,
                action = "candidate",
                isVideo = videoCall,
                candidate = candidate.sdp,
                sdpMid = candidate.sdpMid,
                sdpMLineIndex = candidate.sdpMLineIndex
            )
        )
    }

    private fun addRemoteCandidateOrQueue(candidate: IceCandidate) {
        val pc: PeerConnection?
        val addNow = synchronized(remoteCandidateLock) {
            if (remoteDescriptionSet) {
                pc = peerConnection
                true
            } else {
                pendingCandidates.add(candidate)
                pc = null
                false
            }
        }
        if (addNow) {
            val accepted = pc?.addIceCandidate(candidate) == true
            if (!accepted) onState("Remote network candidate was rejected")
        }
    }

    private fun markRemoteDescriptionReady() {
        val queued = synchronized(remoteCandidateLock) {
            remoteDescriptionSet = true
            pendingCandidates.toList().also { pendingCandidates.clear() }
        }
        val pc = peerConnection ?: return
        queued.forEach { candidate ->
            if (!pc.addIceCandidate(candidate)) onState("Queued network candidate was rejected")
        }
        onState("Remote call description accepted · negotiating media")
    }

    private fun setRemoteAudioTrack(track: AudioTrack?) {
        remoteAudioTrack = track
        track?.setEnabled(true)
        if (track != null) onState("Remote microphone track received · audio playback enabled")
    }

    private fun setRemoteVideoTrack(track: VideoTrack?) {
        remoteVideoTrack?.let { old ->
            synchronized(remoteRenderers) { remoteRenderers.forEach(old::removeSink) }
        }
        remoteVideoTrack = track
        track?.setEnabled(true)
        track?.let { newTrack ->
            synchronized(remoteRenderers) { remoteRenderers.forEach(newTrack::addSink) }
            onState("Remote camera track received · video rendering enabled")
        }
    }

    private val failingCall = AtomicBoolean(false)

    private fun failCall(message: String) {
        if (!failingCall.compareAndSet(false, true)) return
        try {
            endLocalResources()
            onState(message)
        } finally {
            failingCall.set(false)
        }
    }

    private fun endLocalResources() {
        resetSignalingState()
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null

        setRemoteAudioTrack(null)
        setRemoteVideoTrack(null)

        videoTrack?.let { track ->
            synchronized(localRenderers) { localRenderers.forEach(track::removeSink) }
        }
        runCatching { cameraCapturer?.stopCapture() }
        runCatching { cameraCapturer?.dispose() }
        cameraCapturer = null
        videoTrack?.dispose()
        videoTrack = null
        textureHelper?.dispose()
        textureHelper = null
        videoSource?.dispose()
        videoSource = null

        audioTrack?.setEnabled(false)
        audioTrack?.dispose()
        audioTrack = null
        audioSource?.dispose()
        audioSource = null

        runCatching { audioDeviceModule.setMicrophoneMute(true) }
        runCatching { audioDeviceModule.setSpeakerMute(false) }
        restoreAudioRoute()
        callId = ""
        videoCall = false
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        endLocalResources()
        synchronized(localRenderers) {
            localRenderers.forEach { renderer -> runCatching { renderer.release() } }
            localRenderers.clear()
        }
        synchronized(remoteRenderers) {
            remoteRenderers.forEach { renderer -> runCatching { renderer.release() } }
            remoteRenderers.clear()
        }
        factory.dispose()
        audioDeviceModule.release()
        eglBase.release()
    }

    private abstract class EmptySdpObserver : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) = Unit
        override fun onSetFailure(error: String) = Unit
    }
}
