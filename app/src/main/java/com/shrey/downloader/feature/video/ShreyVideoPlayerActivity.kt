package com.shrey.downloader.feature.video

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shrey.downloader.ShreyApplication
import com.shrey.downloader.core.design.ShreyTheme
import com.shrey.downloader.core.video.VideoPlaybackSessionStore
import com.shrey.downloader.core.video.VideoQueueItem
import com.shrey.downloader.domain.model.GlassEffectMode
import com.shrey.downloader.domain.model.ThemeMode
import kotlinx.serialization.json.Json

/**
 * Dedicated edge-to-edge fullscreen Activity hosting Shrey's Native Liquid Glass Video Player.
 *
 * - Opens landscape-first by default with seamless landscape ↔ portrait toggle.
 * - Preserves playback position and active video across orientation changes without tearing down
 *   the hardware SurfaceView or Media3 ExoPlayer.
 * - Uses pure obsidian dark glass styling regardless of app light/dark theme for optimal cinema
 *   contrast over bright and dark video frames.
 */
class ShreyVideoPlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_SESSION_ID = "com.shrey.downloader.video.EXTRA_SESSION_ID"
        private const val EXTRA_FALLBACK_ITEM_JSON = "com.shrey.downloader.video.EXTRA_FALLBACK_ITEM_JSON"
        private const val STATE_CURRENT_INDEX = "state_video_current_index"
        private const val STATE_CURRENT_POSITION_MS = "state_video_current_position_ms"

        private val json = Json { ignoreUnknownKeys = true }

        fun launch(
            context: Context,
            items: List<VideoQueueItem>,
            startIndex: Int = 0
        ): Boolean {
            if (items.isEmpty()) return false
            val safeIndex = startIndex.coerceIn(0, items.lastIndex)
            val sessionId = VideoPlaybackSessionStore.createSession(items, safeIndex)
            val fallbackJson = runCatching {
                json.encodeToString(VideoQueueItem.serializer(), items[safeIndex])
            }.getOrNull()
            val intent = Intent(context, ShreyVideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_SESSION_ID, sessionId)
                if (!fallbackJson.isNullOrBlank()) {
                    putExtra(EXTRA_FALLBACK_ITEM_JSON, fallbackJson)
                }
                if (context !is ComponentActivity && context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            return runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }

    private val appContainer by lazy { (application as ShreyApplication).container }

    private val videoPlayerViewModel: VideoPlayerViewModel by viewModels {
        VideoPlayerViewModel.Factory(
            application = application,
            storagePublisher = appContainer.storagePublisher
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureFullscreenWindow()

        if (savedInstanceState == null) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

        val (queueItems, resolvedStartIndex) = resolveInitialQueue(intent)
        val restoredIndex = savedInstanceState?.getInt(STATE_CURRENT_INDEX, resolvedStartIndex) ?: resolvedStartIndex
        val restoredPositionMs = savedInstanceState?.getLong(STATE_CURRENT_POSITION_MS, 0L) ?: 0L

        videoPlayerViewModel.initializeQueueIfNeeded(
            items = queueItems,
            startIndex = restoredIndex,
            initialPositionMs = restoredPositionMs
        )

        setContent {
            val loadedSettings by appContainer.settingsDataStore.loadedSettings.collectAsStateWithLifecycle()
            val glassMode = loadedSettings?.glassEffectMode ?: GlassEffectMode.FULL
            val hapticsEnabled = loadedSettings?.hapticsEnabled ?: true

            ShreyTheme(
                themeMode = ThemeMode.DARK,
                glassEffectMode = glassMode,
                hapticsEnabled = hapticsEnabled
            ) {
                ShreyVideoPlayerScreen(
                    viewModel = videoPlayerViewModel,
                    onBack = { finish() },
                    onToggleOrientation = { toggleOrientation() },
                    onOpenExternal = { openCurrentInExternalPlayer() },
                    onControlsVisibilityChanged = { visible -> setSystemBarsVisible(visible) },
                    onKeepScreenOnChanged = { keepOn -> updateKeepScreenOn(keepOn) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val (queueItems, startIndex) = resolveInitialQueue(intent)
        if (queueItems.isNotEmpty()) {
            videoPlayerViewModel.initializeQueueIfNeeded(
                items = queueItems,
                startIndex = startIndex,
                initialPositionMs = 0L,
                forceReload = true
            )
        }
    }

    override fun onResume() {
        super.onResume()
        videoPlayerViewModel.onHostResumed()
    }

    override fun onPause() {
        videoPlayerViewModel.onHostPaused()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val snapshot = videoPlayerViewModel.uiState.value
        outState.putInt(STATE_CURRENT_INDEX, snapshot.currentIndex)
        outState.putLong(STATE_CURRENT_POSITION_MS, snapshot.positionMs)
    }

    private fun resolveInitialQueue(sourceIntent: Intent?): Pair<List<VideoQueueItem>, Int> {
        val sessionId = sourceIntent?.getLongExtra(EXTRA_SESSION_ID, -1L) ?: -1L
        val session = if (sessionId > 0L) VideoPlaybackSessionStore.getSession(sessionId) else null
        if (session != null && session.items.isNotEmpty()) {
            return session.items to session.startIndex
        }
        val fallbackJson = sourceIntent?.getStringExtra(EXTRA_FALLBACK_ITEM_JSON)
        val fallbackItem = fallbackJson?.let { raw ->
            runCatching { json.decodeFromString(VideoQueueItem.serializer(), raw) }.getOrNull()
        }
        return if (fallbackItem != null) {
            listOf(fallbackItem) to 0
        } else {
            emptyList<VideoQueueItem>() to 0
        }
    }

    private fun configureFullscreenWindow() {
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    private fun setSystemBarsVisible(visible: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun updateKeepScreenOn(keepOn: Boolean) {
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun toggleOrientation() {
        val currentlyLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (currentlyLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun openCurrentInExternalPlayer() {
        val item = videoPlayerViewModel.uiState.value.currentItem ?: return
        videoPlayerViewModel.pause()
        runCatching {
            val intent = appContainer.storagePublisher.buildOpenIntent(
                uriString = item.mediaUri,
                mimeType = item.mimeType ?: "video/*"
            )
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "No external app installed to open this video", Toast.LENGTH_SHORT).show()
        }
    }
}
