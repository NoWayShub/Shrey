package com.shrey.downloader.core.video

import androidx.compose.runtime.Immutable
import com.shrey.downloader.domain.model.BatchItem
import com.shrey.downloader.domain.model.DownloadItem
import kotlinx.serialization.Serializable

@Serializable
@Immutable
data class VideoQueueItem(
    val id: String,
    val title: String,
    val mediaUri: String,
    val mimeType: String? = null,
    val container: String? = null,
    val fileSizeBytes: Long? = null,
    val qualityLabel: String? = null,
    val savedAtMillis: Long? = null,
    val subtitleUri: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleFormat: String? = null
)

enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill");

    fun next(): VideoAspectMode = when (this) {
        FIT -> FILL
        FILL -> FIT
    }
}

@Immutable
data class VideoTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val isSelected: Boolean
)

@Immutable
data class VideoDetailsInfo(
    val title: String,
    val fileName: String? = null,
    val resolution: String? = null,
    val frameRateFps: Float? = null,
    val colorInfo: String? = null,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long? = null,
    val containerFormat: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val bitrateBps: Long? = null,
    val savedAtMillis: Long? = null
)

@Immutable
data class VideoPlaybackUiState(
    val queue: List<VideoQueueItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isEnded: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val pixelWidthHeightRatio: Float = 1f,
    val isHdrVideo: Boolean = false,
    val hasRenderedFirstFrame: Boolean = false,
    val playbackSpeed: Float = 1f,
    val aspectMode: VideoAspectMode = VideoAspectMode.FIT,
    val isLocked: Boolean = false,
    val showRemainingTime: Boolean = false,
    val audioTracks: List<VideoTrackOption> = emptyList(),
    val subtitleTracks: List<VideoTrackOption> = emptyList(),
    val subtitlesDisabled: Boolean = true,
    val activeCues: List<String> = emptyList(),
    val details: VideoDetailsInfo? = null,
    val errorMessage: String? = null,
    val errorDetail: String? = null
) {
    val currentItem: VideoQueueItem?
        get() = queue.getOrNull(currentIndex)

    val hasNext: Boolean
        get() = currentIndex in 0 until (queue.size - 1)

    val hasPrevious: Boolean
        get() = currentIndex > 0

    val hasVideoSize: Boolean
        get() = videoWidth > 0 && videoHeight > 0

    val videoAspectRatio: Float
        get() = if (videoWidth > 0 && videoHeight > 0) {
            ((videoWidth.toFloat() * pixelWidthHeightRatio.coerceAtLeast(0.1f)) / videoHeight.toFloat())
                .coerceIn(0.25f, 4.0f)
        } else {
            16f / 9f
        }
}

data class VideoPlaybackSession(
    val sessionId: Long,
    val items: List<VideoQueueItem>,
    val startIndex: Int
)

/**
 * Lightweight in-process session handoff so large Library/Downloads video queues never risk
 * Binder [android.os.TransactionTooLargeException] when launching the fullscreen video player.
 * The active item is also serialized into Intent extras as a process-death fallback.
 */
object VideoPlaybackSessionStore {
    private val lock = Any()
    private var nextSessionId = 1L
    private var latestSession: VideoPlaybackSession? = null

    fun createSession(items: List<VideoQueueItem>, startIndex: Int): Long {
        synchronized(lock) {
            val id = nextSessionId++
            val safeIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            latestSession = VideoPlaybackSession(
                sessionId = id,
                items = items,
                startIndex = safeIndex
            )
            return id
        }
    }

    fun getSession(sessionId: Long): VideoPlaybackSession? {
        synchronized(lock) {
            return latestSession?.takeIf { it.sessionId == sessionId }
        }
    }
}

fun DownloadItem.toVideoQueueItem(): VideoQueueItem? {
    val uri = destinationUri?.takeIf { it.isNotBlank() } ?: return null
    if (!isVideoMedia) return null
    val displayTitle = (outputDisplayName ?: title)
        .trim()
        .ifBlank { "Untitled Video" }
    return VideoQueueItem(
        id = id,
        title = displayTitle,
        mediaUri = uri,
        mimeType = mimeType,
        container = outputContainer.takeIf { it.isNotBlank() },
        fileSizeBytes = totalBytes?.takeIf { it > 0L },
        qualityLabel = qualityLabel.takeIf { it.isNotBlank() },
        savedAtMillis = completedAt ?: createdAt,
        subtitleUri = subtitleUri?.takeIf { it.isNotBlank() },
        subtitleLanguage = subtitleLanguage?.takeIf { it.isNotBlank() },
        subtitleFormat = subtitleFormat?.takeIf { it.isNotBlank() }
    )
}

fun BatchItem.isVideoBatchItem(): Boolean {
    if (mimeType?.startsWith("video/", ignoreCase = true) == true) return true
    if (mimeType?.startsWith("audio/", ignoreCase = true) == true) return false
    if (mimeType?.startsWith("image/", ignoreCase = true) == true) return false
    val candidate = (outputDisplayName ?: title).lowercase()
    return candidate.endsWith(".mp4") ||
        candidate.endsWith(".mkv") ||
        candidate.endsWith(".webm") ||
        candidate.endsWith(".m4v") ||
        candidate.endsWith(".mov") ||
        candidate.endsWith(".3gp")
}

fun BatchItem.toVideoQueueItem(): VideoQueueItem? {
    val uri = destinationUri?.takeIf { it.isNotBlank() } ?: return null
    if (!isVideoBatchItem()) return null
    val displayTitle = (outputDisplayName ?: title)
        .trim()
        .ifBlank { "Untitled Video" }
    val ext = displayTitle.substringAfterLast('.', "").takeIf { it.length in 2..5 }
    return VideoQueueItem(
        id = downloadId ?: itemId,
        title = displayTitle,
        mediaUri = uri,
        mimeType = mimeType,
        container = ext,
        fileSizeBytes = totalBytes?.takeIf { it > 0L },
        qualityLabel = null,
        savedAtMillis = updatedAt.takeIf { it > 0L }
    )
}
