package com.shrey.downloader

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.shrey.downloader.core.diagnostics.ShreyPerfMonitor
import com.shrey.downloader.core.update.UpdateWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class ShreyApplication : Application(), ImageLoaderFactory {

    lateinit var container: ShreyAppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        ShreyPerfMonitor.markAppStart()
        container = ShreyAppContainer(this)

        // Prioritize persisted appearance/settings load BEFORE heavy engine/DB startup I/O
        // so the very first rendered Activity frame uses the user's saved theme with zero flash.
        container.settingsDataStore.preload(appScope)
        container.notificationManager.ensureChannel()

        appScope.launch {
            // Wait for tiny preferences DataStore read first so heavy disk work cannot stall it
            container.settingsDataStore.awaitInitialLoad()

            container.downloadQueueManager.initializeOnAppStart()

            // Reconcile any interrupted bulk downloads safely after OS process kill
            launch {
                runCatching { container.batchCoordinator.reconcileOnAppStart() }
            }

            // Defer background yt-dlp / FFmpeg warm-up briefly so first-frame Compose layout
            // and offline music startup get uncontested CPU/I/O. Active Analyze/Download calls
            // still initialize immediately on demand via initMutex.
            launch {
                delay(400L)
                container.engineCoordinator.ensureInitialized()
            }

            // Sync daily WorkManager periodic update schedule without blocking startup
            launch {
                runCatching {
                    val prefs = container.updateStore.recordFlow.first().preferences
                    if (prefs.autoCheckEnabled) {
                        UpdateWorkScheduler.scheduleDailyCheck(this@ShreyApplication)
                    } else {
                        UpdateWorkScheduler.cancelDailyCheck(this@ShreyApplication)
                    }
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "shrey_image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .build()
    }
}
