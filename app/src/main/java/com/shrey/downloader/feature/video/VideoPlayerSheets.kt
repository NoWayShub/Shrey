package com.shrey.downloader.feature.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrey.downloader.core.design.ShreyDisplayFamily
import com.shrey.downloader.core.design.ShreyGlassSheetPanel
import com.shrey.downloader.core.design.ShreyGlassSurfaceRole
import com.shrey.downloader.core.design.ShreyMonoFamily
import com.shrey.downloader.core.design.ShreyRefractiveGlassSurface
import com.shrey.downloader.core.design.ShreySansFamily
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.core.video.VideoDetailsInfo
import com.shrey.downloader.core.video.VideoTrackOption
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class VideoPlayerPanel {
    SPEED,
    TRACKS,
    DETAILS
}

/**
 * Floating Shrey Liquid Glass overlay container built directly on canonical [ShreyGlassSheetPanel].
 * Preserves full video visibility behind the sheet without aggressive black dimming.
 */
@Composable
fun VideoGlassModalContainer(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    ShreyGlassSheetPanel(
        title = title,
        onDismiss = onDismiss,
        modifier = modifier
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoSpeedPanel(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberShreyHaptics()

    VideoGlassModalContainer(
        title = "Playback Speed",
        onDismiss = onDismiss
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VideoPlayerViewModel.PLAYBACK_SPEEDS.forEach { speed ->
                val selected = abs(currentSpeed - speed) < 0.01f
                val chipShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(chipShape)
                        .background(
                            if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f)
                        )
                        .border(
                            width = if (selected) 1.dp else 0.7.dp,
                            color = if (selected) Color.White.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.14f),
                            shape = chipShape
                        )
                        .clickable {
                            haptics.tap()
                            onSelectSpeed(speed)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("video_speed_option_${speed}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (abs(speed - 1f) < 0.01f) "1× Normal" else formatSpeedLabel(speed),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = ShreySansFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun VideoTracksPanel(
    audioTracks: List<VideoTrackOption>,
    subtitleTracks: List<VideoTrackOption>,
    subtitlesDisabled: Boolean,
    onSelectAudio: (VideoTrackOption) -> Unit,
    onSelectSubtitle: (VideoTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberShreyHaptics()

    VideoGlassModalContainer(
        title = "Audio & Subtitles",
        onDismiss = onDismiss
    ) {
        // Audio Section
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "AUDIO TRACK",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = ShreySansFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                ),
                color = Color.White.copy(alpha = 0.66f)
            )
        }
        Spacer(Modifier.height(8.dp))

        if (audioTracks.isEmpty()) {
            Text(
                text = "No selectable audio tracks detected.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = ShreySansFamily,
                    lineHeight = 20.sp
                ),
                color = Color.White.copy(alpha = 0.64f),
                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                audioTracks.forEach { track ->
                    TrackOptionRow(
                        label = track.label,
                        selected = track.isSelected,
                        onClick = {
                            haptics.tap()
                            onSelectAudio(track)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.11f))
        Spacer(Modifier.height(14.dp))

        // Subtitles Section
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Subtitles,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "SUBTITLES",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = ShreySansFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                ),
                color = Color.White.copy(alpha = 0.66f)
            )
        }
        Spacer(Modifier.height(8.dp))

        if (subtitleTracks.isEmpty()) {
            Text(
                text = "No embedded or sidecar subtitles available for this video.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = ShreySansFamily,
                    lineHeight = 20.sp
                ),
                color = Color.White.copy(alpha = 0.64f),
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
            )
        } else {
            Column(
                modifier = Modifier.padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TrackOptionRow(
                    label = "Off",
                    selected = subtitlesDisabled,
                    onClick = {
                        haptics.tap()
                        onSelectSubtitle(null)
                    }
                )
                subtitleTracks.forEach { track ->
                    TrackOptionRow(
                        label = track.label,
                        selected = !subtitlesDisabled && track.isSelected,
                        onClick = {
                            haptics.tap()
                            onSelectSubtitle(track)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val rowShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(rowShape)
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .border(
                width = if (selected) 0.9.dp else 0.6.dp,
                color = if (selected) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.10f),
                shape = rowShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = ShreySansFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun VideoDetailsPanel(
    details: VideoDetailsInfo,
    onDismiss: () -> Unit
) {
    val formattedDate = remember(details.savedAtMillis) {
        details.savedAtMillis?.takeIf { it > 0L }?.let { millis ->
            runCatching {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
                    .format(Date(millis))
            }.getOrNull()
        }
    }

    val resolutionWithFps = remember(details.resolution, details.frameRateFps, details.colorInfo) {
        buildList {
            details.resolution?.takeIf { it.isNotBlank() }?.let { add(it) }
            details.frameRateFps?.takeIf { it > 0f }?.let { add(Formatters.formatFps(it.toDouble()) ?: "${it.toInt()} fps") }
            details.colorInfo?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.joinToString(" · ").takeIf { it.isNotBlank() }
    }

    val bitrateLabel = remember(details.bitrateBps) {
        details.bitrateBps?.takeIf { it > 0L }?.let { bps ->
            Formatters.formatBitrate(bps.toDouble() / 1000.0)
        }
    }

    val rows = buildList {
        add("Title" to details.title)
        details.fileName?.takeIf { it.isNotBlank() && it != details.title }?.let {
            add("File" to it)
        }
        resolutionWithFps?.let { add("Resolution" to it) }
        if (details.durationMs > 0L) {
            add("Duration" to formatVideoTimestamp(details.durationMs))
        }
        details.fileSizeBytes?.takeIf { it > 0L }?.let {
            add("File Size" to Formatters.formatBytes(it))
        }
        details.containerFormat?.takeIf { it.isNotBlank() }?.let {
            add("Format" to it)
        }
        details.videoCodec?.takeIf { it.isNotBlank() }?.let {
            add("Video Codec" to it)
        }
        details.audioCodec?.takeIf { it.isNotBlank() }?.let {
            add("Audio Codec" to it)
        }
        bitrateLabel?.let { add("Bitrate" to it) }
        formattedDate?.let { add("Saved" to it) }
    }

    VideoGlassModalContainer(
        title = "Video Details",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { index, (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = ShreySansFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White.copy(alpha = 0.62f),
                        modifier = Modifier.widthIn(min = 86.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = if (label in setOf("Duration", "File Size", "Bitrate")) {
                                ShreyMonoFamily
                            } else {
                                ShreySansFamily
                            },
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color.White.copy(alpha = 0.94f),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (index < rows.lastIndex) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                }
            }
        }
    }
}

@Composable
fun VideoErrorOverlay(
    message: String,
    detail: String?,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    val cardShape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.16f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.widthIn(min = 280.dp, max = 420.dp)
        ) {
            ShreyRefractiveGlassSurface(
                role = ShreyGlassSurfaceRole.PANEL,
                shape = cardShape,
                cornerRadius = 24.dp,
                elevation = 16.dp,
                shadowColor = Color(0x99000000),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFF07379),
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = ShreyDisplayFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = ShreySansFamily),
                            color = Color.White.copy(alpha = 0.74f),
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.22f))
                                .border(0.9.dp, Color.White.copy(alpha = 0.44f), RoundedCornerShape(14.dp))
                                .clickable {
                                    haptics.tap()
                                    onRetry()
                                }
                                .padding(vertical = 11.dp)
                                .testTag("video_error_retry"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Retry",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                .clickable {
                                    haptics.tap()
                                    onOpenExternal()
                                }
                                .padding(vertical = 11.dp)
                                .testTag("video_error_external"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "External",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Text(
                        text = "Close Player",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.70f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptics.tap()
                                onClose()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("video_error_close")
                    )
                }
            }
        }
    }
}
