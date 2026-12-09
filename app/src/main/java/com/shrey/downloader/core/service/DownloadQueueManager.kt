package com.shrey.downloader.core.service

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.core.content.ContextCompat
import com.shrey.downloader.core.notifications.DownloadNotificationManager
import com.shrey.downloader.core.storage.FileDeleteResult
import com.shrey.downloader.core.storage.MediaStoragePublisher
import com.shrey.downloader.core.validation.UrlValidator
import com.shrey.downloader.data.local.SettingsDataStore
import com.shrey.downloader.data.repository.RoomDownloadRepository
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadProgress
import com.shrey.downloader.domain.model.DownloadRequest
import com.shrey.downloader.domain.model.DownloadResult
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.ShreyError
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.SubtitleSelection
import com.shrey.downloader.domain.repository.DownloadEngine
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ActiveTransferState(
    val downloadId: String,
    val title: String,
    val progress: DownloadProgress
)

interface DownloadLifecycleListener {
    fun onDownloadProgress(progress: DownloadProgress)
    fun onDownloadCompleted(
        downloadId: String,
        destinationUri: String,
        displayName: String,
        mimeType: String,
        fileSizeBytes: Long
    )
    fun onDownloadFailed(downloadId: String, error: ShreyError)
    fun onDownloadCancelled(downloadId: String)

    /**
     * Notifies listeners that an active transfer was interrupted by Android (e.g. FGS timeout or
     * unexpected OS service teardown) so batches pause cleanly instead of immediately re-starting.
     */
    fun onDownloadInterrupted(downloadId: String, reason: String) {}

    /**
     * Suspends briefly until any batch transition triggered by [downloadId]'s terminal state
     * (such as enqueuing the next playlist/channel item) has persisted to Room.
     * Prevents [ShreyDownloadService] from stopping prematurely between consecutive batch items.
     */
    suspend fun awaitPendingBatchTransition(downloadId: String) {}
}

class DownloadQueueManager(
    private val context: Context,
    private val repository: RoomDownloadRepository,
    private val downloadEngine: DownloadEngine,
    private val storagePublisher: MediaStoragePublisher,
    private val settingsDataStore: SettingsDataStore,
    private val notificationManager: DownloadNotificationManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processorMutex = Mutex()
    private val initializedOnAppStart = AtomicBoolean(false)
    private val stopLoopOnSystemInterruption = AtomicBoolean(false)
    private var processorJob: Job? = null

    @Volatile
    private var activeDownloadId: String? = null
    @Volatile
    private var activeJob: Job? = null
    @Volatile
    private var lifecycleListener: DownloadLifecycleListener? = null
    @Volatile
    private var hostingServiceRef: WeakReference<ShreyDownloadService>? = null
    @Volatile
    private var workerNotificationUpdater: (suspend (ActiveTransferState) -> Unit)? = null

    private val explicitlyCancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val systemInterruptedIds = ConcurrentHashMap.newKeySet<String>()

    private val subtitleSelections = ConcurrentHashMap<String, SubtitleSelection>()
    private val subtitlePrefs by lazy {
        runCatching {
            context.getSharedPreferences(SUBTITLE_PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
    }

    private val _activeTransfer = MutableStateFlow<ActiveTransferState?>(null)
    val activeTransfer: StateFlow<ActiveTransferState?> = _activeTransfer.asStateFlow()

    val downloadsFlow: Flow<List<DownloadItem>> = repository.observeDownloads()

    fun setLifecycleListener(listener: DownloadLifecycleListener?) {
        lifecycleListener = listener
    }

    fun isTransferActive(): Boolean = activeDownloadId != null || processorJob?.isActive == true

    fun isForegroundServiceHosting(): Boolean = hostingServiceRef?.get() != null

    suspend fun hasActiveOrQueuedWork(): Boolean {
        return activeDownloadId != null || repository.getNextQueued() != null
    }

    suspend fun hasActiveOrPendingStandaloneDownload(): Boolean =
        repository.countActiveOrQueuedStandalone() > 0

    internal fun onForegroundServiceStarted(service: ShreyDownloadService) {
        hostingServiceRef = WeakReference(service)
    }

    internal fun onForegroundServiceDestroyed(
        service: ShreyDownloadService,
        expectedStop: Boolean
    ) {
        if (hostingServiceRef?.get() === service) {
            hostingServiceRef = null
        }
        if (!expectedStop) {
            val currentId = activeDownloadId
            if (currentId != null && !explicitlyCancelledIds.contains(currentId)) {
                Log.w(TAG, "Foreground download service destroyed unexpectedly during id=$currentId; recording recoverable interruption")
                interruptActiveTransfer(
                    downloadId = currentId,
                    userMessage = "Background download was interrupted by the system. Tap Retry to download again.",
                    technicalReason = "ShreyDownloadService destroyed unexpectedly while transfer was active",
                    postNotification = true
                )
            }
        }
    }

    fun initializeOnAppStart() {
        if (!initializedOnAppStart.compareAndSet(false, true)) return
        scope.launch {
            // Never disturb an active background transfer when the UI reconnects in a warm process.
            if (isTransferActive()) return@launch
            repository.reconcileInterruptedJobs()
            if (repository.getNextQueued() != null) {
                stopLoopOnSystemInterruption.set(false)
                ensureBackgroundExecutionStarted()
            }
        }
    }

    suspend fun enqueue(request: DownloadRequest): String {
        stopLoopOnSystemInterruption.set(false)
        explicitlyCancelledIds.remove(request.downloadId)
        systemInterruptedIds.remove(request.downloadId)
        if (request.subtitleSelection.isEnabled) {
            saveSubtitleSelection(request.downloadId, request.subtitleSelection)
        } else {
            clearSubtitleSelection(request.downloadId)
        }
        val id = repository.enqueue(request)
        ensureBackgroundExecutionStarted()
        return id
    }

    suspend fun retry(downloadId: String) {
        if (activeDownloadId == downloadId) return
        val existing = repository.getDownload(downloadId) ?: return
        if (existing.stage == DownloadStage.QUEUED) {
            ensureBackgroundExecutionStarted()
            return
        }
        stopLoopOnSystemInterruption.set(false)
        explicitlyCancelledIds.remove(downloadId)
        systemInterruptedIds.remove(downloadId)
        val currentSettings = settingsDataStore.settingsFlow.first()
        repository.prepareRetry(
            downloadId = downloadId,
            updatedDestinationTreeUri = currentSettings.customDestinationUri
        ) ?: return
        ensureBackgroundExecutionStarted()
    }

    suspend fun cancel(downloadId: String) {
        explicitlyCancelledIds.add(downloadId)
        val isCurrent = activeDownloadId == downloadId
        if (isCurrent) {
            downloadEngine.cancel(downloadId)
            activeJob?.cancel()
        }
        repository.markCancelled(downloadId)
        lifecycleListener?.onDownloadCancelled(downloadId)
    }

    suspend fun removeFromHistory(downloadId: String) {
        if (activeDownloadId == downloadId) {
            cancel(downloadId)
        }
        val existing = repository.getDownload(downloadId)
        storagePublisher.deleteOfflineAudioLyrics(existing?.subtitleUri)
        clearSubtitleSelection(downloadId)
        repository.removeFromHistory(downloadId)
    }

    /**
     * Removes an entry from the Downloads history list without touching Library or deleting
     * physical files. For completed downloads, sets `hiddenFromDownloadsHistory = true` so the
     * saved media stays visible in Library; for failed/cancelled/interrupted transfers (which
     * never appear in Library and have no saved media file), removes the transfer record.
     */
    suspend fun hideFromDownloadsHistory(downloadId: String) {
        val item = repository.getDownload(downloadId) ?: return
        if (item.stage == DownloadStage.COMPLETED) {
            repository.setHiddenFromDownloadsHistory(downloadId, hidden = true)
        } else {
            removeFromHistory(downloadId)
        }
    }

    suspend fun clearDownloadsHistory(): Int {
        return repository.clearDownloadsHistory()
    }

    /**
     * Hides a saved media item from Library without deleting the physical file or affecting
     * Downloads history. Recoverable via [unhideFromLibrary] / [unhideAllFromLibrary].
     */
    suspend fun hideFromLibrary(downloadId: String) {
        repository.setHiddenFromLibrary(downloadId, hidden = true)
    }

    suspend fun unhideFromLibrary(downloadId: String) {
        repository.setHiddenFromLibrary(downloadId, hidden = false)
    }

    suspend fun unhideAllFromLibrary(): Int {
        return repository.unhideAllFromLibrary()
    }

    suspend fun removeMissingRecord(downloadId: String) {
        val existing = repository.getDownload(downloadId)
        storagePublisher.deleteOfflineAudioLyrics(existing?.subtitleUri)
        clearSubtitleSelection(downloadId)
        repository.removeFromHistory(downloadId)
    }

    /**
     * Permanently deletes the physical file via MediaStore/SAF and removes the Room record ONLY
     * when the physical file was actually deleted or its absence is safely confirmed. When Android
     * requires system deletion approval (`PermissionRequired`), the user cancels (`Cancelled`), or
     * deletion fails (`Failure`), the database record is preserved so DB references stay consistent
     * with device storage.
     */
    suspend fun deleteDownloadedFileAndRecord(downloadId: String): FileDeleteResult {
        val item = repository.getDownload(downloadId) ?: return FileDeleteResult.Success(alreadyMissing = true)
        val result = storagePublisher.deletePublishedUriWithResult(item.destinationUri)
        if (result is FileDeleteResult.Success) {
            storagePublisher.deleteOfflineAudioLyrics(item.subtitleUri)
            clearSubtitleSelection(downloadId)
            repository.removeFromHistory(downloadId)
        }
        return result
    }

    /**
     * Finalizes a pending MediaStore deletion after the system approval dialog finishes.
     * - If the user declined/cancelled, returns [FileDeleteResult.Cancelled] and keeps the DB row.
     * - On Android 10 (`RecoverableSecurityException`, [requiresReDeleteAfterGrant] == true),
     *   re-executes the MediaStore delete now that one-time write access was granted.
     * - On Android 11+ (`MediaStore.createDeleteRequest`, [requiresReDeleteAfterGrant] == false),
     *   confirms physical absence before removing the DB record.
     */
    suspend fun completeApprovedFileDeletion(
        downloadId: String,
        approved: Boolean,
        requiresReDeleteAfterGrant: Boolean
    ): FileDeleteResult {
        if (!approved) {
            return FileDeleteResult.Cancelled("File deletion cancelled")
        }
        val item = repository.getDownload(downloadId) ?: return FileDeleteResult.Success(alreadyMissing = true)
        val result = storagePublisher.confirmDeletedAfterSystemApproval(
            uriString = item.destinationUri,
            requiresReDeleteAfterGrant = requiresReDeleteAfterGrant
        )
        if (result is FileDeleteResult.Success) {
            storagePublisher.deleteOfflineAudioLyrics(item.subtitleUri)
            clearSubtitleSelection(downloadId)
            repository.removeFromHistory(downloadId)
        }
        return result
    }

    fun handleServiceTimeout() {
        val currentId = activeDownloadId ?: return
        interruptActiveTransfer(
            downloadId = currentId,
            userMessage = "Background transfer time limit reached. Tap Retry to download again.",
            technicalReason = "Android foreground service dataSync timeout reached",
            postNotification = true
        )
    }

    internal fun handleWorkerStoppedUnexpectedly() {
        val currentId = activeDownloadId ?: return
        if (explicitlyCancelledIds.contains(currentId)) return
        interruptActiveTransfer(
            downloadId = currentId,
            userMessage = "Background download was stopped by Android battery policy. Tap Retry to download again.",
            technicalReason = "WorkManager background download worker cancelled by system",
            postNotification = true
        )
    }

    private fun interruptActiveTransfer(
        downloadId: String,
        userMessage: String,
        technicalReason: String,
        postNotification: Boolean
    ) {
        stopLoopOnSystemInterruption.set(true)
        systemInterruptedIds.add(downloadId)
        scope.launch {
            val existing = repository.getDownload(downloadId)
            val activeTitle = _activeTransfer.value?.takeIf { it.downloadId == downloadId }?.title
                ?: existing?.title
                ?: "Download"
            runCatching { downloadEngine.cancel(downloadId) }
            activeJob?.cancel()
            repository.markInterrupted(
                downloadId = downloadId,
                userError = userMessage,
                technicalError = technicalReason
            )
            lifecycleListener?.onDownloadInterrupted(
                downloadId = downloadId,
                reason = userMessage
            )
            // BatchDownloadCoordinator posts a single batch-paused summary for batch items;
            // standalone transfers post their own interrupted notification directly.
            if (postNotification && existing?.batchId == null) {
                val settings = runCatching { settingsDataStore.settingsFlow.first() }.getOrNull()
                notificationManager.showFailedNotification(
                    downloadId = downloadId,
                    title = activeTitle,
                    reason = "Interrupted — tap Retry",
                    notificationsEnabled = settings?.notificationsEnabled ?: true
                )
            }
        }
    }

    internal fun triggerQueueProcessing() {
        scope.launch {
            processorMutex.withLock {
                if (processorJob?.isActive == true) return@withLock
                stopLoopOnSystemInterruption.set(false)
                processorJob = scope.launch {
                    processQueueLoop(stopServiceWhenDone = true)
                }
            }
        }
    }

    /**
     * Entry point for [ShreyDownloadWorker] when WorkManager acts as the background host.
     * Shares [processorMutex] so it never competes with [ShreyDownloadService] or duplicates jobs.
     */
    internal suspend fun processQueueFromWorker(
        onForegroundUpdate: suspend (ActiveTransferState) -> Unit
    ) {
        val joinedExisting = processorMutex.withLock {
            workerNotificationUpdater = onForegroundUpdate
            val existing = processorJob
            if (existing?.isActive == true) {
                existing
            } else {
                stopLoopOnSystemInterruption.set(false)
                val workerDrivenJob = scope.launch {
                    processQueueLoop(stopServiceWhenDone = false)
                }
                processorJob = workerDrivenJob
                workerDrivenJob
            }
        }
        try {
            joinedExisting.join()
        } finally {
            workerNotificationUpdater = null
        }
    }

    private suspend fun processQueueLoop(stopServiceWhenDone: Boolean) {
        try {
            while (!stopLoopOnSystemInterruption.get()) {
                val next = repository.getNextQueued() ?: break
                val hydrated = attachSavedSubtitleSelection(next)
                runSingleDownload(hydrated)
                if (stopLoopOnSystemInterruption.get()) break
                // Give BatchDownloadCoordinator a deterministic chance to enqueue the next item
                // of an active playlist/channel BEFORE we conclude the queue is empty and stop
                // the foreground service.
                lifecycleListener?.awaitPendingBatchTransition(hydrated.downloadId)
            }
        } finally {
            _activeTransfer.value = null
            notificationManager.cancelActiveNotification()
            if (stopServiceWhenDone) {
                stopForegroundServiceSafely()
                ShreyDownloadWorker.cancelFallback(context)
            }
        }
    }

    private suspend fun runSingleDownload(request: DownloadRequest) {
        activeDownloadId = request.downloadId
        val settings = settingsDataStore.settingsFlow.first()

        // Network & mobile-data guard
        val networkCheckError = checkNetworkPolicy(settings.allowMobileData)
        if (networkCheckError != null) {
            repository.markFailed(
                downloadId = request.downloadId,
                userError = networkCheckError.userMessage,
                technicalError = networkCheckError.technicalDetails
            )
            lifecycleListener?.onDownloadFailed(request.downloadId, networkCheckError)
            if (request.batchId == null) {
                notificationManager.showFailedNotification(
                    downloadId = request.downloadId,
                    title = request.mediaTitle,
                    reason = networkCheckError.title,
                    notificationsEnabled = settings.notificationsEnabled
                )
            }
            activeDownloadId = null
            return
        }

        val initialProgress = DownloadProgress(
            downloadId = request.downloadId,
            stage = DownloadStage.PREPARING,
            progressPercent = null,
            message = "Preparing download…"
        )
        val initialTransfer = ActiveTransferState(
            downloadId = request.downloadId,
            title = request.mediaTitle,
            progress = initialProgress
        )
        _activeTransfer.value = initialTransfer
        postOngoingNotification(initialTransfer, settings.notificationsEnabled)

        var lastDbUpdateMs = 0L
        var lastStage: DownloadStage? = null

        val job = scope.launch {
            val result = downloadEngine.download(request) { progress ->
                val transferState = ActiveTransferState(
                    downloadId = request.downloadId,
                    title = request.mediaTitle,
                    progress = progress
                )
                _activeTransfer.value = transferState
                val now = System.currentTimeMillis()
                val stageChanged = progress.stage != lastStage
                if (stageChanged || now - lastDbUpdateMs >= 350L) {
                    lastDbUpdateMs = now
                    lastStage = progress.stage
                    scope.launch {
                        repository.updateProgress(progress)
                        workerNotificationUpdater?.invoke(transferState)
                    }
                    lifecycleListener?.onDownloadProgress(progress)
                    postOngoingNotification(transferState, settings.notificationsEnabled)
                }
            }

            // If a system timeout or unexpected service teardown already recorded INTERRUPTED,
            // do not overwrite that status with CANCELLED or FAILED.
            if (systemInterruptedIds.remove(request.downloadId)) {
                return@launch
            }

            when (result) {
                is DownloadResult.Success -> {
                    explicitlyCancelledIds.remove(request.downloadId)
                    repository.markCompleted(
                        downloadId = request.downloadId,
                        destinationUri = result.destinationUri,
                        displayName = result.displayName,
                        mimeType = result.mimeType,
                        fileSizeBytes = result.fileSizeBytes
                    )
                    if (!result.subtitleUri.isNullOrBlank()) {
                        repository.updateSubtitleMetadata(
                            downloadId = request.downloadId,
                            subtitleUri = result.subtitleUri,
                            subtitleLanguage = result.subtitleLanguage,
                            subtitleFormat = result.subtitleFormat,
                            subtitleIsAutoGenerated = result.subtitleIsAutoGenerated
                        )
                    }
                    lifecycleListener?.onDownloadCompleted(
                        downloadId = request.downloadId,
                        destinationUri = result.destinationUri,
                        displayName = result.displayName,
                        mimeType = result.mimeType,
                        fileSizeBytes = result.fileSizeBytes
                    )
                    // Avoid notification spam during multi-item playlists/channels:
                    // BatchDownloadCoordinator posts a single batch summary notification.
                    if (request.batchId == null) {
                        notificationManager.showCompletedNotification(
                            downloadId = request.downloadId,
                            title = request.mediaTitle,
                            notificationsEnabled = settings.notificationsEnabled
                        )
                    }
                }
                DownloadResult.Cancelled -> {
                    explicitlyCancelledIds.remove(request.downloadId)
                    repository.markCancelled(request.downloadId)
                    lifecycleListener?.onDownloadCancelled(request.downloadId)
                }
                is DownloadResult.Failure -> {
                    if (explicitlyCancelledIds.remove(request.downloadId)) {
                        repository.markCancelled(request.downloadId)
                        lifecycleListener?.onDownloadCancelled(request.downloadId)
                    } else {
                        repository.markFailed(
                            downloadId = request.downloadId,
                            userError = result.error.userMessage,
                            technicalError = result.error.technicalDetails
                        )
                        lifecycleListener?.onDownloadFailed(request.downloadId, result.error)
                        if (request.batchId == null) {
                            notificationManager.showFailedNotification(
                                downloadId = request.downloadId,
                                title = request.mediaTitle,
                                reason = result.error.title,
                                notificationsEnabled = settings.notificationsEnabled
                            )
                        }
                    }
                }
            }
        }

        activeJob = job
        try {
            job.join()
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            activeJob = null
            activeDownloadId = null
        }
    }

    private fun postOngoingNotification(
        transfer: ActiveTransferState,
        notificationsEnabled: Boolean
    ) {
        if (isForegroundServiceHosting()) {
            notificationManager.updateForegroundServiceNotification(
                downloadId = transfer.downloadId,
                title = transfer.title,
                progress = transfer.progress
            )
        } else {
            notificationManager.updateActiveNotification(
                downloadId = transfer.downloadId,
                title = transfer.title,
                progress = transfer.progress,
                notificationsEnabled = notificationsEnabled
            )
        }
    }

    private fun ensureBackgroundExecutionStarted() {
        // If ShreyDownloadService is already hosting or the queue loop is running inside it,
        // simply wake the single-flight loop without attempting a redundant FGS start.
        if (isForegroundServiceHosting()) {
            triggerQueueProcessing()
            return
        }

        val startedFgs = startForegroundServiceSafely()
        if (startedFgs) {
            triggerQueueProcessing()
        } else {
            // Android 12–16 blocked startForegroundService() from background (e.g.
            // ForegroundServiceStartNotAllowedException). Hand off cleanly to WorkManager.
            Log.w(TAG, "Direct FGS start blocked; scheduling WorkManager download fallback")
            ShreyDownloadWorker.enqueueFallback(context)
        }
    }

    private fun checkNetworkPolicy(allowMobileData: Boolean): ShreyError? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val network = cm.activeNetwork
            ?: return ShreyError.NetworkUnavailable("No active network connection")
        val caps = cm.getNetworkCapabilities(network)
            ?: return ShreyError.NetworkUnavailable("No network capabilities detected")
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return ShreyError.NetworkUnavailable("Network does not have internet capability")
        }
        if (!allowMobileData && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            return ShreyError.NetworkUnavailable(
                "Downloads over mobile/metered data are disabled in Settings"
            )
        }
        return null
    }

    private fun startForegroundServiceSafely(): Boolean {
        return runCatching {
            val intent = Intent(context, ShreyDownloadService::class.java).apply {
                action = ShreyDownloadService.ACTION_START_QUEUE
            }
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrElse { err ->
            Log.w(TAG, "startForegroundService failed: ${err::class.java.simpleName}: ${err.message}")
            false
        }
    }

    private fun stopForegroundServiceSafely() {
        val activeService = hostingServiceRef?.get()
        if (activeService != null) {
            activeService.requestCleanStop()
            return
        }
        runCatching {
            context.stopService(Intent(context, ShreyDownloadService::class.java))
        }
    }

    private fun saveSubtitleSelection(downloadId: String, selection: SubtitleSelection) {
        val encoded = encodeSubtitleSelection(selection) ?: run {
            clearSubtitleSelection(downloadId)
            return
        }
        val normalized = decodeSubtitleSelection(encoded) ?: selection
        subtitleSelections[downloadId] = normalized
        runCatching {
            subtitlePrefs?.edit()?.putString(downloadId, encoded)?.apply()
        }
    }

    private fun attachSavedSubtitleSelection(request: DownloadRequest): DownloadRequest {
        if (request.subtitleSelection.isEnabled) return request
        val saved = subtitleSelections[request.downloadId] ?: loadPersistedSubtitleSelection(request.downloadId)
        return if (saved != null && saved.isEnabled) {
            request.copy(subtitleSelection = saved)
        } else {
            request
        }
    }

    private fun loadPersistedSubtitleSelection(downloadId: String): SubtitleSelection? {
        val raw = runCatching { subtitlePrefs?.getString(downloadId, null) }.getOrNull() ?: return null
        val selection = decodeSubtitleSelection(raw) ?: return null
        subtitleSelections[downloadId] = selection
        return selection
    }

    private fun clearSubtitleSelection(downloadId: String) {
        subtitleSelections.remove(downloadId)
        runCatching {
            subtitlePrefs?.edit()?.remove(downloadId)?.apply()
        }
    }

    companion object {
        private const val TAG = "DownloadQueueManager"
        private const val SUBTITLE_PREFS_NAME = "shrey_subtitle_requests"
        private const val LABEL_SEPARATOR = "\u001F"

        internal fun encodeSubtitleSelection(selection: SubtitleSelection): String? {
            if (!selection.isEnabled) return null
            val validCodes = selection.languageCodes
                .map { it.trim() }
                .filter { UrlValidator.isSafeSubtitleLanguage(it) }
                .distinct()
            if (validCodes.isEmpty()) return null
            val sanitizedLabels = selection.languageLabels
                .map { it.replace('|', ' ').replace(LABEL_SEPARATOR, " ").trim() }
                .filter { it.isNotBlank() }
            return "${selection.mode.name}|${validCodes.joinToString(",")}|${sanitizedLabels.joinToString(LABEL_SEPARATOR)}"
        }

        internal fun decodeSubtitleSelection(raw: String?): SubtitleSelection? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split('|')
            if (parts.size < 2) return null
            val mode = runCatching { SubtitleMode.valueOf(parts[0]) }.getOrNull() ?: return null
            if (mode == SubtitleMode.OFF) return null
            val codes = parts[1]
                .split(',')
                .map { it.trim() }
                .filter { UrlValidator.isSafeSubtitleLanguage(it) }
                .distinct()
            if (codes.isEmpty()) return null
            val labels = parts.getOrNull(2)
                ?.takeIf { it.isNotBlank() }
                ?.split(LABEL_SEPARATOR)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            return SubtitleSelection(
                mode = mode,
                languageCodes = codes,
                languageLabels = labels
            )
        }
    }
}
