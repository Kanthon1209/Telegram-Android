package org.telegram.ui.kgram

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.launch
import livekit.org.webrtc.RendererCommon
import livekit.org.webrtc.SurfaceViewRenderer
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.ui.ActionBar.Theme

/**
 * Thin LiveKit 1:1 call UI. Token/URL come from OpenIM Chat `/user/rtc/get_token`.
 */
class KgramLiveKitCallActivity : FragmentActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_ROOM = "room"
        const val EXTRA_PEER = "peer"
        const val EXTRA_VIDEO = "video"
        const val EXTRA_OUTGOING = "outgoing"
    }

    private var room: Room? = null
    private lateinit var statusView: TextView
    private lateinit var remoteRenderer: SurfaceViewRenderer
    private lateinit var localRenderer: SurfaceViewRenderer
    private var videoEnabled = false
    private var micEnabled = true
    private var connected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val roomName = intent.getStringExtra(EXTRA_ROOM).orEmpty()
        val peer = intent.getStringExtra(EXTRA_PEER).orEmpty()
        videoEnabled = intent.getBooleanExtra(EXTRA_VIDEO, false)

        if (url.isEmpty() || token.isEmpty()) {
            Toast.makeText(this, "通话参数缺失（url/token）", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF111111.toInt())

        remoteRenderer = SurfaceViewRenderer(this)
        root.addView(
            remoteRenderer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        localRenderer = SurfaceViewRenderer(this)
        val localLp = FrameLayout.LayoutParams(AndroidUtilities.dp(120), AndroidUtilities.dp(160))
        localLp.gravity = Gravity.TOP or Gravity.END
        localLp.topMargin = AndroidUtilities.dp(48)
        localLp.rightMargin = AndroidUtilities.dp(16)
        localRenderer.visibility = if (videoEnabled) View.VISIBLE else View.GONE
        root.addView(localRenderer, localLp)

        statusView = TextView(this)
        statusView.setTextColor(0xFFFFFFFF.toInt())
        statusView.textSize = 15f
        statusView.setPadding(
            AndroidUtilities.dp(16),
            AndroidUtilities.dp(16),
            AndroidUtilities.dp(16),
            AndroidUtilities.dp(16)
        )
        statusView.text = "连接中…\n房间 $roomName\n对方 $peer"
        root.addView(
            statusView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        val controls = LinearLayout(this)
        controls.orientation = LinearLayout.HORIZONTAL
        controls.gravity = Gravity.CENTER
        controls.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(24))
        controls.addView(controlButton("静音") {
            micEnabled = !micEnabled
            lifecycleScope.launch {
                try {
                    room?.localParticipant?.setMicrophoneEnabled(micEnabled)
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
            }
        })
        if (videoEnabled) {
            var camOn = true
            controls.addView(controlButton("摄像头") {
                camOn = !camOn
                val next = camOn
                lifecycleScope.launch {
                    try {
                        room?.localParticipant?.setCameraEnabled(next)
                    } catch (t: Throwable) {
                        FileLog.e(t)
                    }
                }
            })
        }
        controls.addView(controlButton("挂断") { hangup() })
        root.addView(
            controls,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)

        if (!ensurePermissions()) {
            return
        }
        connect(url, token)
    }

    private fun controlButton(label: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.setTextColor(0xFFFFFFFF.toInt())
        tv.textSize = 14f
        tv.setBackgroundColor(Theme.getColor(Theme.key_chat_messagePanelSend))
        tv.setPadding(
            AndroidUtilities.dp(14),
            AndroidUtilities.dp(10),
            AndroidUtilities.dp(14),
            AndroidUtilities.dp(10)
        )
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.leftMargin = AndroidUtilities.dp(6)
        lp.rightMargin = AndroidUtilities.dp(6)
        tv.layoutParams = lp
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun ensurePermissions(): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        val need = ArrayList<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            need.add(Manifest.permission.RECORD_AUDIO)
        }
        if (videoEnabled && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            need.add(Manifest.permission.CAMERA)
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 42)
            statusView.text = "等待权限授权…"
            return false
        }
        return true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 42) return
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        if (!granted) {
            Toast.makeText(this, "未授予通话权限，无法继续", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val url = intent.getStringExtra(EXTRA_URL) ?: return
        val token = intent.getStringExtra(EXTRA_TOKEN) ?: return
        connect(url, token)
    }

    private fun connect(url: String, token: String) {
        if (connected) return
        connected = true
        lifecycleScope.launch {
            try {
                statusView.text = "正在连接 LiveKit…\n$url"
                val r = LiveKit.create(applicationContext)
                room = r
                r.initVideoRenderer(remoteRenderer)
                r.initVideoRenderer(localRenderer)
                remoteRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                localRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                localRenderer.setMirror(true)

                launch {
                    r.events.collect { event ->
                        when (event) {
                            is RoomEvent.TrackSubscribed -> {
                                val track = event.track
                                if (track is VideoTrack) {
                                    track.addRenderer(remoteRenderer)
                                    runOnUiThread { statusView.text = "通话中（已订阅远端画面）" }
                                } else {
                                    runOnUiThread { statusView.text = "通话中（已订阅远端音频）" }
                                }
                            }
                            is RoomEvent.ParticipantConnected -> {
                                runOnUiThread { statusView.text = "对方已进房" }
                            }
                            is RoomEvent.Disconnected -> {
                                runOnUiThread { statusView.text = "已断开" }
                            }
                            else -> Unit
                        }
                    }
                }

                r.connect(url, token)
                r.localParticipant.setMicrophoneEnabled(true)
                if (videoEnabled) {
                    r.localParticipant.setCameraEnabled(true)
                }
                runOnUiThread { statusView.text = "已进房，等待对方…" }
            } catch (t: Throwable) {
                FileLog.e(t)
                connected = false
                runOnUiThread {
                    statusView.text = "异常：${t.message}"
                    Toast.makeText(
                        this@KgramLiveKitCallActivity,
                        "LiveKit 进房失败（检查 ws://IP:7880 与安全组 TCP7880/7881 UDP7882）: ${t.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun hangup() {
        lifecycleScope.launch {
            try {
                room?.disconnect()
            } catch (t: Throwable) {
                FileLog.e(t)
            } finally {
                runOnUiThread { finish() }
            }
        }
    }

    override fun onDestroy() {
        try {
            remoteRenderer.release()
        } catch (_: Throwable) {
        }
        try {
            localRenderer.release()
        } catch (_: Throwable) {
        }
        try {
            room?.disconnect()
        } catch (_: Throwable) {
        }
        room = null
        super.onDestroy()
    }
}
