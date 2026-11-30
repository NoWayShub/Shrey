package com.shrey.downloader.core.service

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import java.util.concurrent.ConcurrentHashMap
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
    private var processorJob: Job? = null

    @Volatile
    private var activeDownloadId: String? = null
    @Volatile
    private var activeJob: Job? = null
    @Volatile
    private var lifecycleListener: DownloadLifecycleListener? = null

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

    fun isTransferActive(): Boolean = activeDownloadId != null

    suspend fun hasActiveOrPendingStandaloneDownload(): Boolean =
        repository.countActiveOrQueuedStandalone() > 0

    fun initializeOnAppStart() {
        scope.launch {
            repository.reconcileInterruptedJobs()
            // Resume any cleanly QUEUED items if present
            if (repository.getNextQueued() != null) {
                triggerQueueProcessing()
            }
        }
    }

    suspend fun enqueue(request: DownloadRequest): String {
        if (request.subtitleSelection.isEnabled) {
            saveSubtitleSelection(request.downloadId, request.subtitleSelection)
        } else {
            clearSubtitleSelection(request.downloadId)
        }
        val id = repository.enqueue(request)
        startForegroundServiceSafely()
        triggerQueueProcessing()
        return id
    }

    suspend fun retry(downloadId: String) {
        val retried = repository.prepareRetry(downloadId) ?: return
        startForegroundServiceSafely()
        triggerQueueProcessing()
    }

    suspend fun cancel(downloadId: String) {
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
            clearSubtitleSelection(downloadId)
            repository.removeFromHistory(downloadId)
        }
        return result
    }

    fun handleServiceTimeout() {
        val currentId = activeDownloadId
        if (currentId != null) {
            scope.launch {
                downloadEngine.cancel(currentId)
                activeJob?.cancel()
                repository.markFailed(
                    downloadId = currentId,
                    userError = "Background transfer time limit reached. Tap Retry to resume.",
                    technicalError = "Android foreground service dataSync timeout reached"
                )
            }
        }
    }

    private fun triggerQueueProcessing() {
        scope.launch {
            processorMutex.withLock {
                if (processorJob?.isActive == true) return@withLock
                processorJob = scope.launch {
                    processQueueLoop()
                }
            }
        }
    }

    private suspend fun processQueueLoop() {
        while (true) {
            val next = repository.getNextQueued() ?: break
            val hydrated = attachSavedSubtitleSelection(next)
            runSingleDownload(hydrated)
        }
        _activeTransfer.value = null
        notificationManager.cancelActiveNotification()
        stopForegroundServiceSafely()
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
            notificationManager.showFailedNotification(
                downloadId = request.downloadId,
                title = request.mediaTitle,
                reason = networkCheckError.title,
                notificationsEnabled = settings.notificationsEnabled
            )
            activeDownloadId = null
            return
        }

        var lastDbUpdateMs = 0L
        var lastStage: DownloadStage? = null

        val job = scope.launch {
            val result = downloadEngine.download(request) { progress ->
                _activeTransfer.value = ActiveTransferState(
                    downloadId = request.downloadId,
                    title = request.mediaTitle,
                    progress = progress
                )
                val now = System.currentTimeMillis()
                val stageChanged = progress.stage != lastStage
                if (stageChanged || now - lastDbUpdateMs >= 350L) {
                    lastDbUpdateMs = now
                    lastStage = progress.stage
                    scope.launch {
                        repository.updateProgress(progress)
                    }
                    lifecycleListener?.onDownloadProgress(progress)
                    notificationManager.updateActiveNotification(
                        downloadId = request.downloadId,
                        title = request.mediaTitle,
                        progress = progress,
                        notificationsEnabled = settings.notificationsEnabled
                    )
                }
            }

            when (result) {
                is DownloadResult.Success -> {
                    repository.markCompleted(
                        downloadId = request.downloadId,
                        destinationUri = result.destinationUri,
                        displayName = result.displayName,
                        mimeType = result.mimeType,
                        fileSizeBytes = result.fileSizeBytes
                    )
                    lifecycleListener?.onDownloadCompleted(
                        downloadId = request.downloadId,
                        destinationUri = result.destinationUri,
                        displayName = result.displayName,
                        mimeType = result.mimeType,
                        fileSizeBytes = result.fileSizeBytes
                    )
                    notificationManager.showCompletedNotification(
                        downloadId = request.downloadId,
                        title = request.mediaTitle,
                        notificationsEnabled = settings.notificationsEnabled
                    )
                }
                DownloadResult.Cancelled -> {
                    repository.markCancelled(request.downloadId)
                    lifecycleListener?.onDownloadCancelled(request.downloadId)
                }
                is DownloadResult.Failure -> {
                    repository.markFailed(
                        downloadId = request.downloadId,
                        userError = result.error.userMessage,
                        technicalError = result.error.technicalDetails
                    )
                    lifecycleListener?.onDownloadFailed(request.downloadId, result.error)
                    notificationManager.showFailedNotification(
                        downloadId = request.downloadId,
                        title = request.mediaTitle,
                        reason = result.error.title,
                        notificationsEnabled = settings.notificationsEnabled
                    )
                }
            }
        }

        activeJob = job
        job.join()
        activeJob = null
        activeDownloadId = null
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

    private fun startForegroundServiceSafely() {
        runCatching {
            val intent = Intent(context, ShreyDownloadService::class.java).apply {
                action = ShreyDownloadService.ACTION_START_QUEUE
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private fun stopForegroundServiceSafely() {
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
