package com.shrey.downloader.core.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.shrey.downloader.core.player.lyrics.OfflineLyricsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Reactive controller bridging Jetpack Compose UI with [ShreyAudioPlaybackService] via Media3's
 * [MediaController]. Connects lazily on first playback action so cold-start cost is zero.
 */
class ShreyAudioPlayerController(
    private val context: Context,
    private val lyricsRepository: OfflineLyricsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pendingActions = ArrayDeque<(MediaController) -> Unit>()

    private var positionTickerJob: Job? = null
    private var lyricsLoadJob: Job? = null
    private var lastLoadedLyricsTrackKey: String? = null
    @Volatile
    private var highFrequencyPollingEnabled: Boolean = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val queueChanged = events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_MEDIA_METADATA_CHANGED,
                Player.EVENT_PLAYLIST_METADATA_CHANGED
            )
            syncFromPlayer(player, rebuildQueue = queueChanged)
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Unable to play this audio file. It may have been moved or removed."
                )
            }
            updatePositionTicker(false)
        }
    }

    /**
     * Enables 80 ms polling while full-screen Now Playing / Lyrics is expanded and relaxes to
     * 250 ms when only the compact mini-player progress hairline is visible.
     */
    fun setHighFrequencyPositionUpdates(enabled: Boolean) {
        highFrequencyPollingEnabled = enabled
        val activePlayer = controller
        if (enabled && activePlayer != null && activePlayer.isPlaying) {
            syncPositionSnapshot(activePlayer)
        }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack> = listOf(track)) {
        val effectiveQueue = if (queue.any { it.id == track.id }) {
            queue
        } else {
            listOf(track) + queue
        }
        val startIndex = effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playQueue(effectiveQueue, startIndex)
    }

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val clampedIndex = startIndex.coerceIn(0, tracks.lastIndex)
        withController { player ->
            val mediaItems = tracks.map { it.toMediaItem() }
            player.setMediaItems(mediaItems, clampedIndex, 0L)
            player.prepare()
            player.play()
            _state.update { it.copy(errorMessage = null) }
            syncFromPlayer(player)
        }
    }

    fun playNext(track: AudioTrack) {
        withController { player ->
            if (player.mediaItemCount == 0) {
                player.setMediaItem(track.toMediaItem())
                player.prepare()
                player.play()
            } else {
                val existingIndex = findMediaItemIndex(player, track.id)
                val insertIndex = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
                if (existingIndex >= 0 && existingIndex != player.currentMediaItemIndex) {
                    val adjustedTarget = if (existingIndex < insertIndex) insertIndex - 1 else insertIndex
                    player.moveMediaItem(existingIndex, adjustedTarget)
                } else if (existingIndex < 0) {
                    player.addMediaItem(insertIndex, track.toMediaItem())
                }
            }
            syncFromPlayer(player)
        }
    }

    fun addToQueue(track: AudioTrack) {
        withController { player ->
            if (player.mediaItemCount == 0) {
                player.setMediaItem(track.toMediaItem())
                player.prepare()
                player.play()
            } else if (findMediaItemIndex(player, track.id) < 0) {
                player.addMediaItem(track.toMediaItem())
            }
            syncFromPlayer(player)
        }
    }

    fun togglePlayPause() {
        withController { player ->
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                } else if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                    player.prepare()
                }
                player.play()
            }
            syncFromPlayer(player)
        }
    }

    fun skipNext() {
        withController { player ->
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                if (!player.isPlaying) {
                    player.play()
                }
            } else if (player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 0) {
                player.seekToDefaultPosition(0)
                player.play()
            }
            syncFromPlayer(player)
        }
    }

    fun skipPrevious() {
        withController { player ->
            if (player.currentPosition > RESTART_TRACK_THRESHOLD_MS) {
                player.seekTo(0L)
            } else if (player.hasPreviousMediaItem()) {
                player.seekToPreviousMediaItem()
            } else {
                player.seekTo(0L)
            }
            syncFromPlayer(player)
        }
    }

    fun seekTo(positionMs: Long) {
        withController { player ->
            val duration = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
            val target = positionMs.coerceIn(0L, duration)
            player.seekTo(target)
            _state.update {
                it.copy(
                    positionMs = target,
                    positionAnchorRealtimeMs = SystemClock.elapsedRealtime()
                )
            }
        }
    }

    fun playQueueIndex(index: Int) {
        withController { player ->
            if (index !in 0 until player.mediaItemCount) return@withController
            player.seekToDefaultPosition(index)
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
            syncFromPlayer(player)
        }
    }

    fun removeFromQueue(index: Int) {
        withController { player ->
            if (index !in 0 until player.mediaItemCount) return@withController
            player.removeMediaItem(index)
            if (player.mediaItemCount == 0) {
                player.stop()
                lastLoadedLyricsTrackKey = null
            }
            syncFromPlayer(player)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        withController { player ->
            if (fromIndex !in 0 until player.mediaItemCount || toIndex !in 0 until player.mediaItemCount) {
                return@withController
            }
            if (fromIndex == toIndex) return@withController
            player.moveMediaItem(fromIndex, toIndex)
            syncFromPlayer(player)
        }
    }

    fun clearQueue() {
        stopAndDismiss()
    }

    fun toggleRepeatMode() {
        withController { player ->
            val nextMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            player.repeatMode = nextMode
            syncFromPlayer(player)
        }
    }

    fun toggleShuffle() {
        withController { player ->
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            syncFromPlayer(player)
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun stopAndDismiss() {
        updatePositionTicker(false)
        lyricsLoadJob?.cancel()
        lastLoadedLyricsTrackKey = null
        val activeController = controller
        if (activeController != null) {
            activeController.stop()
            activeController.clearMediaItems()
        } else {
            pendingActions.clear()
        }
        _state.value = AudioPlaybackState()
    }

    /**
     * Removes a deleted download from the active playback queue if present.
     */
    fun onDownloadRemoved(downloadId: String) {
        val activeController = controller ?: return
        scope.launch {
            val idx = findMediaItemIndex(activeController, downloadId)
            if (idx >= 0) {
                activeController.removeMediaItem(idx)
                if (activeController.mediaItemCount == 0) {
                    activeController.stop()
                    lastLoadedLyricsTrackKey = null
                }
                syncFromPlayer(activeController)
            }
        }
    }

    fun release() {
        updatePositionTicker(false)
        lyricsLoadJob?.cancel()
        pendingActions.clear()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    private fun withController(action: (MediaController) -> Unit) {
        scope.launch {
            val ready = controller
            if (ready != null) {
                action(ready)
                return@launch
            }
            pendingActions.addLast(action)
            ensureControllerConnecting()
        }
    }

    private fun ensureControllerConnecting() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(
            context.applicationContext,
            ComponentName(context.applicationContext, ShreyAudioPlaybackService::class.java)
        )
        val future = MediaController.Builder(context.applicationContext, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                val connected = runCatching { future.get() }.getOrNull()
                if (connected == null) {
                    controllerFuture = null
                    pendingActions.clear()
                    _state.update {
                        it.copy(errorMessage = "Could not start Shrey audio playback service.")
                    }
                    return@addListener
                }
                controller = connected
                connected.addListener(playerListener)
                while (pendingActions.isNotEmpty()) {
                    val nextAction = pendingActions.removeFirst()
                    runCatching { nextAction(connected) }
                }
                syncFromPlayer(connected)
            },
            ContextCompat.getMainExecutor(context.applicationContext)
        )
    }

    private fun syncFromPlayer(player: Player, rebuildQueue: Boolean = true) {
        val count = player.mediaItemCount
        if (count == 0) {
            updatePositionTicker(false)
            lastLoadedLyricsTrackKey = null
            _state.value = AudioPlaybackState()
            return
        }

        val existingQueue = _state.value.queue
        val currentIdx = player.currentMediaItemIndex.takeIf { it in 0 until count } ?: 0
        val currentMediaId = player.getMediaItemAt(currentIdx).mediaId
        val mustRebuildQueue = rebuildQueue ||
            existingQueue.size != count ||
            existingQueue.getOrNull(currentIdx)?.id != currentMediaId

        val queue = if (mustRebuildQueue) {
            buildList(count) {
                for (i in 0 until count) {
                    add(player.getMediaItemAt(i).toAudioTrack())
                }
            }
        } else {
            existingQueue
        }
        val currentTrack = queue.getOrNull(currentIdx)
        val duration = player.duration.takeIf { it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        val speed = player.playbackParameters.speed.coerceIn(0.25f, 4f)
        val anchorNow = SystemClock.elapsedRealtime()
        val repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> AudioRepeatMode.ALL
            Player.REPEAT_MODE_ONE -> AudioRepeatMode.ONE
            else -> AudioRepeatMode.OFF
        }
        val isBuffering = player.playbackState == Player.STATE_BUFFERING

        _state.update { prev ->
            val preserveLyrics = prev.currentTrack?.id == currentTrack?.id &&
                prev.currentTrack?.subtitleUri == currentTrack?.subtitleUri
            prev.copy(
                queue = queue,
                currentIndex = currentIdx,
                currentTrack = currentTrack,
                isPlaying = player.isPlaying,
                isBuffering = isBuffering,
                positionMs = position,
                durationMs = duration,
                playbackSpeed = speed,
                positionAnchorRealtimeMs = anchorNow,
                repeatMode = repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                lyricsState = if (preserveLyrics) prev.lyricsState else LyricsUiState.None
            )
        }

        updatePositionTicker(player.isPlaying)
        if (currentTrack != null) {
            ensureLyricsLoaded(currentTrack)
        }
    }

    private fun ensureLyricsLoaded(track: AudioTrack) {
        val key = "${track.id}|${track.subtitleUri.orEmpty()}"
        if (key == lastLoadedLyricsTrackKey) return
        lastLoadedLyricsTrackKey = key
        lyricsLoadJob?.cancel()

        val subtitleUri = track.subtitleUri
        if (subtitleUri.isNullOrBlank()) {
            _state.update { it.copy(lyricsState = LyricsUiState.Unavailable) }
            return
        }

        _state.update { it.copy(lyricsState = LyricsUiState.Loading) }
        lyricsLoadJob = scope.launch {
            val loaded = lyricsRepository.loadLyrics(
                subtitleUri = subtitleUri,
                formatHint = track.subtitleFormat,
                language = track.subtitleLanguage,
                isAutoGenerated = track.subtitleIsAutoGenerated
            )
            // Guard against race if track changed while loading
            if (_state.value.currentTrack?.id != track.id) return@launch
            _state.update {
                it.copy(
                    lyricsState = if (loaded != null && !loaded.isEmpty) {
                        LyricsUiState.Available(loaded)
                    } else {
                        LyricsUiState.Unavailable
                    }
                )
            }
        }
    }

    private fun syncPositionSnapshot(player: Player) {
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val speed = player.playbackParameters.speed.coerceIn(0.25f, 4f)
        val anchorNow = SystemClock.elapsedRealtime()
        _state.update { prev ->
            if (prev.positionMs == pos && prev.durationMs == dur && prev.playbackSpeed == speed) {
                prev
            } else {
                prev.copy(
                    positionMs = pos,
                    durationMs = dur,
                    playbackSpeed = speed,
                    positionAnchorRealtimeMs = anchorNow
                )
            }
        }
    }

    private fun updatePositionTicker(isPlaying: Boolean) {
        if (!isPlaying) {
            positionTickerJob?.cancel()
            positionTickerJob = null
            return
        }
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                // Suspend completely with 0 wakeups when no UI collector is active (background/screen off)
                if (_state.subscriptionCount.value <= 0) {
                    _state.subscriptionCount.first { it > 0 }
                }
                val player = controller ?: break
                if (!player.isPlaying) break
                syncPositionSnapshot(player)
                val pollDelayMs = if (highFrequencyPollingEnabled) {
                    POSITION_POLL_EXPANDED_MS
                } else {
                    POSITION_POLL_MINI_MS
                }
                delay(pollDelayMs)
            }
        }
    }

    private fun findMediaItemIndex(player: Player, trackId: String): Int {
        for (i in 0 until player.mediaItemCount) {
            if (player.getMediaItemAt(i).mediaId == trackId) return i
        }
        return -1
    }

    private fun AudioTrack.toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_MEDIA_URI, mediaUri)
            putString(EXTRA_MIME_TYPE, mimeType)
            putString(EXTRA_SUBTITLE_URI, subtitleUri)
            putString(EXTRA_SUBTITLE_LANG, subtitleLanguage)
            putString(EXTRA_SUBTITLE_FORMAT, subtitleFormat)
            putBoolean(EXTRA_SUBTITLE_AUTO, subtitleIsAutoGenerated)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist ?: "Shrey")
            .apply {
                artworkUri?.let { runCatching { Uri.parse(it) }.getOrNull() }?.let { setArtworkUri(it) }
            }
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(mediaUri))
            .apply {
                mimeType?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
            }
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toAudioTrack(): AudioTrack {
        val meta = mediaMetadata
        val extras = meta.extras
        val resolvedUri = extras?.getString(EXTRA_MEDIA_URI)
            ?: localConfiguration?.uri?.toString()
            ?: ""
        return AudioTrack(
            id = mediaId.ifBlank { resolvedUri },
            title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: "Untitled Audio",
            artist = meta.artist?.toString()?.takeIf { it.isNotBlank() && it != "Shrey" },
            mediaUri = resolvedUri,
            artworkUri = meta.artworkUri?.toString(),
            mimeType = extras?.getString(EXTRA_MIME_TYPE) ?: localConfiguration?.mimeType,
            subtitleUri = extras?.getString(EXTRA_SUBTITLE_URI),
            subtitleLanguage = extras?.getString(EXTRA_SUBTITLE_LANG),
            subtitleFormat = extras?.getString(EXTRA_SUBTITLE_FORMAT),
            subtitleIsAutoGenerated = extras?.getBoolean(EXTRA_SUBTITLE_AUTO, false) ?: false
        )
    }

    companion object {
        private const val POSITION_POLL_EXPANDED_MS = 80L
        private const val POSITION_POLL_MINI_MS = 250L
        private const val RESTART_TRACK_THRESHOLD_MS = 3_000L

        private const val EXTRA_MEDIA_URI = "shrey.audio.media_uri"
        private const val EXTRA_MIME_TYPE = "shrey.audio.mime_type"
        private const val EXTRA_SUBTITLE_URI = "shrey.audio.subtitle_uri"
        private const val EXTRA_SUBTITLE_LANG = "shrey.audio.subtitle_lang"
        private const val EXTRA_SUBTITLE_FORMAT = "shrey.audio.subtitle_format"
        private const val EXTRA_SUBTITLE_AUTO = "shrey.audio.subtitle_auto"
    }
}
