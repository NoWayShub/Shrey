package com.shrey.downloader.feature.video

import android.app.Application
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.shrey.downloader.core.storage.MediaStoragePublisher
import com.shrey.downloader.core.video.VideoAspectMode
import com.shrey.downloader.core.video.VideoDetailsInfo
import com.shrey.downloader.core.video.VideoPlaybackUiState
import com.shrey.downloader.core.video.VideoQueueItem
import com.shrey.downloader.core.video.VideoTrackOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Lifecycle-aware Media3 [ExoPlayer] controller for Shrey's Native Liquid Glass Video Player.
 *
 * Key design choices:
 * - Prioritizes hardware-accelerated decoding via [DefaultRenderersFactory] with graceful codec
 *   fallback (`setEnableDecoderFallback(true)`) for 2160p 4K/HDR streams.
 * - Binds directly to a native [SurfaceView] via [attachSurfaceView] for zero-copy hardware
 *   composition (never blurs or captures the video surface).
 * - Preserves playback position, selected tracks, speed, and queue across rotation and
 *   configuration changes inside ViewModel scope.
 */
@OptIn(UnstableApi::class)
class VideoPlayerViewModel(
    application: Application,
    private val storagePublisher: MediaStoragePublisher
) : AndroidViewModel(application) {

    companion object {
        val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        private const val POSITION_POLL_PLAYING_MS = 200L
        private const val POSITION_POLL_PAUSED_MS = 600L
        private const val PREVIOUS_RESTART_THRESHOLD_MS = 3_000L
    }

    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(VideoPlaybackUiState())
    val uiState: StateFlow<VideoPlaybackUiState> = _uiState.asStateFlow()

    private val trackSelector = DefaultTrackSelector(appContext)
    private val exoPlayer: ExoPlayer = buildExoPlayer()

    private var initializedSessionKey: String? = null
    private var attachedSurfaceView: SurfaceView? = null
    private var attachedTextureView: TextureView? = null
    private var loadJob: Job? = null
    private var positionTickerJob: Job? = null
    private var detailsProbeJob: Job? = null
    private var isHostResumed: Boolean = true
    private var wasPlayingBeforeBackground: Boolean = false
    private var fileMetadataCache: MutableMap<String, ProbedFileMeta> = mutableMapOf()

    private data class ProbedFileMeta(
        val fileName: String?,
        val fileSizeBytes: Long?,
        val savedAtMillis: Long?
    )

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            syncPlayerState()
            if (playbackState == Player.STATE_READY) {
                refreshVideoDetails()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncPlayerState()
            updatePositionTicker(isPlaying)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _uiState.update {
                    it.copy(
                        videoWidth = videoSize.width,
                        videoHeight = videoSize.height,
                        pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio.takeIf { r -> r > 0f } ?: 1f
                    )
                }
                refreshVideoDetails()
            }
        }

        override fun onRenderedFirstFrame() {
            _uiState.update { it.copy(hasRenderedFirstFrame = true) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateTrackOptions(tracks)
            refreshVideoDetails()
        }

        override fun onCues(cueGroup: CueGroup) {
            val lines = cueGroup.cues
                .mapNotNull { it.text?.toString()?.trim() }
                .filter { it.isNotEmpty() }
            _uiState.update { it.copy(activeCues = lines) }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _uiState.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val (friendly, detail) = classifyPlaybackError(error)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = friendly,
                    errorDetail = detail
                )
            }
            updatePositionTicker(false)
        }
    }

    init {
        exoPlayer.addListener(playerListener)
    }

    private fun buildExoPlayer(): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            .build()
    }

    fun initializeQueueIfNeeded(
        items: List<VideoQueueItem>,
        startIndex: Int,
        initialPositionMs: Long = 0L,
        forceReload: Boolean = false
    ) {
        if (items.isEmpty()) {
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    errorMessage = "No playable video was provided.",
                    errorDetail = null
                )
            }
            return
        }
        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        val targetItem = items[safeIndex]
        val sessionKey = "${targetItem.id}|${targetItem.mediaUri}|${items.size}|$safeIndex"
        if (!forceReload && initializedSessionKey == sessionKey && _uiState.value.queue.isNotEmpty()) {
            return
        }
        initializedSessionKey = sessionKey

        _uiState.update {
            it.copy(
                queue = items,
                currentIndex = safeIndex,
                positionMs = initialPositionMs.coerceAtLeast(0L),
                durationMs = 0L,
                bufferedPositionMs = 0L,
                isBuffering = true,
                isEnded = false,
                activeCues = emptyList(),
                errorMessage = null,
                errorDetail = null
            )
        }
        loadIndex(index = safeIndex, startPositionMs = initialPositionMs.coerceAtLeast(0L), playWhenReady = true)
    }

    fun attachSurfaceView(surfaceView: SurfaceView) {
        if (attachedSurfaceView === surfaceView) return
        attachedTextureView?.let { exoPlayer.clearVideoTextureView(it) }
        attachedTextureView = null
        attachedSurfaceView?.let { exoPlayer.clearVideoSurfaceView(it) }
        attachedSurfaceView = surfaceView
        exoPlayer.setVideoSurfaceView(surfaceView)
    }

    fun detachSurfaceView(surfaceView: SurfaceView) {
        if (attachedSurfaceView === surfaceView) {
            exoPlayer.clearVideoSurfaceView(surfaceView)
            attachedSurfaceView = null
        }
    }

    fun attachTextureView(textureView: TextureView) {
        if (attachedTextureView === textureView) return
        attachedSurfaceView?.let { exoPlayer.clearVideoSurfaceView(it) }
        attachedSurfaceView = null
        attachedTextureView?.let { exoPlayer.clearVideoTextureView(it) }
        attachedTextureView = textureView
        exoPlayer.setVideoTextureView(textureView)
    }

    fun detachTextureView(textureView: TextureView) {
        if (attachedTextureView === textureView) {
            exoPlayer.clearVideoTextureView(textureView)
            attachedTextureView = null
        }
    }

    fun togglePlayPause() {
        val state = _uiState.value
        if (state.errorMessage != null) {
            retryCurrentVideo()
            return
        }
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            } else if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }
            exoPlayer.play()
        }
        syncPlayerState()
    }

    fun play() {
        if (_uiState.value.errorMessage != null) return
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
        }
        exoPlayer.play()
        syncPlayerState()
    }

    fun pause() {
        exoPlayer.pause()
        syncPlayerState()
    }

    fun onHostPaused() {
        isHostResumed = false
        val shouldResumeLater = exoPlayer.playWhenReady && exoPlayer.playbackState != Player.STATE_ENDED
        wasPlayingBeforeBackground = wasPlayingBeforeBackground || shouldResumeLater
        if (exoPlayer.playWhenReady) {
            exoPlayer.pause()
        }
        updatePositionTicker(false)
    }

    fun onHostResumed() {
        isHostResumed = true
        val awaitingInitialLoad = loadJob?.isActive == true && exoPlayer.playbackState == Player.STATE_IDLE
        if (wasPlayingBeforeBackground && _uiState.value.errorMessage == null && !_uiState.value.isEnded) {
            exoPlayer.play()
        }
        wasPlayingBeforeBackground = false
        if (!awaitingInitialLoad) {
            syncPlayerState()
            updatePositionTicker(exoPlayer.isPlaying)
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = resolveDurationMs()
        val clamped = if (duration > 0L) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        exoPlayer.seekTo(clamped)
        _uiState.update {
            it.copy(
                positionMs = clamped,
                isEnded = false
            )
        }
    }

    fun seekBy(deltaMs: Long): Long {
        val current = exoPlayer.currentPosition.coerceAtLeast(0L)
        val duration = resolveDurationMs()
        val target = if (duration > 0L) {
            (current + deltaMs).coerceIn(0L, duration)
        } else {
            (current + deltaMs).coerceAtLeast(0L)
        }
        exoPlayer.seekTo(target)
        _uiState.update {
            it.copy(
                positionMs = target,
                isEnded = false
            )
        }
        return target
    }

    fun playNext(): Boolean {
        val state = _uiState.value
        if (!state.hasNext) return false
        val nextIndex = state.currentIndex + 1
        loadIndex(index = nextIndex, startPositionMs = 0L, playWhenReady = true)
        return true
    }

    fun playPrevious(): Boolean {
        val state = _uiState.value
        val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (currentPos > PREVIOUS_RESTART_THRESHOLD_MS || !state.hasPrevious) {
            seekTo(0L)
            return false
        }
        val prevIndex = state.currentIndex - 1
        loadIndex(index = prevIndex, startPositionMs = 0L, playWhenReady = true)
        return true
    }

    fun retryCurrentVideo() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val resumePos = state.positionMs.coerceAtLeast(0L)
        loadIndex(index = state.currentIndex, startPositionMs = resumePos, playWhenReady = true)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun toggleAspectMode(): VideoAspectMode {
        val next = _uiState.value.aspectMode.next()
        _uiState.update { it.copy(aspectMode = next) }
        return next
    }

    fun setAspectMode(mode: VideoAspectMode) {
        _uiState.update { it.copy(aspectMode = mode) }
    }

    fun toggleLock() {
        _uiState.update { it.copy(isLocked = !it.isLocked) }
    }

    fun setLocked(locked: Boolean) {
        _uiState.update { it.copy(isLocked = locked) }
    }

    fun toggleRemainingTimeDisplay() {
        _uiState.update { it.copy(showRemainingTime = !it.showRemainingTime) }
    }

    fun selectAudioTrack(option: VideoTrackOption) {
        val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val updatedParams = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        exoPlayer.trackSelectionParameters = updatedParams
    }

    fun selectSubtitleTrack(option: VideoTrackOption?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            _uiState.update { it.copy(subtitlesDisabled = true, activeCues = emptyList()) }
        } else {
            val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            _uiState.update { it.copy(subtitlesDisabled = false) }
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    private fun loadIndex(index: Int, startPositionMs: Long, playWhenReady: Boolean) {
        val queue = _uiState.value.queue
        val item = queue.getOrNull(index) ?: return

        // Reset per-video track overrides cleanly (keep subtitles off by default until chosen)
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()

        _uiState.update {
            it.copy(
                currentIndex = index,
                positionMs = startPositionMs,
                durationMs = 0L,
                bufferedPositionMs = 0L,
                videoWidth = 0,
                videoHeight = 0,
                pixelWidthHeightRatio = 1f,
                isHdrVideo = false,
                hasRenderedFirstFrame = false,
                isBuffering = true,
                isEnded = false,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                subtitlesDisabled = true,
                activeCues = emptyList(),
                errorMessage = null,
                errorDetail = null,
                details = buildBasicDetails(item)
            )
        }

        // Verify URI accessibility off the main thread before preparing ExoPlayer
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val (accessible, subtitleAccessible) = withContext(Dispatchers.IO) {
                val mediaOk = storagePublisher.isUriAccessible(item.mediaUri)
                val subOk = mediaOk && !item.subtitleUri.isNullOrBlank() &&
                    storagePublisher.isUriAccessible(item.subtitleUri)
                mediaOk to subOk
            }

            // Ensure user did not skip to another item while checking accessibility
            if (_uiState.value.currentIndex != index) return@launch

            if (!accessible) {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "This video file is no longer accessible.",
                        errorDetail = "It may have been moved, renamed, or deleted outside Shrey."
                    )
                }
                return@launch
            }

            val mediaItem = buildMediaItem(item, includeSubtitle = subtitleAccessible)
            exoPlayer.setMediaItem(mediaItem, startPositionMs)
            exoPlayer.playbackParameters = PlaybackParameters(_uiState.value.playbackSpeed)
            exoPlayer.prepare()
            val shouldStartNow = playWhenReady && isHostResumed
            if (playWhenReady && !isHostResumed) {
                wasPlayingBeforeBackground = true
            }
            exoPlayer.playWhenReady = shouldStartNow
            syncPlayerState()
            probeFileMetadataAsync(item)
        }
    }

    private fun buildMediaItem(item: VideoQueueItem, includeSubtitle: Boolean): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(item.id)
            .setUri(Uri.parse(item.mediaUri))

        item.mimeType?.takeIf { it.isNotBlank() }?.let { builder.setMimeType(it) }

        val subUri = if (includeSubtitle) item.subtitleUri?.takeIf { it.isNotBlank() } else null
        if (subUri != null) {
            val subMime = resolveSubtitleMimeType(item.subtitleFormat, subUri)
            if (subMime != null) {
                val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUri))
                    .setMimeType(subMime)
                    .setLanguage(item.subtitleLanguage)
                    .setLabel(item.subtitleLanguage?.uppercase(Locale.US) ?: "Downloaded Subtitles")
                    .setSelectionFlags(0)
                    .build()
                builder.setSubtitleConfigurations(listOf(subConfig))
            }
        }
        return builder.build()
    }

    private fun resolveSubtitleMimeType(format: String?, uri: String): String? {
        val ext = (format ?: uri.substringAfterLast('.', "")).lowercase(Locale.US).trim().trimStart('.')
        return when (ext) {
            "vtt" -> MimeTypes.TEXT_VTT
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml", "xml" -> MimeTypes.APPLICATION_TTML
            else -> null
        }
    }

    private fun syncPlayerState() {
        val state = exoPlayer.playbackState
        val duration = resolveDurationMs()
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val buffered = exoPlayer.bufferedPosition.coerceAtLeast(0L)

        _uiState.update { current ->
            current.copy(
                isPlaying = exoPlayer.isPlaying,
                isBuffering = state == Player.STATE_BUFFERING,
                isEnded = state == Player.STATE_ENDED,
                positionMs = if (duration > 0L) position.coerceAtMost(duration) else position,
                durationMs = duration,
                bufferedPositionMs = if (duration > 0L) buffered.coerceAtMost(duration) else buffered
            )
        }
    }

    private fun resolveDurationMs(): Long {
        val raw = exoPlayer.duration
        return if (raw != C.TIME_UNSET && raw > 0L) raw else 0L
    }

    private fun updatePositionTicker(isPlaying: Boolean) {
        positionTickerJob?.cancel()
        if (!isPlaying && exoPlayer.playbackState != Player.STATE_BUFFERING) {
            return
        }
        positionTickerJob = viewModelScope.launch {
            while (isActive) {
                val duration = resolveDurationMs()
                val position = exoPlayer.currentPosition.coerceAtLeast(0L)
                val buffered = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                _uiState.update { current ->
                    current.copy(
                        positionMs = if (duration > 0L) position.coerceAtMost(duration) else position,
                        durationMs = if (duration > 0L) duration else current.durationMs,
                        bufferedPositionMs = if (duration > 0L) buffered.coerceAtMost(duration) else buffered
                    )
                }
                delay(if (exoPlayer.isPlaying) POSITION_POLL_PLAYING_MS else POSITION_POLL_PAUSED_MS)
            }
        }
    }

    private fun updateTrackOptions(tracks: Tracks) {
        val audioList = mutableListOf<VideoTrackOption>()
        val subtitleList = mutableListOf<VideoTrackOption>()

        tracks.groups.forEachIndexed { groupIndex, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (trackIndex in 0 until group.length) {
                        if (!group.isTrackSupported(trackIndex)) continue
                        val format = group.getTrackFormat(trackIndex)
                        audioList += VideoTrackOption(
                            id = "audio_${groupIndex}_$trackIndex",
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            label = formatAudioTrackLabel(format, audioList.size + 1),
                            language = format.language,
                            isSelected = group.isTrackSelected(trackIndex)
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (trackIndex in 0 until group.length) {
                        if (!group.isTrackSupported(trackIndex)) continue
                        val format = group.getTrackFormat(trackIndex)
                        subtitleList += VideoTrackOption(
                            id = "sub_${groupIndex}_$trackIndex",
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            label = formatSubtitleTrackLabel(format, subtitleList.size + 1),
                            language = format.language,
                            isSelected = group.isTrackSelected(trackIndex)
                        )
                    }
                }
            }
        }

        val textDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) ||
            subtitleList.none { it.isSelected }

        _uiState.update {
            it.copy(
                audioTracks = audioList,
                subtitleTracks = subtitleList,
                subtitlesDisabled = textDisabled
            )
        }
    }

    private fun probeFileMetadataAsync(item: VideoQueueItem) {
        detailsProbeJob?.cancel()
        detailsProbeJob = viewModelScope.launch {
            val cached = fileMetadataCache[item.mediaUri]
            val meta = cached ?: withContext(Dispatchers.IO) {
                queryContentMetadata(item.mediaUri)
            }.also { probed ->
                fileMetadataCache[item.mediaUri] = probed
            }
            if (_uiState.value.currentItem?.id == item.id) {
                refreshVideoDetails(meta)
            }
        }
    }

    private fun queryContentMetadata(uriString: String): ProbedFileMeta {
        return runCatching {
            val uri = Uri.parse(uriString)
            var displayName: String? = null
            var sizeBytes: Long? = null
            var dateMillis: Long? = null

            val projection = arrayOf(
                OpenableColumns.DISPLAY_NAME,
                OpenableColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.DATE_MODIFIED
            )
            appContext.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        val s = cursor.getLong(sizeIdx)
                        if (s > 0L) sizeBytes = s
                    }
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val addIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                    val rawDateSec = when {
                        modIdx >= 0 && !cursor.isNull(modIdx) -> cursor.getLong(modIdx)
                        addIdx >= 0 && !cursor.isNull(addIdx) -> cursor.getLong(addIdx)
                        else -> 0L
                    }
                    if (rawDateSec > 0L) {
                        dateMillis = if (rawDateSec > 10_000_000_000L) rawDateSec else rawDateSec * 1000L
                    }
                }
            }

            if (sizeBytes == null) {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }

            ProbedFileMeta(
                fileName = displayName,
                fileSizeBytes = sizeBytes,
                savedAtMillis = dateMillis
            )
        }.getOrElse { ProbedFileMeta(null, null, null) }
    }

    private fun buildBasicDetails(item: VideoQueueItem): VideoDetailsInfo {
        return VideoDetailsInfo(
            title = item.title,
            fileName = item.title,
            fileSizeBytes = item.fileSizeBytes,
            containerFormat = formatContainerLabel(item.container, item.mimeType),
            savedAtMillis = item.savedAtMillis
        )
    }

    private fun refreshVideoDetails(probedOverride: ProbedFileMeta? = null) {
        val item = _uiState.value.currentItem ?: return
        val probed = probedOverride ?: fileMetadataCache[item.mediaUri]
        val vFormat = exoPlayer.videoFormat
        val aFormat = exoPlayer.audioFormat
        val durationMs = resolveDurationMs()
        val width = vFormat?.width?.takeIf { it > 0 } ?: _uiState.value.videoWidth
        val height = vFormat?.height?.takeIf { it > 0 } ?: _uiState.value.videoHeight
        val fileSize = probed?.fileSizeBytes ?: item.fileSizeBytes

        val resolutionText = if (width > 0 && height > 0) {
            val tier = minOf(width, height)
            val badge = when {
                tier >= 4320 -> " (8K UHD)"
                tier >= 2160 -> " (4K UHD)"
                tier >= 1440 -> " (2K QHD)"
                tier >= 1080 -> " (Full HD)"
                tier >= 720 -> " (HD)"
                else -> ""
            }
            "${width} × ${height}$badge"
        } else {
            item.qualityLabel
        }

        val fps = vFormat?.frameRate?.takeIf { it > 0f }
        val colorTransfer = vFormat?.colorInfo?.colorTransfer
        val isHdr = colorTransfer == C.COLOR_TRANSFER_ST2084 || colorTransfer == C.COLOR_TRANSFER_HLG
        val colorInfoText = when (colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
            C.COLOR_TRANSFER_HLG -> "HDR (HLG)"
            C.COLOR_TRANSFER_SDR -> "SDR"
            else -> null
        }

        val reportedBitrate = listOfNotNull(
            vFormat?.bitrate?.takeIf { it > 0 }?.toLong(),
            aFormat?.bitrate?.takeIf { it > 0 }?.toLong()
        ).sum().takeIf { it > 0L }

        val computedBitrate = if (reportedBitrate != null) {
            reportedBitrate
        } else if (fileSize != null && fileSize > 0L && durationMs > 1000L) {
            (fileSize * 8L * 1000L) / durationMs
        } else {
            null
        }

        val details = VideoDetailsInfo(
            title = item.title,
            fileName = probed?.fileName ?: item.title,
            resolution = resolutionText,
            frameRateFps = fps,
            colorInfo = colorInfoText,
            durationMs = durationMs,
            fileSizeBytes = fileSize,
            containerFormat = formatContainerLabel(item.container, item.mimeType),
            videoCodec = vFormat?.let { formatVideoCodecLabel(it) },
            audioCodec = aFormat?.let { formatAudioCodecLabel(it) },
            bitrateBps = computedBitrate,
            savedAtMillis = item.savedAtMillis ?: probed?.savedAtMillis
        )
        _uiState.update { it.copy(isHdrVideo = isHdr, details = details) }
    }

    private fun classifyPlaybackError(error: PlaybackException): Pair<String, String> {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                "This video file could not be opened." to
                    "It may have been moved, deleted, or storage access was revoked."

            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                "This video codec or 4K profile isn't supported on this device." to
                    "Try opening the video in an external player from the menu below."

            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "Hardware video decoder encountered an error." to
                    "Tap Retry to re-initialize decoding, or open in an external player."

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                "This video container format couldn't be parsed." to
                    "The file may be incomplete or encoded in an unsupported container."

            else ->
                "Unable to play this video." to
                    (error.cause?.localizedMessage?.take(160) ?: "Error code: ${error.errorCodeName}")
        }
    }

    private fun formatContainerLabel(container: String?, mimeType: String?): String? {
        val ext = container?.trim()?.trimStart('.')?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }
        if (ext != null) return ext
        return when (mimeType?.lowercase(Locale.US)) {
            "video/mp4" -> "MP4"
            "video/x-matroska" -> "MKV"
            "video/webm" -> "WebM"
            "video/quicktime" -> "MOV"
            "video/3gpp" -> "3GP"
            else -> mimeType?.substringAfter('/')?.uppercase(Locale.US)
        }
    }

    private fun formatVideoCodecLabel(format: Format): String {
        val mime = format.sampleMimeType.orEmpty().lowercase(Locale.US)
        val rawCodecs = format.codecs?.takeIf { it.isNotBlank() }
        val friendly = when {
            "hevc" in mime || "h265" in mime -> "H.265 / HEVC"
            "av01" in mime || "av1" in mime -> "AV1"
            "vp9" in mime -> "VP9"
            "vp8" in mime -> "VP8"
            "avc" in mime || "h264" in mime -> "H.264 / AVC"
            "dolby-vision" in mime -> "Dolby Vision"
            "mp4v" in mime -> "MPEG-4"
            else -> mime.substringAfter('/').uppercase(Locale.US).ifBlank { "Video" }
        }
        return if (rawCodecs != null && !friendly.contains(rawCodecs, ignoreCase = true)) {
            "$friendly ($rawCodecs)"
        } else {
            friendly
        }
    }

    private fun formatAudioCodecLabel(format: Format): String {
        val mime = format.sampleMimeType.orEmpty().lowercase(Locale.US)
        val codec = when {
            "mp4a" in mime || "aac" in mime -> "AAC"
            "opus" in mime -> "Opus"
            "vorbis" in mime -> "Vorbis"
            "mpeg" in mime -> "MP3"
            "flac" in mime -> "FLAC"
            "ac3" in mime -> "Dolby Digital (AC-3)"
            "eac3" in mime -> "Dolby Digital Plus (E-AC-3)"
            else -> mime.substringAfter('/').uppercase(Locale.US).ifBlank { "Audio" }
        }
        val channels = when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> format.channelCount.takeIf { it > 0 }?.let { "${it} ch" }
        }
        val rate = format.sampleRate.takeIf { it > 0 }?.let {
            String.format(Locale.US, "%.1f kHz", it / 1000f)
        }
        return listOfNotNull(codec, channels, rate).joinToString(" · ")
    }

    private fun formatAudioTrackLabel(format: Format, fallbackNumber: Int): String {
        val lang = formatLanguageName(format.language)
        val label = format.label?.takeIf { it.isNotBlank() }
        val primary = label ?: lang ?: "Audio Track $fallbackNumber"
        val channels = when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        }
        return listOfNotNull(primary, channels).joinToString(" · ")
    }

    private fun formatSubtitleTrackLabel(format: Format, fallbackNumber: Int): String {
        val label = format.label?.takeIf { it.isNotBlank() }
        val lang = formatLanguageName(format.language)
        return when {
            label != null && lang != null && !label.contains(lang, ignoreCase = true) -> "$lang ($label)"
            label != null -> label
            lang != null -> lang
            else -> "Subtitle Track $fallbackNumber"
        }
    }

    private fun formatLanguageName(code: String?): String? {
        val clean = code?.trim()?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            ?: return null
        val locale = Locale.forLanguageTag(clean)
        return locale.getDisplayLanguage(Locale.getDefault())
            .takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.titlecase(Locale.getDefault()) }
            ?: clean.uppercase(Locale.US)
    }

    override fun onCleared() {
        loadJob?.cancel()
        positionTickerJob?.cancel()
        detailsProbeJob?.cancel()
        exoPlayer.removeListener(playerListener)
        attachedSurfaceView?.let { exoPlayer.clearVideoSurfaceView(it) }
        attachedSurfaceView = null
        attachedTextureView?.let { exoPlayer.clearVideoTextureView(it) }
        attachedTextureView = null
        exoPlayer.release()
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val storagePublisher: MediaStoragePublisher
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VideoPlayerViewModel(application, storagePublisher) as T
        }
    }
}
