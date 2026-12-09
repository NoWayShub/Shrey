package com.shrey.downloader.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.shrey.downloader.core.service.ShreyDownloadService
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.DownloadProgress
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.navigation.TAB_INDEX_DOWNLOADS

class DownloadNotificationManager(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_downloads),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_downloads_desc)
            setShowBadge(false)
        }
        val updatesChannel = NotificationChannel(
            UPDATES_CHANNEL_ID,
            context.getString(R.string.notification_channel_updates),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_updates_desc)
            setShowBadge(false)
        }
        val sysManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        sysManager.createNotificationChannel(channel)
        sysManager.createNotificationChannel(updatesChannel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun createOpenDownloadsPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, TAB_INDEX_DOWNLOADS)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildActiveNotification(
        downloadId: String,
        title: String,
        progress: DownloadProgress
    ): Notification {
        ensureChannel()
        val openIntent = createOpenDownloadsPendingIntent(OPEN_DOWNLOADS_ACTIVE_REQUEST_CODE)

        val cancelIntent = PendingIntent.getForegroundService(
            context,
            downloadId.hashCode(),
            Intent(context, ShreyDownloadService::class.java).apply {
                action = ShreyDownloadService.ACTION_CANCEL_DOWNLOAD
                putExtra(ShreyDownloadService.EXTRA_DOWNLOAD_ID, downloadId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pct = progress.progressPercent?.toInt()?.coerceIn(0, 100)
        val indeterminate = pct == null ||
            progress.stage == DownloadStage.QUEUED ||
            progress.stage == DownloadStage.PREPARING ||
            progress.stage == DownloadStage.EXTRACTING ||
            progress.stage == DownloadStage.MERGING ||
            progress.stage == DownloadStage.CONVERTING ||
            progress.stage == DownloadStage.SAVING ||
            (progress.stage == DownloadStage.DOWNLOADING && pct <= 0 && (progress.downloadedBytes ?: 0L) <= 0L)

        val contentText = buildStageStatusLine(progress, pct, indeterminate)

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(title.ifBlank { context.getString(R.string.notification_downloading_title) })
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, pct ?: 0, indeterminate)
            .setContentIntent(openIntent)
            .addAction(
                0,
                context.getString(R.string.action_cancel),
                cancelIntent
            )
            .build()
    }

    fun buildIdleForegroundNotification(): Notification {
        ensureChannel()
        val openIntent = createOpenDownloadsPendingIntent(OPEN_DOWNLOADS_ACTIVE_REQUEST_CODE)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_downloading_title))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, 0, true)
            .setContentIntent(openIntent)
            .build()
    }

    fun updateActiveNotification(
        downloadId: String,
        title: String,
        progress: DownloadProgress,
        notificationsEnabled: Boolean
    ) {
        if (!notificationsEnabled || !hasNotificationPermission()) return
        runCatching {
            manager.notify(
                ACTIVE_NOTIFICATION_ID,
                buildActiveNotification(downloadId, title, progress)
            )
        }
    }

    /**
     * Keeps the active foreground-service notification synchronized while [ShreyDownloadService]
     * is running. On Android 13+, the OS hides notifications when POST_NOTIFICATIONS is denied
     * without throwing, while allowing the foreground service's ongoing state to remain accurate
     * when permission is granted.
     */
    fun updateForegroundServiceNotification(
        downloadId: String,
        title: String,
        progress: DownloadProgress
    ) {
        if (!hasNotificationPermission()) return
        runCatching {
            manager.notify(
                ACTIVE_NOTIFICATION_ID,
                buildActiveNotification(downloadId, title, progress)
            )
        }
    }

    fun showCompletedNotification(
        downloadId: String,
        title: String,
        notificationsEnabled: Boolean
    ) {
        if (!notificationsEnabled || !hasNotificationPermission()) return
        ensureChannel()
        val openIntent = createOpenDownloadsPendingIntent(
            COMPLETION_NOTIFICATION_BASE + (downloadId.hashCode() and 0x0FFF)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(context.getString(R.string.notification_completed_title))
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        runCatching {
            manager.notify(COMPLETION_NOTIFICATION_BASE + (downloadId.hashCode() and 0x0FFF), notification)
        }
    }

    fun showFailedNotification(
        downloadId: String,
        title: String,
        reason: String,
        notificationsEnabled: Boolean
    ) {
        if (!notificationsEnabled || !hasNotificationPermission()) return
        ensureChannel()
        val openIntent = createOpenDownloadsPendingIntent(
            COMPLETION_NOTIFICATION_BASE + (downloadId.hashCode() and 0x0FFF)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(context.getString(R.string.notification_failed_title))
            .setContentText("$title — $reason")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title — $reason"))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            manager.notify(COMPLETION_NOTIFICATION_BASE + (downloadId.hashCode() and 0x0FFF), notification)
        }
    }

    fun showBatchSummaryNotification(
        batchId: String,
        title: String,
        completedCount: Int,
        failedCount: Int,
        pausedNote: String?,
        notificationsEnabled: Boolean
    ) {
        if (!notificationsEnabled || !hasNotificationPermission()) return
        ensureChannel()
        val notificationId = BATCH_SUMMARY_NOTIFICATION_BASE + (batchId.hashCode() and 0x0FFF)
        val openIntent = createOpenDownloadsPendingIntent(notificationId)

        val header = when {
            !pausedNote.isNullOrBlank() -> "Batch download paused"
            failedCount > 0 && completedCount == 0 -> "Batch download failed"
            failedCount > 0 -> "Batch download finished with issues"
            else -> "Batch download complete"
        }
        val body = buildString {
            append(title)
            append(" · ")
            if (!pausedNote.isNullOrBlank()) {
                append(pausedNote)
            } else {
                append("$completedCount saved")
                if (failedCount > 0) {
                    append(", $failedCount failed")
                }
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(header)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        runCatching {
            manager.notify(notificationId, notification)
        }
    }

    fun cancelActiveNotification() {
        runCatching { manager.cancel(ACTIVE_NOTIFICATION_ID) }
    }

    fun showUpdateAvailableNotification(
        summary: String,
        notificationsEnabled: Boolean,
        title: String? = null
    ) {
        if (!notificationsEnabled || !hasNotificationPermission()) return
        ensureChannel()
        val openIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val effectiveTitle = title?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.notification_update_available_title)
        val notification = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shrey)
            .setContentTitle(effectiveTitle)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            manager.notify(UPDATE_NOTIFICATION_ID, notification)
        }
    }

    private fun buildStageStatusLine(
        progress: DownloadProgress,
        pct: Int?,
        indeterminate: Boolean
    ): String {
        return when (progress.stage) {
            DownloadStage.QUEUED -> "Queued…"
            DownloadStage.PREPARING -> "Preparing download…"
            DownloadStage.EXTRACTING -> "Fetching media streams…"
            DownloadStage.MERGING -> "Merging video & audio…"
            DownloadStage.CONVERTING -> "Converting audio…"
            DownloadStage.SAVING -> "Saving to device…"
            DownloadStage.DOWNLOADING -> buildString {
                append("Downloading")
                if (!indeterminate && pct != null) {
                    append(" · $pct%")
                }
                progress.speedText?.takeIf { it.isNotBlank() }?.let { speed ->
                    append(" · $speed")
                }
                Formatters.formatEta(progress.etaSeconds)?.let { eta ->
                    append(" · $eta left")
                }
            }
            else -> progress.message ?: progress.stage.label
        }
    }

    companion object {
        const val CHANNEL_ID = "shrey_downloads_channel"
        const val UPDATES_CHANNEL_ID = "shrey_updates_channel"
        const val ACTIVE_NOTIFICATION_ID = 4001
        const val UPDATE_NOTIFICATION_ID = 4099
        private const val OPEN_DOWNLOADS_ACTIVE_REQUEST_CODE = 4000
        private const val COMPLETION_NOTIFICATION_BASE = 5000
        private const val BATCH_SUMMARY_NOTIFICATION_BASE = 10000
    }
}
