package com.shrey.downloader.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.shrey.downloader.core.player.AudioPlaybackState
import com.shrey.downloader.core.player.AudioTrack
import com.shrey.downloader.core.player.ShreyAudioPlayerController
import com.shrey.downloader.core.player.toAudioTrack
import com.shrey.downloader.domain.model.BatchItem
import com.shrey.downloader.domain.model.DownloadItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AudioPlayerViewModel(
    private val controller: ShreyAudioPlayerController
) : ViewModel() {

    val playbackState: StateFlow<AudioPlaybackState> = controller.state

    private val _isNowPlayingExpanded = MutableStateFlow(false)
    val isNowPlayingExpanded: StateFlow<Boolean> = _isNowPlayingExpanded.asStateFlow()

    fun openNowPlaying() {
        if (controller.state.value.hasActiveTrack) {
            _isNowPlayingExpanded.value = true
            controller.setHighFrequencyPositionUpdates(true)
        }
    }

    fun closeNowPlaying() {
        _isNowPlayingExpanded.value = false
        controller.setHighFrequencyPositionUpdates(false)
    }

    fun playAudioDownload(
        item: DownloadItem,
        contextAudioItems: List<DownloadItem> = emptyList()
    ): Boolean {
        val target = item.toAudioTrack() ?: return false
        val queue = contextAudioItems
            .mapNotNull { it.toAudioTrack() }
            .ifEmpty { listOf(target) }
        controller.playTrack(target, queue)
        return true
    }

    fun playAudioBatchItem(item: BatchItem): Boolean {
        val uri = item.destinationUri?.takeIf { it.isNotBlank() } ?: return false
        val isAudio = item.mimeType?.startsWith("audio/", ignoreCase = true) == true
        if (!isAudio) return false
        val track = AudioTrack(
            id = item.downloadId ?: item.itemId,
            title = item.title.ifBlank { item.outputDisplayName ?: "Untitled Audio" },
            artist = null,
            mediaUri = uri,
            artworkUri = item.thumbnailUrl,
            mimeType = item.mimeType
        )
        controller.playTrack(track)
        return true
    }

    fun playNextDownload(item: DownloadItem): Boolean {
        val track = item.toAudioTrack() ?: return false
        controller.playNext(track)
        return true
    }

    fun addToQueueDownload(item: DownloadItem): Boolean {
        val track = item.toAudioTrack() ?: return false
        controller.addToQueue(track)
        return true
    }

    fun togglePlayPause() = controller.togglePlayPause()
    fun skipNext() = controller.skipNext()
    fun skipPrevious() = controller.skipPrevious()
    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)
    fun playQueueIndex(index: Int) = controller.playQueueIndex(index)
    fun removeFromQueue(index: Int) {
        controller.removeFromQueue(index)
        if (!controller.state.value.hasActiveTrack) {
            closeNowPlaying()
        }
    }
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = controller.moveQueueItem(fromIndex, toIndex)
    fun clearQueue() {
        closeNowPlaying()
        controller.clearQueue()
    }
    fun toggleRepeatMode() = controller.toggleRepeatMode()
    fun toggleShuffle() = controller.toggleShuffle()
    fun dismissError() = controller.dismissError()
    fun stopAndDismiss() {
        closeNowPlaying()
        controller.stopAndDismiss()
    }

    fun onDownloadDeleted(downloadId: String) {
        controller.onDownloadRemoved(downloadId)
        if (!controller.state.value.hasActiveTrack) {
            closeNowPlaying()
        }
    }

    override fun onCleared() {
        controller.setHighFrequencyPositionUpdates(false)
        super.onCleared()
    }

    class Factory(
        private val controller: ShreyAudioPlayerController
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AudioPlayerViewModel(controller) as T
        }
    }
}
