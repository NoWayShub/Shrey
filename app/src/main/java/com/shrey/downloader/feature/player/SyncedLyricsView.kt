package com.shrey.downloader.feature.player

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.player.AudioPlaybackState
import com.shrey.downloader.core.player.LyricsUiState
import com.shrey.downloader.core.player.lyrics.LyricLine
import com.shrey.downloader.core.player.lyrics.LyricWord
import com.shrey.downloader.core.player.lyrics.LyricsSyncMode
import com.shrey.downloader.core.player.lyrics.SyncedLyrics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private val LyricsScrollEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private val AppleLyricTextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 31.sp,
    lineHeight = 40.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = (-0.6).sp
)

private val StaticLyricTextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 24.sp,
    lineHeight = 34.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.35).sp
)

@Immutable
private data class WordCharSpan(
    val startChar: Int,
    val endChar: Int,
    val startTimeMs: Long,
    val endTimeMs: Long
)

@Immutable
private data class PreparedWordVisual(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMs: Float,
    val rects: List<Rect>
)

/**
 * Apple Music-inspired 60+ FPS synchronized lyrics experience shared over the living
 * blurred-artwork backdrop.
 *
 * Key engineering improvements:
 * 1. **Zero dark scrim rectangles & zero offscreen FBOs**: Each row computes a smoothstep
 *    viewport-edge alpha attenuation inside its existing `graphicsLayer` pass, dissolving lines
 *    naturally into the live moving artwork backdrop with zero hard edges or black boxes.
 * 2. **Zero 80 ms list recompositions**: Collects only discrete `activeLineIndex` (`distinctUntilChanged`).
 * 3. **Zero subcomposition / height jumps**: Every row—active or inactive, word-timed or
 *    line-timed—uses the exact same single `Text` layout. Genuine word-by-word highlighting draws
 *    left-to-right clipped sweeps straight from the cached `TextLayoutResult` inside `drawWithContent`
 *    (0 recompositions, 0 `FlowRow` teardown, 0 text re-shaping).
 * 4. **Silky cancelled-on-supersede auto-scrolling**: Uses a single cancellable `Job` and
 *    `animateScrollBy` with cubic ease-out when the target line is visible, preventing scroll
 *    hitches or missed cues during rapid choruses and manual drags.
 */
@Composable
fun SyncedLyricsView(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    lyricsState: LyricsUiState,
    trackId: String?,
    ambientColors: PlayerAmbientColors,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()

    when (lyricsState) {
        LyricsUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Loading lyrics…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.70f)
                    )
                }
            }
        }

        LyricsUiState.None, LyricsUiState.Unavailable -> {
            UnavailableLyricsState(modifier = modifier)
        }

        is LyricsUiState.Available -> {
            val lyrics = lyricsState.lyrics
            val isWordMode = lyrics.syncMode == LyricsSyncMode.WORD
            val isStaticMode = lyrics.syncMode == LyricsSyncMode.STATIC
            val showSubtleNote = remember(lyrics) { hasSubtleLyricsNote(lyrics) }
            val noteOffset = if (showSubtleNote) 1 else 0

            // Discrete active-line index only: LazyColumn never recomposes on 80 ms ticks
            val initialActiveLine = remember(trackId, lyrics, isStaticMode) {
                if (isStaticMode) -1 else lyrics.findActiveLineIndex(playbackStateFlow.value.positionMs)
            }
            val activeLineIndex by remember(playbackStateFlow, lyrics, isStaticMode) {
                playbackStateFlow
                    .map { s -> if (isStaticMode) -1 else lyrics.findActiveLineIndex(s.positionMs) }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = initialActiveLine)

            val listState = rememberLazyListState()
            var viewportHeightPx by remember { mutableIntStateOf(0) }
            var userIsBrowsing by remember(trackId) { mutableStateOf(false) }
            var autoScrollJob by remember(trackId) { mutableStateOf<Job?>(null) }

            // Cancel auto-scroll immediately whenever the user grabs the lyrics list
            LaunchedEffect(listState, trackId) {
                listState.interactionSource.interactions.collect { interaction ->
                    if (interaction is DragInteraction.Start) {
                        autoScrollJob?.cancel()
                        userIsBrowsing = true
                    }
                }
            }

            // Gently resume auto-scroll 4.5s after user finishes manually browsing
            LaunchedEffect(userIsBrowsing, listState.isScrollInProgress, trackId) {
                if (userIsBrowsing && !listState.isScrollInProgress) {
                    delay(4_500L)
                    userIsBrowsing = false
                }
            }

            // Silky auto-scroll with explicit job cancellation on every cue change
            LaunchedEffect(activeLineIndex, userIsBrowsing, trackId, viewportHeightPx) {
                if (isStaticMode || activeLineIndex < 0 || userIsBrowsing || viewportHeightPx <= 0) {
                    return@LaunchedEffect
                }
                val targetListIndex = activeLineIndex + noteOffset
                val focalY = (viewportHeightPx * 0.25f).toInt()
                autoScrollJob?.cancel()
                autoScrollJob = coroutineScope.launch {
                    val visibleItem = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == targetListIndex }
                    if (visibleItem != null) {
                        val deltaPx = (visibleItem.offset - focalY).toFloat()
                        if (abs(deltaPx) > 2f) {
                            if (reducedMotion) {
                                listState.scrollBy(deltaPx)
                            } else {
                                listState.animateScrollBy(
                                    value = deltaPx,
                                    animationSpec = tween(
                                        durationMillis = 520,
                                        easing = LyricsScrollEasing
                                    )
                                )
                            }
                        }
                    } else {
                        if (reducedMotion) {
                            listState.scrollToItem(index = targetListIndex, scrollOffset = -focalY)
                        } else {
                            listState.animateScrollToItem(index = targetListIndex, scrollOffset = -focalY)
                        }
                    }
                }
            }

            Box(
                modifier = modifier
                    .fillMaxSize()
                    .onSizeChanged { size -> viewportHeightPx = size.height }
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = 56.dp,
                        bottom = 260.dp,
                        start = 28.dp,
                        end = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (isStaticMode) 18.dp else 26.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("synced_lyrics_list")
                ) {
                    if (showSubtleNote) {
                        item(key = "lyrics_subtle_note") {
                            SubtleLyricsNoteRow(
                                lyrics = lyrics,
                                listState = listState,
                                listIndex = 0
                            )
                        }
                    }

                    itemsIndexed(
                        items = lyrics.lines,
                        key = { idx, line -> "${trackId.orEmpty()}_${idx}_${line.startTimeMs}" }
                    ) { index, line ->
                        val listIndex = index + noteOffset
                        if (isStaticMode) {
                            StaticLyricRow(
                                line = line,
                                index = index,
                                listState = listState,
                                listIndex = listIndex
                            )
                        } else {
                            val isActive = index == activeLineIndex
                            val isPast = activeLineIndex >= 0 && index < activeLineIndex
                            val isNextUp = activeLineIndex >= 0 && index == activeLineIndex + 1

                            SynchronizedLyricRow(
                                line = line,
                                index = index,
                                listState = listState,
                                listIndex = listIndex,
                                isActive = isActive,
                                isPast = isPast,
                                isNextUp = isNextUp,
                                useWordKaraoke = isActive && isWordMode && line.hasWordTimings,
                                playbackStateFlow = playbackStateFlow,
                                reducedMotion = reducedMotion,
                                onTapSeek = {
                                    haptics.tap()
                                    autoScrollJob?.cancel()
                                    userIsBrowsing = false
                                    onSeekTo(line.startTimeMs)
                                }
                            )
                        }
                    }
                }

                // Translucent frosted re-sync capsule shown only while manually browsing away
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isStaticMode && userIsBrowsing && activeLineIndex >= 0,
                    enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(180)) + scaleIn(initialScale = 0.92f),
                    exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(150)) + scaleOut(targetScale = 0.94f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color.White.copy(alpha = 0.18f),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.24f)),
                        onClick = {
                            haptics.tap()
                            userIsBrowsing = false
                            autoScrollJob?.cancel()
                            autoScrollJob = coroutineScope.launch {
                                val focalY = if (viewportHeightPx > 0) {
                                    (viewportHeightPx * 0.25f).toInt()
                                } else {
                                    0
                                }
                                val targetIdx = activeLineIndex + noteOffset
                                if (reducedMotion) {
                                    listState.scrollToItem(targetIdx, -focalY)
                                } else {
                                    listState.animateScrollToItem(targetIdx, -focalY)
                                }
                            }
                        },
                        modifier = Modifier.testTag("lyrics_resync_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Sync to current",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hasSubtleLyricsNote(lyrics: SyncedLyrics): Boolean {
    return lyrics.syncMode == LyricsSyncMode.STATIC || lyrics.isAutoGenerated
}

@Composable
private fun SubtleLyricsNoteRow(
    lyrics: SyncedLyrics,
    listState: LazyListState,
    listIndex: Int
) {
    val text = buildList {
        when (lyrics.syncMode) {
            LyricsSyncMode.STATIC -> add("Static lyrics")
            LyricsSyncMode.WORD -> add("Synced captions")
            LyricsSyncMode.LINE -> add("Synced captions")
        }
        lyrics.language?.takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.ROOT)) }
        if (lyrics.isAutoGenerated && lyrics.syncMode != LyricsSyncMode.STATIC) {
            add("Auto")
        }
    }.joinToString(" · ")

    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.44f),
        modifier = Modifier
            .padding(vertical = 2.dp)
            .graphicsLayer {
                alpha = computeViewportEdgeAlpha(listState, listIndex)
            }
    )
}

@Composable
private fun SynchronizedLyricRow(
    line: LyricLine,
    index: Int,
    listState: LazyListState,
    listIndex: Int,
    isActive: Boolean,
    isPast: Boolean,
    isNextUp: Boolean,
    useWordKaraoke: Boolean,
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    reducedMotion: Boolean,
    onTapSeek: () -> Unit
) {
    val targetScale = if (isActive) 1.0f else 0.93f
    val targetAlpha = when {
        isActive -> 1.0f
        isNextUp -> 0.45f
        isPast -> 0.24f
        else -> 0.34f
    }

    // Keep State<Float> handles (not `by`) so scale & alpha animate strictly in graphicsLayer
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "lyric_scale"
    )

    val alphaState = animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 340, easing = FastOutSlowInEasing)
        },
        label = "lyric_alpha"
    )

    // Precompute word character spans once per line (only when word timings actually exist)
    val wordSpans = remember(line) {
        if (line.hasWordTimings) computeWordCharSpans(line.text, line.words) else emptyList()
    }
    val layoutResultState = remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val wordVisualsState = remember(line.text, wordSpans) {
        mutableStateOf<List<PreparedWordVisual>>(emptyList())
    }

    // Start the high-precision ExoPlayer anchor clock ONLY on the single active word-timed row
    val livePosState: State<Long>? = if (useWordKaraoke) {
        rememberDriftFreeLivePositionState(
            playbackStateFlow = playbackStateFlow,
            reducedMotion = reducedMotion
        )
    } else {
        null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onTapSeek)
            .semantics {
                contentDescription = "${line.text}. Tap to seek to this lyric."
            }
            .padding(vertical = 3.dp)
            .graphicsLayer {
                val sc = scaleState.value
                scaleX = sc
                scaleY = sc
                transformOrigin = TransformOrigin(0f, 0.5f)
                val edgeFade = computeViewportEdgeAlpha(listState, listIndex)
                alpha = (alphaState.value * edgeFade).coerceIn(0f, 1f)
            }
            .testTag("lyric_line_$index")
    ) {
        // Unified single-Text layout for both line-timed and word-timed rows (0 height jumps!)
        Text(
            text = line.text,
            style = AppleLyricTextStyle,
            color = if (useWordKaraoke) Color.Transparent else Color.White,
            onTextLayout = { result ->
                layoutResultState.value = result
                if (wordSpans.isNotEmpty()) {
                    wordVisualsState.value = buildWordVisualRects(result, line.text, wordSpans)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    if (!useWordKaraoke || livePosState == null) {
                        drawContent()
                        return@drawWithContent
                    }
                    val layout = layoutResultState.value
                    val visuals = wordVisualsState.value
                    if (layout == null || visuals.isEmpty()) {
                        drawText(textLayoutResult = layout ?: return@drawWithContent, color = Color.White)
                        return@drawWithContent
                    }

                    // Base inactive-word pass on the active line (1 Skia draw call)
                    drawText(
                        textLayoutResult = layout,
                        color = Color.White.copy(alpha = 0.34f)
                    )

                    val pos = livePosState.value
                    for (i in 0 until visuals.size) {
                        val word = visuals[i]
                        if (pos >= word.endTimeMs) {
                            // Fully sung word: pure crisp white
                            for (rIdx in 0 until word.rects.size) {
                                val rect = word.rects[rIdx]
                                clipRect(
                                    left = rect.left - 1f,
                                    top = rect.top,
                                    right = rect.right + 1f,
                                    bottom = rect.bottom
                                ) {
                                    drawText(textLayoutResult = layout, color = Color.White)
                                }
                            }
                        } else if (pos > word.startTimeMs) {
                            // Currently singing word: Apple Music left-to-right liquid fill sweep
                            if (reducedMotion) {
                                for (rIdx in 0 until word.rects.size) {
                                    val rect = word.rects[rIdx]
                                    clipRect(
                                        left = rect.left - 1f,
                                        top = rect.top,
                                        right = rect.right + 1f,
                                        bottom = rect.bottom
                                    ) {
                                        drawText(textLayoutResult = layout, color = Color.White)
                                    }
                                }
                            } else {
                                val raw = ((pos - word.startTimeMs).toFloat() / word.durationMs)
                                    .coerceIn(0f, 1f)
                                val eased = FastOutSlowInEasing.transform(raw)
                                val rectCount = word.rects.size
                                for (rIdx in 0 until rectCount) {
                                    val rect = word.rects[rIdx]
                                    val segFrac = if (rectCount == 1) {
                                        eased
                                    } else {
                                        ((eased * rectCount) - rIdx).coerceIn(0f, 1f)
                                    }
                                    // Soft word halo anticipation
                                    clipRect(
                                        left = rect.left - 1f,
                                        top = rect.top,
                                        right = rect.right + 1f,
                                        bottom = rect.bottom
                                    ) {
                                        drawText(
                                            textLayoutResult = layout,
                                            color = Color.White.copy(alpha = 0.24f + 0.30f * segFrac)
                                        )
                                    }
                                    // Crisp left-to-right bright fill sweep
                                    val sweepRight = rect.left + (rect.right - rect.left) * segFrac
                                    if (sweepRight > rect.left + 0.5f) {
                                        clipRect(
                                            left = rect.left - 1f,
                                            top = rect.top,
                                            right = sweepRight + 1f,
                                            bottom = rect.bottom
                                        ) {
                                            drawText(textLayoutResult = layout, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
        )
    }
}

/**
 * Computes a smooth cubic alpha fade (0..1) for any lyric item approaching the top or bottom
 * viewport boundary so lines dissolve naturally into the moving blurred artwork backdrop with
 * zero black scrim boxes and zero offscreen FBO overhead.
 */
private fun computeViewportEdgeAlpha(
    listState: LazyListState,
    listIndex: Int
): Float {
    val layoutInfo = listState.layoutInfo
    val viewportStart = layoutInfo.viewportStartOffset.toFloat()
    val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
    val vh = viewportEnd - viewportStart
    if (vh <= 1f) return 1f

    val visibleItems = layoutInfo.visibleItemsInfo
    var itemInfo: androidx.compose.foundation.lazy.LazyListItemInfo? = null
    for (i in 0 until visibleItems.size) {
        val candidate = visibleItems[i]
        if (candidate.index == listIndex) {
            itemInfo = candidate
            break
        }
    }
    if (itemInfo == null) return 1f

    val itemTop = itemInfo.offset.toFloat() - viewportStart
    val itemBottom = itemTop + itemInfo.size.toFloat()
    val itemCenter = itemTop + itemInfo.size * 0.5f

    val topZone = vh * 0.17f
    val bottomZone = vh * 0.21f
    val topT = (itemCenter / topZone).coerceIn(0f, 1f)
    val bottomT = ((vh - itemCenter) / bottomZone).coerceIn(0f, 1f)
    val topSmooth = topT * topT * (3f - 2f * topT)
    val bottomSmooth = bottomT * bottomT * (3f - 2f * bottomT)

    // Extra feather right at viewport clip boundaries so partially clipped lines dissolve cleanly
    val topClipT = (itemBottom / (vh * 0.11f)).coerceIn(0f, 1f)
    val bottomClipT = ((vh - itemTop) / (vh * 0.13f)).coerceIn(0f, 1f)

    return min(min(topSmooth, bottomSmooth), min(topClipT, bottomClipT))
}

private fun computeWordCharSpans(
    lineText: String,
    words: List<LyricWord>
): List<WordCharSpan> {
    if (lineText.isEmpty() || words.isEmpty()) return emptyList()
    val result = ArrayList<WordCharSpan>(words.size)
    var cursor = 0
    val len = lineText.length

    for (word in words) {
        val token = word.text.trim()
        if (token.isEmpty()) continue
        while (cursor < len && lineText[cursor].isWhitespace()) cursor++
        if (cursor >= len) break

        val matchIdx = lineText.indexOf(token, startIndex = cursor, ignoreCase = true)
        if (matchIdx >= 0 && matchIdx - cursor <= 8) {
            val end = (matchIdx + token.length).coerceAtMost(len)
            result.add(WordCharSpan(matchIdx, end, word.startTimeMs, word.endTimeMs))
            cursor = end
        } else {
            val start = cursor
            while (cursor < len && !lineText[cursor].isWhitespace()) cursor++
            if (cursor > start) {
                result.add(WordCharSpan(start, cursor, word.startTimeMs, word.endTimeMs))
            }
        }
    }
    return result
}

private fun buildWordVisualRects(
    layout: TextLayoutResult,
    text: String,
    spans: List<WordCharSpan>
): List<PreparedWordVisual> {
    if (text.isEmpty() || spans.isEmpty()) return emptyList()
    val lastValidOffset = (text.length - 1).coerceAtLeast(0)
    val visuals = ArrayList<PreparedWordVisual>(spans.size)

    for (span in spans) {
        val s = span.startChar.coerceIn(0, lastValidOffset)
        val e = (span.endChar - 1).coerceIn(s, lastValidOffset)
        val startLine = layout.getLineForOffset(s)
        val endLine = layout.getLineForOffset(e)
        val rects = ArrayList<Rect>((endLine - startLine + 1).coerceAtLeast(1))

        for (visualLine in startLine..endLine) {
            val lineStartOffset = layout.getLineStart(visualLine).coerceIn(0, lastValidOffset)
            val lineEndOffset = (layout.getLineEnd(visualLine, visibleEnd = true) - 1)
                .coerceIn(lineStartOffset, lastValidOffset)
            val segStart = maxOf(s, lineStartOffset)
            val segEnd = minOf(e, lineEndOffset)
            if (segStart <= segEnd) {
                val leftBox = layout.getBoundingBox(segStart)
                val rightBox = layout.getBoundingBox(segEnd)
                rects.add(
                    Rect(
                        left = minOf(leftBox.left, rightBox.left),
                        top = layout.getLineTop(visualLine),
                        right = maxOf(leftBox.right, rightBox.right),
                        bottom = layout.getLineBottom(visualLine)
                    )
                )
            }
        }

        if (rects.isNotEmpty()) {
            visuals.add(
                PreparedWordVisual(
                    startTimeMs = span.startTimeMs,
                    endTimeMs = span.endTimeMs,
                    durationMs = (span.endTimeMs - span.startTimeMs).coerceAtLeast(120L).toFloat(),
                    rects = rects
                )
            )
        }
    }
    return visuals
}

/**
 * Drift-free live playback position state anchored to Media3's latest
 * `(positionMs, positionAnchorRealtimeMs, playbackSpeed)` snapshot.
 *
 * Read exclusively in draw phase (`drawWithContent`) -> ZERO recompositions while playing.
 * Suspends completely with 0% CPU/GPU work when paused or buffering.
 */
@Composable
private fun rememberDriftFreeLivePositionState(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    reducedMotion: Boolean
): State<Long> {
    val livePosition = remember { mutableLongStateOf(playbackStateFlow.value.positionMs) }

    LaunchedEffect(playbackStateFlow, reducedMotion) {
        var latest = playbackStateFlow.value
        livePosition.longValue = latest.positionMs

        val collectorJob = launch {
            playbackStateFlow.collect { s ->
                latest = s
                if (reducedMotion || !s.isPlaying || s.isBuffering || s.positionAnchorRealtimeMs <= 0L) {
                    livePosition.longValue = s.positionMs
                }
            }
        }

        try {
            if (!reducedMotion) {
                while (isActive) {
                    if (!latest.isPlaying || latest.isBuffering || latest.positionAnchorRealtimeMs <= 0L) {
                        playbackStateFlow.first { s ->
                            s.isPlaying && !s.isBuffering && s.positionAnchorRealtimeMs > 0L
                        }
                    }
                    withFrameNanos {
                        val s = latest
                        if (s.isPlaying && !s.isBuffering && s.positionAnchorRealtimeMs > 0L) {
                            val elapsed = (SystemClock.elapsedRealtime() - s.positionAnchorRealtimeMs)
                                .coerceIn(0L, 350L)
                            val maxDur = if (s.durationMs > 0L) s.durationMs else Long.MAX_VALUE
                            val projected = s.positionMs + (elapsed * s.playbackSpeed).toLong()
                            livePosition.longValue = projected.coerceIn(0L, maxDur)
                        }
                    }
                }
            } else {
                collectorJob.join()
            }
        } finally {
            collectorJob.cancel()
        }
    }

    return livePosition
}

@Composable
private fun StaticLyricRow(
    line: LyricLine,
    index: Int,
    listState: LazyListState,
    listIndex: Int
) {
    Text(
        text = line.text,
        style = StaticLyricTextStyle,
        color = Color.White.copy(alpha = 0.90f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .graphicsLayer {
                alpha = computeViewportEdgeAlpha(listState, listIndex)
            }
            .testTag("lyric_line_$index")
    )
}

@Composable
private fun UnavailableLyricsState(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Lyrics unavailable",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Shrey saves matching timed subtitles automatically when audio is downloaded, whenever the source provides them.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.66f),
                textAlign = TextAlign.Center
            )
        }
    }
}
