package com.example

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.shrey.downloader.ShreyApplication
import com.shrey.downloader.core.design.ShreyTheme
import com.shrey.downloader.core.diagnostics.ShreyPerfMonitor
import com.shrey.downloader.domain.model.ThemeMode
import com.shrey.downloader.feature.downloads.DownloadsViewModel
import com.shrey.downloader.feature.home.HomeViewModel
import com.shrey.downloader.feature.library.LibraryViewModel
import com.shrey.downloader.feature.player.AudioPlayerViewModel
import com.shrey.downloader.feature.settings.SettingsViewModel
import com.shrey.downloader.navigation.ShreyAppRoot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_TAB = "com.shrey.downloader.extra.OPEN_TAB"
        private const val LIGHT_WINDOW_BG = 0xFFF6F6F4.toInt()
        private const val DARK_WINDOW_BG = 0xFF0A0B0D.toInt()
    }

    private val appContainer by lazy { (application as ShreyApplication).container }
    private val _navigationTabRequests = MutableSharedFlow<Int>(replay = 1, extraBufferCapacity = 2)
    private val navigationTabRequests = _navigationTabRequests.asSharedFlow()
    private var perfMonitorHandle: ShreyPerfMonitor.ActivityHandle? = null
    private var lastAppliedDarkWindow: Boolean? = null

    private val homeViewModel: HomeViewModel by viewModels {
        HomeViewModel.Factory(
            mediaExtractor = appContainer.mediaExtractor,
            engineCoordinator = appContainer.engineCoordinator,
            downloadQueueManager = appContainer.downloadQueueManager,
            settingsDataStore = appContainer.settingsDataStore,
            updateManager = appContainer.updateManager,
            collectionExtractor = appContainer.collectionExtractor,
            batchCoordinator = appContainer.batchCoordinator,
            storagePublisher = appContainer.storagePublisher
        )
    }

    private val downloadsViewModel: DownloadsViewModel by viewModels {
        DownloadsViewModel.Factory(
            queueManager = appContainer.downloadQueueManager,
            storagePublisher = appContainer.storagePublisher,
            batchCoordinator = appContainer.batchCoordinator
        )
    }

    private val libraryViewModel: LibraryViewModel by viewModels {
        LibraryViewModel.Factory(
            queueManager = appContainer.downloadQueueManager,
            storagePublisher = appContainer.storagePublisher
        )
    }

    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModel.Factory(
            settingsDataStore = appContainer.settingsDataStore,
            engineCoordinator = appContainer.engineCoordinator,
            updateManager = appContainer.updateManager,
            apkUpdateVerifier = appContainer.apkUpdateVerifier
        )
    }

    private val audioPlayerViewModel: AudioPlayerViewModel by viewModels {
        AudioPlayerViewModel.Factory(
            controller = appContainer.audioPlayerController
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure preferences preload is active without blocking the main thread
        val settingsDataStore = appContainer.settingsDataStore
        settingsDataStore.preload(lifecycleScope)

        // If already cached (e.g. warm process / config change), apply exact window & bar style immediately
        val initialSettings = settingsDataStore.loadedSettings.value
        if (initialSettings != null) {
            applyWindowTheme(resolveDarkMode(initialSettings.themeMode))
        } else {
            // Keep system bars consistent with the initial splash theme until preferences arrive
            applyWindowTheme(isSystemNightMode())
        }

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        // Hold the native splash / first frame via OnPreDrawListener until DataStore emits the
        // persisted appearance preference — zero main-thread disk I/O, zero temporary dark Home frame.
        val contentView = findViewById<View>(android.R.id.content)
        if (settingsDataStore.loadedSettings.value == null) {
            val preDrawListener = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val ready = settingsDataStore.loadedSettings.value
                    return if (ready != null) {
                        applyWindowTheme(resolveDarkMode(ready.themeMode))
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        true
                    } else {
                        false
                    }
                }
            }
            contentView.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            lifecycleScope.launch {
                val loaded = settingsDataStore.loadedSettings.filterNotNull().first()
                applyWindowTheme(resolveDarkMode(loaded.themeMode))
                ShreyPerfMonitor.markThemeReady(loaded.themeMode.name)
                contentView.invalidate()
            }
        }

        perfMonitorHandle = ShreyPerfMonitor.attachFrameMonitorIfDebug(this)

        setContent {
            val loadedSettings by settingsViewModel.loadedSettings.collectAsStateWithLifecycle()
            val settings = loadedSettings ?: return@setContent

            val systemDark = isSystemInDarkTheme()
            val useDark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            LaunchedEffect(useDark) {
                applyWindowTheme(useDark)
            }

            ShreyTheme(
                themeMode = settings.themeMode,
                glassEffectMode = settings.glassEffectMode,
                hapticsEnabled = settings.hapticsEnabled
            ) {
                ShreyAppRoot(
                    homeViewModel = homeViewModel,
                    downloadsViewModel = downloadsViewModel,
                    libraryViewModel = libraryViewModel,
                    settingsViewModel = settingsViewModel,
                    audioPlayerViewModel = audioPlayerViewModel,
                    navigationTabRequests = navigationTabRequests
                )
            }
        }
    }

    override fun onDestroy() {
        perfMonitorHandle?.detach()
        perfMonitorHandle = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun isSystemNightMode(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun resolveDarkMode(themeMode: ThemeMode): Boolean = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemNightMode()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    private fun applyWindowTheme(useDark: Boolean) {
        if (lastAppliedDarkWindow == useDark) return
        lastAppliedDarkWindow = useDark
        window.setBackgroundDrawable(
            ColorDrawable(if (useDark) DARK_WINDOW_BG else LIGHT_WINDOW_BG)
        )
        val barStyle = if (useDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle
        )
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val requestedTab = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        if (requestedTab >= 0) {
            intent.removeExtra(EXTRA_OPEN_TAB)
            _navigationTabRequests.tryEmit(requestedTab)
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                homeViewModel.onSharedTextReceived(sharedText)
            }
        }
    }
}
