package com.shrey.downloader

import android.content.Context
import com.shrey.downloader.core.database.ShreyDatabase
import com.shrey.downloader.core.engine.CollectionExtractor
import com.shrey.downloader.core.engine.EngineCoordinator
import com.shrey.downloader.core.engine.YtDlpCollectionExtractor
import com.shrey.downloader.core.engine.YtDlpDownloadEngine
import com.shrey.downloader.core.engine.YtDlpMediaExtractor
import com.shrey.downloader.core.notifications.DownloadNotificationManager
import com.shrey.downloader.core.player.ShreyAudioPlayerController
import com.shrey.downloader.core.player.lyrics.OfflineLyricsRepository
import com.shrey.downloader.core.service.BatchDownloadCoordinator
import com.shrey.downloader.core.service.DownloadQueueManager
import com.shrey.downloader.core.storage.MediaStoragePublisher
import com.shrey.downloader.core.update.ApkUpdateVerifier
import com.shrey.downloader.core.update.OkHttpReleaseMetadataSource
import com.shrey.downloader.core.update.ReleaseMetadataSource
import com.shrey.downloader.core.update.UpdateManager
import com.shrey.downloader.core.update.UpdateManifestVerifier
import com.shrey.downloader.core.update.UpdateStore
import com.shrey.downloader.data.local.SettingsDataStore
import com.shrey.downloader.data.repository.BatchRepository
import com.shrey.downloader.data.repository.RoomBatchRepository
import com.shrey.downloader.data.repository.RoomDownloadRepository
import com.shrey.downloader.domain.repository.MediaExtractor

class ShreyAppContainer(appContext: Context) {

    val settingsDataStore: SettingsDataStore = SettingsDataStore(appContext)
    val notificationManager: DownloadNotificationManager = DownloadNotificationManager(appContext)

    val database: ShreyDatabase by lazy { ShreyDatabase.create(appContext) }
    val updateStore: UpdateStore by lazy { UpdateStore(appContext) }
    val storagePublisher: MediaStoragePublisher by lazy { MediaStoragePublisher(appContext) }
    val engineCoordinator: EngineCoordinator by lazy { EngineCoordinator(appContext) }
    val mediaExtractor: MediaExtractor by lazy { YtDlpMediaExtractor(engineCoordinator) }
    val collectionExtractor: CollectionExtractor by lazy { YtDlpCollectionExtractor(engineCoordinator) }
    val downloadEngine: YtDlpDownloadEngine by lazy {
        YtDlpDownloadEngine(
            context = appContext,
            engineCoordinator = engineCoordinator,
            storagePublisher = storagePublisher
        )
    }
    val downloadRepository: RoomDownloadRepository by lazy {
        RoomDownloadRepository(database.downloadDao())
    }
    val batchRepository: BatchRepository by lazy {
        RoomBatchRepository(database.batchDao())
    }
    val downloadQueueManager: DownloadQueueManager by lazy {
        DownloadQueueManager(
            context = appContext,
            repository = downloadRepository,
            downloadEngine = downloadEngine,
            storagePublisher = storagePublisher,
            settingsDataStore = settingsDataStore,
            notificationManager = notificationManager
        )
    }
    val batchCoordinator: BatchDownloadCoordinator by lazy {
        BatchDownloadCoordinator(
            context = appContext,
            batchRepository = batchRepository,
            queueManager = downloadQueueManager,
            storagePublisher = storagePublisher,
            settingsDataStore = settingsDataStore,
            collectionExtractor = collectionExtractor,
            notificationManager = notificationManager
        )
    }
    val releaseMetadataSource: ReleaseMetadataSource by lazy { OkHttpReleaseMetadataSource() }
    val updateManifestVerifier: UpdateManifestVerifier by lazy { UpdateManifestVerifier() }
    val apkUpdateVerifier: ApkUpdateVerifier by lazy { ApkUpdateVerifier() }
    val updateManager: UpdateManager by lazy {
        UpdateManager(
            context = appContext,
            updateStore = updateStore,
            settingsDataStore = settingsDataStore,
            metadataSource = releaseMetadataSource,
            manifestVerifier = updateManifestVerifier,
            apkVerifier = apkUpdateVerifier,
            notificationManager = notificationManager,
            engineCoordinator = engineCoordinator
        )
    }
    val offlineLyricsRepository: OfflineLyricsRepository by lazy { OfflineLyricsRepository(appContext) }
    val audioPlayerController: ShreyAudioPlayerController by lazy {
        ShreyAudioPlayerController(
            context = appContext,
            lyricsRepository = offlineLyricsRepository
        )
    }
}
