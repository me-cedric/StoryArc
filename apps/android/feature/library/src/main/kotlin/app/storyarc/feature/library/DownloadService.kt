package app.storyarc.feature.library

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import app.storyarc.core.model.Download
import androidx.core.app.NotificationCompat
import app.storyarc.core.persistence.chosenLanguage
import app.storyarc.core.persistence.speaking

/**
 * Keeps the process alive while a download is running.
 *
 * `offline-downloads`: a backgrounded transfer "continues under the platform's background
 * transfer mechanism as far as the platform allows". On Android the transfer itself needs
 * nothing special -- a coroutine keeps running when the app leaves the screen. What it needs
 * is a reason for the system not to kill the process, and a foreground service is that
 * reason. The notification is the price the platform charges, and it is also the honest
 * thing to show: a reader can see the download and can stop it.
 *
 * Started when the queue takes work and stopped when it runs out, so the notification exists
 * exactly as long as the work does.
 */
class DownloadService : Service() {

    /**
     * `localization`: the reader's own language, before anything reads a resource.
     *
     * A service is a `Context` of its own with no activity above it, so without this
     * override the notification channel and title draw in the system's language.
     * `MainActivity` carries the same three lines for the same reason.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.speaking(newBase.chosenLanguage()))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val running = intent?.getIntExtra(EXTRA_RUNNING, 0) ?: 0
        val percent = intent?.getIntExtra(EXTRA_PERCENT, UNKNOWN) ?: UNKNOWN
        if (running <= 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION, notification(running, percent), type())
        // Not sticky: a restarted service with no queue behind it would show a notification
        // for work nobody is doing. The queue starts it again when it has something.
        return START_NOT_STICKY
    }

    private fun type(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    } else {
        0
    }

    private fun notification(running: Int, percent: Int): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                getString(R.string.downloads_channel),
                // Low: a download is not an interruption. It belongs in the shade, silent.
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val title = resources.getQuantityString(R.plurals.downloads_running, running, running)
        // `offline-downloads`, *Progress outside the app*. API 36 has the Live Update: a
        // promoted ongoing notification with a progress style. The system decides whether to
        // promote it; it is a valid ongoing notification either way.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressSegments(listOf(Notification.ProgressStyle.Segment(MAX)))
            if (percent == UNKNOWN) style.setProgressIndeterminate(true) else style.setProgress(percent)
            return Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setOngoing(true)
                .setStyle(style)
                // The extra, not `setRequestPromotedOngoing`: that setter is API 36.1.
                .addExtras(Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true) })
                .build()
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .setProgress(MAX, percent.coerceAtLeast(0), percent == UNKNOWN)
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 1
        private const val EXTRA_RUNNING = "running"
        private const val EXTRA_PERCENT = "percent"
        private const val MAX = 100
        private const val UNKNOWN = -1

        /**
         * How far the active downloads have come, 0 to 100, or -1 when none states a size.
         * Bytes are summed across the downloads that state one, so an unsized download adds
         * nothing to either side and the bar never shows a number nobody gave.
         */
        fun percent(downloads: List<Download>): Int {
            val sized = downloads.filter { it.state.isActive && (it.expectedBytes ?: 0) > 0 }
            val total = sized.sumOf { it.expectedBytes ?: 0 }
            if (total <= 0) return UNKNOWN
            return (sized.sumOf { it.downloadedBytes } * MAX / total).toInt().coerceIn(0, MAX)
        }

        /**
         * Matches the service to the work: started with a count, stopped when it reaches zero.
         *
         * Failures are swallowed on purpose. Android refuses a foreground service started
         * from the background, and a download that keeps running unprotected is better than
         * one that crashes the app. A reader who denied notifications still gets the
         * service; only its notification is hidden.
         */
        fun follow(context: Context, running: Int, percent: Int = UNKNOWN) {
            val intent = Intent(context, DownloadService::class.java)
                .putExtra(EXTRA_RUNNING, running)
                .putExtra(EXTRA_PERCENT, percent)
            runCatching {
                if (running > 0) {
                    context.startForegroundService(intent)
                } else {
                    context.stopService(intent)
                }
            }
        }
    }
}
