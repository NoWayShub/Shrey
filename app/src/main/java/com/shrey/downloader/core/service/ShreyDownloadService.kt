package com.shrey.downloader.core.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.shrey.downloader.ShreyApplication
import com.shrey.downloader.core.notifications.DownloadNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground execution host (`foregroundServiceType="dataSync"`) for active Shrey downloads.
 *
 * Lifecycle guarantees:
 * - Independently outlives [com.example.MainActivity] when the user switches apps, locks the
 *   screen, or swipes the UI task from Recents (`stopWithTask="false"`).
 * - Holds a bounded partial CPU WakeLock and Wi-Fi lock strictly while transfers are active,
 *   releasing them immediately when the queue drains or the service stops.
 * - Never stays running when the download queue is idle.
 * - Handles Android 15+ `dataSync` foreground service timeouts cleanly by cancelling running
 *   subprocesses and persisting a recoverable `INTERRUPTED` state in Room.
 */
class ShreyDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val isInForeground = AtomicBoolean(false)
    private val isStoppingCleanly = AtomicBoolean(false)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? ShreyApplication ?: run {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val container = app.container
        val queueManager = container.downloadQueueManager
        val notificationManager = container.notificationManager

        // Always satisfy startForeground() immediately when not yet foregrounded to prevent
        // Android 8–16 ForegroundServiceDidNotStartInTimeException crashes, even if started via
        // a notification Cancel action.
        if (!isInForeground.get()) {
            val promoted = promoteToForeground(queueManager, notificationManager)
            if (!promoted) {
                Log.w(TAG, "Unable to enter foreground on startCommand; falling back to WorkManager")
                ShreyDownloadWorker.enqueueFallback(applicationContext)
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }

        when (intent?.action) {
            ACTION_CANCEL_DOWNLOAD -> {
                val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                serviceScope.launch {
                    if (!downloadId.isNullOrBlank()) {
                        queueManager.cancel(downloadId)
                    }
                    if (!queueManager.hasActiveOrQueuedWork()) {
                        requestCleanStop()
                    }
                }
            }
            ACTION_STOP_IF_IDLE -> {
                serviceScope.launch {
                    if (!queueManager.hasActiveOrQueuedWork()) {
                        requestCleanStop()
                    }
                }
            }
            else -> {
                isStoppingCleanly.set(false)
                acquireTransferLocks()
                queueManager.onForegroundServiceStarted(this)
                queueManager.triggerQueueProcessing()
            }
        }

        return START_NOT_STICKY
    }

    /**
     * Keeps active background transfers alive if the user swipes Shrey out of Recents.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as? ShreyApplication
        val queueManager = app?.container?.downloadQueueManager
        if (queueManager != null && queueManager.isTransferActive()) {
            Log.i(TAG, "Task removed while transfer is active; keeping foreground download service alive")
        }
        super.onTaskRemoved(rootIntent)
    }

    /**
     * Android 15+ (API 35+) `dataSync` foreground service time-limit callback.
     * Cancels active native subprocesses and records an honest `INTERRUPTED` state before stopping.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (fgsType=$fgsType); recording recoverable interruption")
        isStoppingCleanly.set(true)
        val app = application as? ShreyApplication
        app?.container?.downloadQueueManager?.handleServiceTimeout()
        releaseTransferLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isInForeground.set(false)
        stopSelf(startId)
    }

    fun requestCleanStop() {
        isStoppingCleanly.set(true)
        releaseTransferLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isInForeground.set(false)
        stopSelf()
    }

    override fun onDestroy() {
        val expectedStop = isStoppingCleanly.get()
        val app = application as? ShreyApplication
        app?.container?.downloadQueueManager?.onForegroundServiceDestroyed(
            service = this,
            expectedStop = expectedStop
        )
        releaseTransferLocks()
        isInForeground.set(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(
        queueManager: DownloadQueueManager,
        notificationManager: DownloadNotificationManager
    ): Boolean {
        val active = queueManager.activeTransfer.value
        val notification = if (active != null) {
            notificationManager.buildActiveNotification(
                downloadId = active.downloadId,
                title = active.title,
                progress = active.progress
            )
        } else {
            notificationManager.buildIdleForegroundNotification()
        }
        return runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                DownloadNotificationManager.ACTIVE_NOTIFICATION_ID,
                notification,
                fgsType
            )
            isInForeground.set(true)
            true
        }.getOrElse { err ->
            Log.e(TAG, "startForeground failed: ${err::class.java.simpleName}: ${err.message}", err)
            false
        }
    }

    private fun acquireTransferLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Shrey:DownloadTransferWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(MAX_WAKELOCK_DURATION_MS)
            }
        }.onFailure { err ->
            Log.w(TAG, "Could not acquire partial WakeLock: ${err::class.java.simpleName}: ${err.message}")
        }

        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(lockMode, "Shrey:DownloadTransferWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld != true) {
                wifiLock?.acquire()
            }
        }.onFailure { err ->
            Log.w(TAG, "Could not acquire WifiLock: ${err::class.java.simpleName}: ${err.message}")
        }
    }

    private fun releaseTransferLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        runCatching {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        }
    }

    companion object {
        private const val TAG = "ShreyDownloadService"
        private const val MAX_WAKELOCK_DURATION_MS = 2L * 60L * 60L * 1000L // 2-hour safety ceiling
        const val ACTION_START_QUEUE = "com.shrey.downloader.action.START_QUEUE"
        const val ACTION_CANCEL_DOWNLOAD = "com.shrey.downloader.action.CANCEL_DOWNLOAD"
        const val ACTION_STOP_IF_IDLE = "com.shrey.downloader.action.STOP_IF_IDLE"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }
}
