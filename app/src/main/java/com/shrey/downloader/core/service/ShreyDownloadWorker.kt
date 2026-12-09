package com.shrey.downloader.core.service

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shrey.downloader.ShreyApplication
import com.shrey.downloader.core.notifications.DownloadNotificationManager
import kotlinx.coroutines.CancellationException

/**
 * Durable WorkManager fallback for queued downloads when Android 12–16 background execution rules
 * prevent starting [ShreyDownloadService] directly from background (e.g. after process recreation
 * or transient network unavailability).
 *
 * Shares the exact same single-flight [DownloadQueueManager.processQueueFromWorker] execution loop
 * as [ShreyDownloadService] so two workers/services can never run the same transfer concurrently.
 */
class ShreyDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShreyApplication ?: return Result.success()
        val container = app.container
        val queueManager = container.downloadQueueManager
        val notificationManager = container.notificationManager

        // If ShreyDownloadService is already driving the queue, exit immediately without duplicating work.
        if (queueManager.isForegroundServiceHosting()) {
            return Result.success()
        }

        // Promote to a dataSync foreground worker when allowed by the OS so transfers survive backgrounding.
        runCatching {
            setForeground(createForegroundInfo(notificationManager, queueManager.activeTransfer.value))
        }.onFailure { err ->
            Log.w(TAG, "WorkManager setForeground unavailable (${err::class.java.simpleName}): ${err.message}")
        }

        return try {
            queueManager.processQueueFromWorker { active ->
                runCatching {
                    setForeground(createForegroundInfo(notificationManager, active))
                }
            }
            Result.success()
        } catch (ce: CancellationException) {
            queueManager.handleWorkerStoppedUnexpectedly()
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Background download worker encountered error: ${t::class.java.simpleName}: ${t.message}", t)
            Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val app = applicationContext as? ShreyApplication
        val notificationManager = app?.container?.notificationManager
            ?: DownloadNotificationManager(applicationContext)
        val active = app?.container?.downloadQueueManager?.activeTransfer?.value
        return createForegroundInfo(notificationManager, active)
    }

    private fun createForegroundInfo(
        notificationManager: DownloadNotificationManager,
        active: ActiveTransferState?
    ): ForegroundInfo {
        val notification = if (active != null) {
            notificationManager.buildActiveNotification(
                downloadId = active.downloadId,
                title = active.title,
                progress = active.progress
            )
        } else {
            notificationManager.buildIdleForegroundNotification()
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                DownloadNotificationManager.ACTIVE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(
                DownloadNotificationManager.ACTIVE_NOTIFICATION_ID,
                notification
            )
        }
    }

    companion object {
        private const val TAG = "ShreyDownloadWorker"
        const val UNIQUE_WORK_NAME = "shrey_background_download_queue"

        fun enqueueFallback(context: Context) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<ShreyDownloadWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    request
                )
            }.onFailure { err ->
                Log.w(TAG, "Unable to enqueue WorkManager download fallback: ${err::class.java.simpleName}: ${err.message}")
            }
        }

        fun cancelFallback(context: Context) {
            runCatching {
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }
}
