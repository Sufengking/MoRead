package com.moread.app.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.moread.app.MainActivity
import com.moread.app.MoReadApplication
import com.moread.app.R

/**
 * 语音朗读后台前台服务（foregroundServiceType = mediaPlayback）。
 * 保证锁屏、切到桌面或其他应用时仍能持续朗读，并提供通知栏控制按钮。
 */
class TtsService : Service() {

    private val ttsController: TtsController
        get() = (application as MoReadApplication).container.ttsController

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MoRead:TtsWakeLock").apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> ttsController.togglePlayPause()
            ACTION_PREV -> ttsController.previousSentence()
            ACTION_NEXT -> ttsController.nextSentence()
            ACTION_STOP -> {
                ttsController.stop()
                releaseWakeLock()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_UPDATE, null -> Unit
        }

        val state = ttsController.state.value
        if (state.isPlaying) acquireWakeLock() else releaseWakeLock()

        val notification = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(2 * 60 * 60 * 1000L) // 最长 2 小时保护
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.tts_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.tts_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: TtsPlaybackState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPending = serviceActionPending(ACTION_PREV, 1)
        val togglePending = serviceActionPending(ACTION_TOGGLE, 2)
        val nextPending = serviceActionPending(ACTION_NEXT, 3)
        val stopPending = serviceActionPending(ACTION_STOP, 4)

        val title = state.bookTitle.ifBlank { "Finn阅 · 语音朗读" }
        val subtitle = buildString {
            if (state.chapterTitle.isNotBlank()) append(state.chapterTitle)
            if (state.totalSentences > 0) {
                if (isNotEmpty()) append(" · ")
                append("${state.sentenceIndex + 1}/${state.totalSentences}")
            }
        }.ifBlank { "离线朗读中" }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSubText(if (state.isPlaying) "正在朗读" else "已暂停")
            .setContentIntent(contentPending)
            .setOngoing(state.isPlaying)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "上一句", prevPending)
            .addAction(
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (state.isPlaying) "暂停" else "继续",
                togglePending
            )
            .addAction(android.R.drawable.ic_media_next, "下一句", nextPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopPending)
            .setStyle(MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun serviceActionPending(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TtsService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_ID = "moread_tts_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.moread.app.tts.START"
        const val ACTION_UPDATE = "com.moread.app.tts.UPDATE"
        const val ACTION_TOGGLE = "com.moread.app.tts.TOGGLE"
        const val ACTION_PREV = "com.moread.app.tts.PREV"
        const val ACTION_NEXT = "com.moread.app.tts.NEXT"
        const val ACTION_STOP = "com.moread.app.tts.STOP"
    }
}
