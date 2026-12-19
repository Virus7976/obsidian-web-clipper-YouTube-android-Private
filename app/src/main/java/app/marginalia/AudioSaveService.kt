package app.marginalia

import app.obsi.core.notify.NoticeIds
import app.obsi.core.notify.ObsiNotify
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps audio saving for offline alive when you leave the app. Android stops a hidden app's network
 * work after a short while; while this runs, a quiet notification shows how many are left and how far
 * along they are, and the saves carry on. It stops by itself when the last one is done.
 */
class AudioSaveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as MarginaliaApp
        val ok = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION, build(app.audio.progress.value),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            app.audio.progress.collect { now ->
                if (now.isEmpty()) {
                    ServiceCompat.stopForeground(this@AudioSaveService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else runCatching { nm?.notify(NOTIFICATION, build(now)) }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(progress: Map<String, Float>): android.app.Notification {
        val nm = getSystemService(NotificationManager::class.java)
        // The same "Background work" channel and look as every other job notice (core ObsiNotify).
        ObsiNotify.ensure(this, CHANNEL.id, CHANNEL.label, CHANNEL.importance, CHANNEL.about)
        if (Build.VERSION.SDK_INT >= 26 && !oldChannelGone) { oldChannelGone = true; runCatching { nm?.deleteNotificationChannel(OLD_CHANNEL) } }
        val left = progress.size
        // The one moving now, as a bar; the others wait their turn. A tap opens that video.
        val moving = progress.entries.filter { it.value >= 0f }.maxByOrNull { it.value }
        val now = moving?.value
        val b = ObsiNotify.builder(this, CHANNEL.id)
            .setContentTitle(if (left == 1) "Saving audio for offline" else "Saving audio: $left left")
            .setContentText(now?.let { "${(it * 100).toInt()}%" } ?: "Starting")
            .setProgress(100, ((now ?: 0f) * 100).toInt(), now == null)
            .setOngoing(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        moving?.key?.let { id -> ObsiNotify.openItem(this, id)?.let { b.setContentIntent(it) } }
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val CHANNEL = ObsiNotify.Channel.Work
        /** Its own channel before; one channel for all background work now. */
        private const val OLD_CHANNEL = "audio-save"
        @Volatile private var oldChannelGone = false
        private const val NOTIFICATION = NoticeIds.AUDIO_SAVE

        /** Starts it, once saving begins. Safe to call again: it keeps one notification. */
        fun start(context: Context) {
            runCatching {
                androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, AudioSaveService::class.java))
            }
        }
    }
}
