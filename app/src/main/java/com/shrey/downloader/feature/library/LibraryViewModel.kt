package com.shrey.downloader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shrey.downloader.core.service.DownloadQueueManager
import com.shrey.downloader.core.storage.FileDeleteResult
import com.shrey.downloader.core.storage.MediaStoragePublisher
import com.shrey.downloader.core.storage.PendingSystemDeleteRequest
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.LibraryFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryMediaEntry(
    val item: DownloadItem,
    val isAccessible: Boolean
)

data class LibraryUiState(
    val selectedFilter: LibraryFilter = LibraryFilter.ALL,
    val entries: List<LibraryMediaEntry> = emptyList(),
    val hiddenEntries: List<LibraryMediaEntry> = emptyList(),
    val showHiddenItems: Boolean = false,
    val totalVisibleCount: Int = 0,
    val videoCount: Int = 0,
    val audioCount: Int = 0,
    val imageCount: Int = 0
) {
    val hiddenCount: Int
        get() = hiddenEntries.size
}

class LibraryViewModel(
    private val queueManager: DownloadQueueManager,
    val storagePublisher: MediaStoragePublisher
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(LibraryFilter.ALL)
    private val showHiddenItems = MutableStateFlow(false)
    private val refreshTick = MutableStateFlow(0L)

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _pendingSystemDelete = MutableStateFlow<PendingSystemDeleteRequest?>(null)
    val pendingSystemDelete: StateFlow<PendingSystemDeleteRequest?> = _pendingSystemDelete.asStateFlow()

    val uiState: StateFlow<LibraryUiState> = combine(
        queueManager.downloadsFlow,
        selectedFilter,
        showHiddenItems,
        refreshTick
    ) { allItems, filter, showHidden, _ ->
        // Library displays all saved COMPLETED media regardless of `hiddenFromDownloadsHistory`.
        val completed = allItems.filter { it.stage == DownloadStage.COMPLETED }
        val visibleAll = completed.filterNot { it.hiddenFromLibrary }
        val hiddenAll = completed.filter { it.hiddenFromLibrary }

        val filteredVisible = when (filter) {
            LibraryFilter.ALL -> visibleAll
            LibraryFilter.VIDEOS -> visibleAll.filter {
                it.mode == DownloadMode.VIDEO_AUDIO || it.mode == DownloadMode.VIDEO_ONLY
            }
            LibraryFilter.AUDIO -> visibleAll.filter { it.mode == DownloadMode.AUDIO_ONLY }
            LibraryFilter.IMAGES -> visibleAll.filter { it.mode == DownloadMode.THUMBNAIL_ONLY }
        }

        val (checkedVisible, checkedHidden) = withContext(Dispatchers.IO) {
            val vis = filteredVisible.map { item ->
                LibraryMediaEntry(
                    item = item,
                    isAccessible = storagePublisher.isUriAccessible(item.destinationUri)
                )
            }
            val hid = hiddenAll.map { item ->
                LibraryMediaEntry(
                    item = item,
                    isAccessible = storagePublisher.isUriAccessible(item.destinationUri)
                )
            }
            vis to hid
        }

        LibraryUiState(
            selectedFilter = filter,
            entries = checkedVisible,
            hiddenEntries = checkedHidden,
            showHiddenItems = showHidden && checkedHidden.isNotEmpty(),
            totalVisibleCount = visibleAll.size,
            videoCount = visibleAll.count { it.mode == DownloadMode.VIDEO_AUDIO || it.mode == DownloadMode.VIDEO_ONLY },
            audioCount = visibleAll.count { it.mode == DownloadMode.AUDIO_ONLY },
            imageCount = visibleAll.count { it.mode == DownloadMode.THUMBNAIL_ONLY }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    fun consumeFeedbackMessage() {
        _feedbackMessage.value = null
    }

    fun consumePendingSystemDelete() {
        _pendingSystemDelete.value = null
    }

    fun onFilterSelected(filter: LibraryFilter) {
        selectedFilter.value = filter
    }

    fun toggleShowHiddenItems() {
        showHiddenItems.value = !showHiddenItems.value
    }

    fun refreshAccessibility() {
        refreshTick.value = System.currentTimeMillis()
    }

    fun hideFromLibrary(downloadId: String) {
        viewModelScope.launch {
            queueManager.hideFromLibrary(downloadId)
            _feedbackMessage.value = "Hidden from Library · File kept on device"
        }
    }

    fun unhideFromLibrary(downloadId: String) {
        viewModelScope.launch {
            queueManager.unhideFromLibrary(downloadId)
        }
    }

    fun unhideAllFromLibrary() {
        viewModelScope.launch {
            val restored = queueManager.unhideAllFromLibrary()
            showHiddenItems.value = false
            if (restored > 0) {
                _feedbackMessage.value = "Restored $restored hidden item${if (restored == 1) "" else "s"} to Library"
            }
        }
    }

    fun removeFromHistory(downloadId: String) {
        viewModelScope.launch {
            queueManager.removeMissingRecord(downloadId)
        }
    }

    fun deleteFileAndRecord(downloadId: String) {
        viewModelScope.launch {
            handleDeleteResult(downloadId, queueManager.deleteDownloadedFileAndRecord(downloadId))
        }
    }

    fun onSystemDeleteApprovalResult(
        downloadId: String,
        approved: Boolean,
        requiresReDeleteAfterGrant: Boolean
    ) {
        viewModelScope.launch {
            val result = queueManager.completeApprovedFileDeletion(
                downloadId = downloadId,
                approved = approved,
                requiresReDeleteAfterGrant = requiresReDeleteAfterGrant
            )
            handleDeleteResult(downloadId, result)
            refreshAccessibility()
        }
    }

    fun onSystemDeleteLaunchFailed(message: String) {
        _pendingSystemDelete.value = null
        _feedbackMessage.value = message
    }

    private fun handleDeleteResult(downloadId: String, result: FileDeleteResult) {
        when (result) {
            is FileDeleteResult.Success -> {
                _feedbackMessage.value = if (result.alreadyMissing) {
                    "File was already missing · Record removed"
                } else {
                    "File deleted from device"
                }
            }
            is FileDeleteResult.Cancelled -> {
                _feedbackMessage.value = result.message
            }
            is FileDeleteResult.PermissionRequired -> {
                if (result.intentSender != null) {
                    _pendingSystemDelete.value = PendingSystemDeleteRequest(
                        downloadId = downloadId,
                        intentSender = result.intentSender,
                        requiresReDeleteAfterGrant = result.requiresReDeleteAfterGrant
                    )
                } else {
                    _feedbackMessage.value = result.message
                }
            }
            is FileDeleteResult.Failure -> {
                _feedbackMessage.value = result.message
            }
        }
    }

    class Factory(
        private val queueManager: DownloadQueueManager,
        private val storagePublisher: MediaStoragePublisher
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(queueManager, storagePublisher) as T
        }
    }
}
