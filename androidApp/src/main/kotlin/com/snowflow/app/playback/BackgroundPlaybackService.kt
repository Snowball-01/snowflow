package com.snowflow.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.snowflow.app.MainActivity
import com.snowflow.app.SnowFlowApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Keeps the process-wide player alive and exposes lock-screen notification controls. */
class BackgroundPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val application: SnowFlowApplication get() = getApplication() as SnowFlowApplication
    private val engine: AndroidHybridPlayerEngine get() = application.playerEngine
    private var persistenceJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        scope.launch {
            engine.state.collectLatest { state ->
                if (state.media != null) {
                    startForeground(NOTIFICATION_ID, notification(state))
                }
            }
        }
        persistenceJob = scope.launch {
            while (true) {
                delay(PROGRESS_SAVE_INTERVAL_MS)
                persistProgress()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> engine.togglePlayPause()
            ACTION_REWIND -> engine.seekBackward()
            ACTION_FORWARD -> engine.seekForward()
            ACTION_STOP -> {
                engine.pause()
                scope.launch {
                    persistProgress()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }
        val state = engine.state.value
        if (state.media != null) startForeground(NOTIFICATION_ID, notification(state))
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        persistenceJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun persistProgress() {
        val state = engine.state.value
        val mediaId = state.media?.id ?: return
        application.component.historyRepository.updateProgress(
            mediaId = mediaId,
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            playedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun notification(state: PlayerState): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.media?.title ?: "SnowFlow")
            .setContentText(if (state.isPlaying) "Playing in the background" else "Playback paused")
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isPlaying)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(style)
            .addAction(action(android.R.drawable.ic_media_rew, "Rewind", ACTION_REWIND, 1))
            .addAction(
                action(
                    if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (state.isPlaying) "Pause" else "Play",
                    ACTION_PLAY_PAUSE,
                    2,
                ),
            )
            .addAction(action(android.R.drawable.ic_media_ff, "Forward", ACTION_FORWARD, 3))
            .setDeleteIntent(servicePendingIntent(ACTION_STOP, 4))
            .build()
    }

    private fun action(icon: Int, title: String, action: String, requestCode: Int) =
        Notification.Action.Builder(icon, title, servicePendingIntent(action, requestCode)).build()

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, BackgroundPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Background playback", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Playback controls while SnowFlow is in the background"
                setShowBadge(false)
            },
        )
    }

    companion object {
        private const val CHANNEL_ID = "snowflow_background_playback"
        private const val NOTIFICATION_ID = 1042
        private const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        private const val ACTION_PLAY_PAUSE = "com.snowflow.app.background.PLAY_PAUSE"
        private const val ACTION_REWIND = "com.snowflow.app.background.REWIND"
        private const val ACTION_FORWARD = "com.snowflow.app.background.FORWARD"
        private const val ACTION_STOP = "com.snowflow.app.background.STOP"

        fun startOrUpdate(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BackgroundPlaybackService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BackgroundPlaybackService::class.java))
        }
    }
}
