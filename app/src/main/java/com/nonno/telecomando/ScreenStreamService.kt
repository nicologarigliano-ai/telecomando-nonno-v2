package com.nonno.telecomando

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import org.webrtc.*
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class ScreenStreamService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var videoCapturer: VideoCapturer? = null
    private var eglBase: EglBase? = null
    private var lastOfferId: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, "screen_stream_channel")
            .setContentTitle("Telecomando Nonno Attivo")
            .setContentText("Condivisione schermo pronta")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        startForeground(1, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = intent?.getParcelableExtra("DATA")
        if (resultCode == Activity.RESULT_OK && data != null) {
            initWebRtc(data)
            listenForWebRtcOffer()
        }
        return START_STICKY
    }

    private fun initWebRtc(mediaProjectionPermissionResultData: Intent) {
        eglBase = EglBase.create()
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
        )
        val encoderFactory = DefaultVideoEncoderFactory(eglBase!!.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase!!.eglBaseContext)
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()

        videoCapturer = ScreenCapturerAndroid(
            mediaProjectionPermissionResultData,
            object : MediaProjection.Callback() {}
        )
        val surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBase!!.eglBaseContext)
        val videoSource = peerConnectionFactory!!.createVideoSource(videoCapturer!!.isScreencast)
        videoCapturer!!.initialize(surfaceTextureHelper, applicationContext, videoSource.capturerObserver)
        videoCapturer!!.startCapture(1280, 720, 15)

        val videoTrack = peerConnectionFactory!!.createVideoTrack("TV_SCREEN_TRACK", videoSource)
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers)

        peerConnection = peerConnectionFactory!!.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                sendFirebaseJson("webrtc/tv_candidates", JSONObject().apply {
                    put("sdpMid", candidate.sdpMid)
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                    put("candidate", candidate.sdp)
                }, post = true)
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
        })

        peerConnection?.addTrack(videoTrack)
    }

    private fun listenForWebRtcOffer() {
        scope.launch {
            while (isActive) {
                try {
                    val prefs = getSharedPreferences("telecomando_prefs", Context.MODE_PRIVATE)
                    val baseUrl = prefs.getString("firebase_url", "") ?: ""
                    if (baseUrl.isNotEmpty()) {
                        val url = URL("$baseUrl/webrtc/offer.json")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.requestMethod = "GET"
                        if (conn.responseCode == 200) {
                            val text = conn.inputStream.bufferedReader().readText()
                            if (text != "null" && text.isNotBlank()) {
                                val json = JSONObject(text)
                                val offerId = json.optString("id", json.optString("sdp", "").take(30))
                                val sdp = json.optString("sdp", "")
                                if (sdp.isNotEmpty() && offerId != lastOfferId) {
                                    lastOfferId = offerId
                                    handleOffer(sdp)
                                }
                            }
                        }
                        conn.disconnect()
                    }
                } catch (_: Exception) {
                }
                delay(1500)
            }
        }
    }

    private fun handleOffer(sdp: String) {
        val desc = SessionDescription(SessionDescription.Type.OFFER, sdp)
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                peerConnection?.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(answer: SessionDescription) {
                        peerConnection?.setLocalDescription(object : SdpObserver {
                            override fun onSetSuccess() {
                                sendFirebaseJson("webrtc/answer", JSONObject().apply {
                                    put("type", "answer")
                                    put("sdp", answer.description)
                                }, post = false)
                            }
                            override fun onSetFailure(p0: String?) {}
                            override fun onCreateSuccess(p0: SessionDescription?) {}
                            override fun onCreateFailure(p0: String?) {}
                        }, answer)
                    }
                    override fun onSetSuccess() {}
                    override fun onCreateFailure(p0: String?) {}
                    override fun onSetFailure(p0: String?) {}
                }, MediaConstraints())
            }
            override fun onSetFailure(p0: String?) {}
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, desc)
    }

    private fun sendFirebaseJson(path: String, payload: JSONObject, post: Boolean) {
        scope.launch {
            try {
                val prefs = getSharedPreferences("telecomando_prefs", Context.MODE_PRIVATE)
                val baseUrl = prefs.getString("firebase_url", "") ?: ""
                if (baseUrl.isEmpty()) return@launch
                val url = URL("$baseUrl/$path.json")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = if (post) "POST" else "PUT"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "screen_stream_channel",
                "Condivisione Schermo TV",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        videoCapturer?.stopCapture()
        peerConnection?.close()
        super.onDestroy()
    }
}
