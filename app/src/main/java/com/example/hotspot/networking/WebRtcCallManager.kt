package com.example.hotspot.networking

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
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-network WebRTC call engine. SDP and ICE signaling are exchanged through the app's
 * existing encrypted TCP connection. With no STUN/TURN servers configured, this is intended
 * for two devices on the same Wi-Fi/hotspot LAN (host ICE candidates only).
 */
class WebRtcCallManager(
    context: Context,
    private val sendSignal: (ChatEvent.CallSignal) -> Unit,
    private val onState: (String) -> Unit
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val eglBase: EglBase = EglBase.create()
    private val factory: PeerConnectionFactory
    private val closed = AtomicBoolean(false)
    private var peerConnection: PeerConnection? = null
    private var callId: String = ""
    private var videoCall = false
    private var remoteDescriptionSet = false
    private val pendingCandidates = mutableListOf<IceCandidate>()
    private val localCandidateLock = Any()
    private val pendingLocalCandidates = mutableListOf<IceCandidate>()
    private var localDescriptionSignaled = false
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var cameraCapturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var previousAudioMode: Int? = null
    private val localRenderers = Collections.synchronizedSet(mutableSetOf<SurfaceViewRenderer>())
    private val remoteRenderers = Collections.synchronizedSet(mutableSetOf<SurfaceViewRenderer>())

    val isVideoCall: Boolean get() = videoCall
    val isInCall: Boolean get() = peerConnection != null

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
    }

    fun startOutgoingCall(withVideo: Boolean) {
        check(!closed.get()) { "Call manager is closed" }
        check(peerConnection == null) { "A call is already active" }
        callId = UUID.randomUUID().toString()
        videoCall = withVideo
        synchronized(localCandidateLock) {
            localDescriptionSignaled = false
            pendingLocalCandidates.clear()
        }
        try {
            createPeerConnection(withVideo)
        } catch (failure: Throwable) {
            endLocalResources()
            throw failure
        }
        onState(if (withVideo) "Calling · video" else "Calling · audio")
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", withVideo.toString()))
        }
        peerConnection?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {
                val pc = peerConnection ?: return
                pc.setLocalDescription(object : EmptySdpObserver() {
                    override fun onSetSuccess() {
                        // Queue ICE candidates until the offer has been put on the ordered
                        // signaling channel; this guarantees offer-before-candidate delivery.
                        signalLocalDescription("offer", description)
                    }
                    override fun onSetFailure(error: String) = failCall("Call setup failed: $error")
                }, description)
            }
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String) = failCall("Could not create call: $error")
            override fun onSetFailure(error: String) = failCall("Could not create call: $error")
        }, constraints)
    }

    fun acceptIncoming(signal: ChatEvent.CallSignal) {
        check(signal.action == "offer" && !signal.sdp.isNullOrBlank()) { "Invalid incoming call offer" }
        check(!closed.get()) { "Call manager is closed" }
        endLocalResources()
        callId = signal.callId
        videoCall = signal.isVideo
        synchronized(localCandidateLock) {
            localDescriptionSignaled = false
            pendingLocalCandidates.clear()
        }
        try {
            createPeerConnection(videoCall)
        } catch (failure: Throwable) {
            endLocalResources()
            throw failure
        }
        onState(if (videoCall) "Connecting · video" else "Connecting · audio")
        val remote = SessionDescription(
            SessionDescription.Type.fromCanonicalForm(signal.sdpType ?: "offer"),
            signal.sdp!!
        )
        peerConnection?.setRemoteDescription(object : EmptySdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingCandidates()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", videoCall.toString()))
                }
                peerConnection?.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription) {
                        peerConnection?.setLocalDescription(object : EmptySdpObserver() {
                            override fun onSetSuccess() {
                                signalLocalDescription("answer", description)
                            }
                            override fun onSetFailure(error: String) = failCall("Could not answer call: $error")
                        }, description)
                    }
                    override fun onSetSuccess() = Unit
                    override fun onCreateFailure(error: String) = failCall("Could not answer call: $error")
                    override fun onSetFailure(error: String) = failCall("Could not answer call: $error")
                }, constraints)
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
                    override fun onSetSuccess() {
                        remoteDescriptionSet = true
                        flushPendingCandidates()
                    }
                    override fun onSetFailure(error: String) = failCall("Call answer failed: $error")
                }, SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp))
            }
            "candidate" -> {
                val candidate = signal.candidate ?: return
                val ice = IceCandidate(signal.sdpMid ?: "0", signal.sdpMLineIndex ?: 0, candidate)
                if (remoteDescriptionSet) peerConnection?.addIceCandidate(ice)
                else pendingCandidates.add(ice)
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
        renderer.setEnableHardwareScaler(true)
        if (local) {
            renderer.setMirror(true)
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

    private var remoteVideoTrack: VideoTrack? = null

    private fun createPeerConnection(withVideo: Boolean) {
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> onState("Connected · ${if (videoCall) "video" else "audio"} call")
                    PeerConnection.IceConnectionState.FAILED -> onState("Call connection failed. Check both phones are on the same Wi-Fi hotspot.")
                    PeerConnection.IceConnectionState.DISCONNECTED -> onState("Call reconnecting…")
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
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
                stream.videoTracks.firstOrNull()?.let(::setRemoteVideoTrack)
            }
            override fun onRemoveStream(stream: org.webrtc.MediaStream) {
                setRemoteVideoTrack(null)
            }
            override fun onDataChannel(channel: org.webrtc.DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {
                (receiver.track() as? VideoTrack)?.let(::setRemoteVideoTrack)
            }
            override fun onRemoveTrack(receiver: RtpReceiver) {
                val removed = receiver.track() as? VideoTrack
                if (removed != null && remoteVideoTrack === removed) setRemoteVideoTrack(null)
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                (transceiver.receiver.track() as? VideoTrack)?.let(::setRemoteVideoTrack)
            }
        }
        peerConnection = factory.createPeerConnection(config, observer)
            ?: error("Could not create WebRTC peer connection")

        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        previousAudioMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        runCatching { audioManager.isSpeakerphoneOn = true }

        val source = factory.createAudioSource(MediaConstraints())
        audioSource = source
        val localAudioTrack = factory.createAudioTrack("HOTSPOT_AUDIO", source)
            ?: error("Could not create microphone audio track")
        audioTrack = localAudioTrack
        peerConnection?.addTrack(localAudioTrack, listOf("HOTSPOT_CALL"))

        if (withVideo) startCameraTrack()
    }

    private fun startCameraTrack() {
        val enumerator = Camera2Enumerator(appContext)
        val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: error("No camera is available")
        val capturer = enumerator.createCapturer(cameraName, null) as? CameraVideoCapturer
            ?: error("Could not open camera")
        val helper = SurfaceTextureHelper.create("HotspotCallCamera", eglBase.eglBaseContext)
            ?: error("Could not initialize camera texture")
        val source = factory.createVideoSource(false)
        // Retain each native resource before starting capture so the caller's failure
        // cleanup can dispose it even if initialize/startCapture throws.
        cameraCapturer = capturer
        textureHelper = helper
        videoSource = source
        capturer.initialize(helper, appContext, source.capturerObserver)
        capturer.startCapture(640, 480, 24)
        val localVideoTrack = factory.createVideoTrack("HOTSPOT_VIDEO", source)
            ?: error("Could not create camera video track")
        localVideoTrack.setEnabled(true)
        videoTrack = localVideoTrack
        peerConnection?.addTrack(localVideoTrack, listOf("HOTSPOT_CALL"))
        synchronized(localRenderers) { localRenderers.forEach(localVideoTrack::addSink) }
    }

    /** Send SDP before trickled ICE candidates so the receiver has a call to associate them with. */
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

    private fun setRemoteVideoTrack(track: VideoTrack?) {
        remoteVideoTrack?.let { old -> synchronized(remoteRenderers) { remoteRenderers.forEach(old::removeSink) } }
        remoteVideoTrack = track
        track?.let { newTrack -> synchronized(remoteRenderers) { remoteRenderers.forEach(newTrack::addSink) } }
    }

    private fun flushPendingCandidates() {
        val pc = peerConnection ?: return
        pendingCandidates.toList().forEach(pc::addIceCandidate)
        pendingCandidates.clear()
    }

    private fun failCall(message: String) {
        endLocalResources()
        onState(message)
    }

    private fun endLocalResources() {
        remoteDescriptionSet = false
        pendingCandidates.clear()
        synchronized(localCandidateLock) {
            localDescriptionSignaled = false
            pendingLocalCandidates.clear()
        }
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null
        setRemoteVideoTrack(null)
        videoTrack?.let { track -> synchronized(localRenderers) { localRenderers.forEach(track::removeSink) } }
        runCatching { cameraCapturer?.stopCapture() }
        cameraCapturer?.dispose()
        cameraCapturer = null
        videoTrack?.dispose()
        videoTrack = null
        textureHelper?.dispose()
        textureHelper = null
        videoSource?.dispose()
        videoSource = null
        audioTrack?.dispose()
        audioTrack = null
        audioSource?.dispose()
        audioSource = null
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = previousAudioMode ?: AudioManager.MODE_NORMAL
        }
        previousAudioMode = null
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
        eglBase.release()
    }

    private abstract class EmptySdpObserver : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) = Unit
        override fun onSetFailure(error: String) = Unit
    }
}
