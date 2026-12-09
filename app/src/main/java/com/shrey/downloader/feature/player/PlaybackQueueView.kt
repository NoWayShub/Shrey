package com.shrey.downloader.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.player.AudioRepeatMode
import com.shrey.downloader.core.player.AudioTrack

/**
 * Translucent Apple Music-inspired "Playing Next" queue panel rendered directly over the shared
 * moving blurred-artwork backdrop. Houses Shuffle, Repeat, Clear/Stop, track jumping, and removal.
 */
@Composable
fun PlaybackQueueView(
    queue: List<AudioTrack>,
    currentIndex: Int,
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: AudioRepeatMode,
    ambientColors: PlayerAmbientColors,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Playing Next",
                    style = TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.25).sp
                    ),
                    color = Color.White
                )
                Text(
                    text = "${queue.size} track${if (queue.size == 1) "" else "s"} in queue",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.62f)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QueueControlChip(
                    active = shuffleEnabled,
                    contentDescription = if (shuffleEnabled) "Disable shuffle" else "Enable shuffle",
                    icon = Icons.Rounded.Shuffle,
                    onClick = {
                        haptics.tap()
                        onToggleShuffle()
                    },
                    modifier = Modifier.testTag("queue_shuffle_button")
                )
                QueueControlChip(
                    active = repeatMode != AudioRepeatMode.OFF,
                    contentDescription = repeatMode.label,
                    icon = if (repeatMode == AudioRepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    },
                    onClick = {
                        haptics.tap()
                        onToggleRepeat()
                    },
                    modifier = Modifier.testTag("queue_repeat_button")
                )
                if (queue.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            haptics.tap()
                            onClearQueue()
                        },
                        modifier = Modifier.testTag("queue_clear_button")
                    ) {
                        Text(
                            text = "Clear",
                            color = Color.White.copy(alpha = 0.78f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (queue.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.48f),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Queue is empty",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 2.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("playback_queue_list")
            ) {
                itemsIndexed(
                    items = queue,
                    key = { idx, item -> "${idx}_${item.id}" }
                ) { index, item ->
                    val isCurrent = index == currentIndex
                    val surfaceColor = if (isCurrent) {
                        Color.White.copy(alpha = 0.16f)
                    } else {
                        Color.White.copy(alpha = 0.07f)
                    }
                    val borderColor = if (isCurrent) {
                        ambientColors.accentTint.copy(alpha = 0.34f)
                    } else {
                        Color.White.copy(alpha = 0.08f)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = surfaceColor,
                        border = BorderStroke(0.75.dp, borderColor),
                        onClick = {
                            haptics.tap()
                            onPlayIndex(index)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("queue_item_$index")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val thumbRequest = rememberSizedImageRequest(
                                url = item.artworkUri,
                                widthDp = 46.dp,
                                heightDp = 46.dp
                            )
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbRequest != null) {
                                    AsyncImage(
                                        model = thumbRequest,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = TextStyle(
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 14.5.sp,
                                        lineHeight = 19.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildList {
                                        add(item.artist?.takeIf { it.isNotBlank() } ?: "Shrey Audio")
                                        if (item.hasOfflineLyrics) add("Lyrics")
                                    }.joinToString(" · "),
                                    style = TextStyle(
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 12.5.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = Color.White.copy(alpha = 0.64f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = if (isPlaying) "Playing" else "Current track",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp)
                                        .size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    onRemoveIndex(index)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("queue_remove_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove ${item.title} from queue",
                                    tint = Color.White.copy(alpha = 0.62f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueControlChip(
    active: Boolean,
    contentDescription: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) Color.White else Color.White.copy(alpha = 0.14f),
        border = BorderStroke(
            width = 0.75.dp,
            color = if (active) Color.White else Color.White.copy(alpha = 0.18f)
        ),
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) Color(0xFF141C28) else Color.White.copy(alpha = 0.88f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
