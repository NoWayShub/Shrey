package com.shrey.downloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.shrey.downloader.core.design.ShreyDockPhysics
import com.shrey.downloader.core.design.ShreyNavDestination
import com.shrey.downloader.core.design.ShreyNavigationDock
import com.shrey.downloader.core.design.ShreyTheme
import com.shrey.downloader.core.engine.FormatSelectionMapper
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.EngineDiagnostics
import com.shrey.downloader.domain.model.EngineState
import com.shrey.downloader.domain.model.MediaFormat
import com.shrey.downloader.domain.model.MediaInfo
import com.shrey.downloader.domain.model.ShreySettings
import com.shrey.downloader.domain.model.ThemeMode
import com.shrey.downloader.domain.model.ThumbnailCandidate
import com.shrey.downloader.domain.model.ThumbnailOutputFormat
import com.shrey.downloader.feature.downloads.DownloadsScreenContent
import com.shrey.downloader.feature.downloads.DownloadsUiState
import com.shrey.downloader.feature.downloads.humanizeDownloadError
import com.shrey.downloader.feature.home.HomeScreenContent
import com.shrey.downloader.feature.home.HomeUiState
import com.shrey.downloader.feature.home.MediaPreviewCard
import com.shrey.downloader.feature.library.LibraryScreenContent
import com.shrey.downloader.feature.library.LibraryUiState
import com.shrey.downloader.feature.settings.SettingsScreenContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ShreyUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val readyEngine = EngineState.Ready(
        EngineDiagnostics(
            ytDlpVersion = "2026.11.23",
            ffmpegAvailable = true,
            jsRuntimeName = "QuickJS 2025-04-26",
            jsRuntimeNote = "Ready"
        )
    )

    private val sampleMedia = MediaInfo(
        id = "vid1",
        originalUrl = "https://example.org/watch?v=vid1",
        canonicalUrl = "https://example.org/watch?v=vid1",
        title = "Minimalist Ceramic Design Study",
        creator = "Design Archive",
        durationSeconds = 185L,
        thumbnailUrl = "https://cdn.example.org/thumb.jpg",
        thumbnails = listOf(ThumbnailCandidate("https://cdn.example.org/thumb.jpg", 1280, 720, "jpg")),
        formats = listOf(
            MediaFormat("137", "mp4", 1920, 1080, 60.0, "avc1", null, null, 4500.0, 42_000_000L, false, true, false, true),
            MediaFormat("18", "mp4", 640, 360, 30.0, "avc1", "mp4a", 96.0, 750.0, 9_500_000L, false, true, true, false),
            MediaFormat("140", "m4a", null, null, null, null, "mp4a", 128.0, 128.0, 3_200_000L, false, false, true, false)
        ),
        platform = "Vimeo",
        isLive = false,
        extractedAtMillis = 1_700_000_000_000L
    )

    @Test
    fun `home screen hides engine jargon shows hero title and enables analyze on url input`() {
        var analyzed = false
        composeRule.setContent {
            var url by remember { mutableStateOf("") }
            ShreyTheme {
                HomeScreenContent(
                    urlInput = url,
                    uiState = HomeUiState.Idle,
                    engineState = readyEngine,
                    onUrlChanged = { url = it },
                    onPasteClick = {},
                    onClearClick = { url = "" },
                    onAnalyzeClick = { analyzed = true },
                    onRetryEngine = {},
                    onModeSelected = {},
                    onOptionSelected = {},
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = {},
                    onOpenDownloads = {},
                    onOpenSettings = {},
                    contentBottomPadding = PaddingValues(bottom = 96.dp)
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shrey_wordmark").assertIsDisplayed()
        composeRule.onNodeWithTag("home_hero_title").assertIsDisplayed()
        composeRule.onNodeWithTag("home_empty_state").assertIsDisplayed()
        composeRule.onAllNodesWithText("yt-dlp", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("FFmpeg", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("analyze_link_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("url_input_field").performTextInput("https://vimeo.com/12345")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("analyze_link_button").assertIsEnabled()
        composeRule.onNodeWithTag("analyze_link_button").performClick()
        assertTrue(analyzed)
    }

    @Test
    fun `preview renders real formats switches mode and triggers download`() {
        var downloadTriggered = false
        composeRule.setContent {
            var mode by remember { mutableStateOf(DownloadMode.VIDEO_AUDIO) }
            val options = FormatSelectionMapper.buildOptions(sampleMedia, mode)
            var selectedOption by remember(mode) { mutableStateOf(options.firstOrNull()) }

            ShreyTheme {
                MediaPreviewCard(
                    state = HomeUiState.Ready(
                        media = sampleMedia,
                        selectedMode = mode,
                        selectedAudioFormat = AudioOutputFormat.ORIGINAL,
                        selectedThumbnailFormat = ThumbnailOutputFormat.ORIGINAL,
                        options = options,
                        selectedOption = selectedOption
                    ),
                    onModeSelected = { mode = it },
                    onOptionSelected = { selectedOption = it },
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = { downloadTriggered = true },
                    onOpenDownloads = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preview_media_title").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Minimalist Ceramic Design Study").assertIsDisplayed()

        // Switch to Audio mode
        composeRule.onNodeWithTag("mode_audio").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_format_mp3").performScrollTo().assertIsDisplayed()

        // Trigger download
        composeRule.onNodeWithTag("start_download_button").performScrollTo().performClick()
        assertTrue(downloadTriggered)
    }

    @Test
    fun `settings theme switching updates mode and hides engine internals`() {
        var currentTheme = ThemeMode.LIGHT
        composeRule.setContent {
            var settings by remember { mutableStateOf(ShreySettings(themeMode = ThemeMode.LIGHT)) }
            ShreyTheme(themeMode = settings.themeMode) {
                SettingsScreenContent(
                    settings = settings,
                    engineState = readyEngine,
                    onThemeSelected = {
                        currentTheme = it
                        settings = settings.copy(themeMode = it)
                    },
                    onDefaultModeSelected = {},
                    onDefaultVideoQualitySelected = {},
                    onDefaultAudioFormatSelected = {},
                    onChooseFolder = {},
                    onResetFolder = {},
                    onAllowMobileDataChanged = {},
                    onHapticsChanged = {},
                    onNotificationsChanged = {},
                    onOpenLicenses = {},
                    onOpenAbout = {},
                    contentBottomPadding = PaddingValues(bottom = 96.dp)
                )
            }
        }

        composeRule.waitForIdle()
        // Verify 4-tab glass navigation is present under sticky Settings header
        composeRule.onNodeWithTag("settings_tab_downloads").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_tab_experience").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_tab_updates").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_tab_about").assertIsDisplayed()

        // Switch to Experience tab & verify theme toggle
        composeRule.onNodeWithTag("settings_tab_experience").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_dark").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, currentTheme)

        // Confirm internal engine terms are never exposed in consumer Settings tabs
        listOf("settings_tab_downloads", "settings_tab_updates", "settings_tab_about").forEach { tabTag ->
            composeRule.onNodeWithTag(tabTag).performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("yt-dlp", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("FFmpeg", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("QuickJS", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("SHA-256", substring = true).assertCountEquals(0)
        }
    }

    @Test
    fun `empty library and downloads show intentional empty states with home action`() {
        var libraryHomeClicked = false
        composeRule.setContent {
            ShreyTheme {
                LibraryScreenContent(
                    state = LibraryUiState(),
                    onFilterSelected = {},
                    onOpen = {},
                    onShare = {},
                    onRemoveRecord = {},
                    onDeleteFile = {},
                    onGoHome = { libraryHomeClicked = true },
                    contentBottomPadding = PaddingValues(bottom = 96.dp)
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("Go to Home").performClick()
        assertTrue(libraryHomeClicked)
    }

    @Test
    fun `sliding navigation dock switches destinations and physics clamp cleanly`() {
        // Pure dock physics checks (continuous tracking, rubber-band edges, snapping, proximity)
        val midPos = ShreyDockPhysics.pointerXToContinuousPosition(pointerX = 200f, trackWidthPx = 400f, tabCount = 4)
        assertEquals(1.5f, midPos, 0.01f)
        assertEquals(2, ShreyDockPhysics.snapToNearestTab(1.6f, 4))
        assertEquals(0, ShreyDockPhysics.snapToNearestTab(-0.15f, 4))
        assertEquals(3, ShreyDockPhysics.snapToNearestTab(3.15f, 4))
        assertTrue(ShreyDockPhysics.pointerXToContinuousPosition(-120f, 400f, 4) >= -0.18f)
        assertTrue(ShreyDockPhysics.pointerXToContinuousPosition(520f, 400f, 4) <= 3.18f)
        assertEquals(1f, ShreyDockPhysics.proximityWeight(2f, 2), 0.001f)
        assertEquals(0.5f, ShreyDockPhysics.proximityWeight(1.5f, 2), 0.001f)
        assertEquals(0f, ShreyDockPhysics.proximityWeight(0f, 2), 0.001f)

        var selectedIdx = 0
        val destinations = listOf(
            ShreyNavDestination("home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
            ShreyNavDestination("downloads", "Downloads", Icons.Outlined.Download, Icons.Filled.Download, 1),
            ShreyNavDestination("library", "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
            ShreyNavDestination("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)
        )
        composeRule.setContent {
            var current by remember { mutableIntStateOf(0) }
            ShreyTheme {
                ShreyNavigationDock(
                    destinations = destinations,
                    selectedIndex = current,
                    onSelectIndex = {
                        current = it
                        selectedIdx = it
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shrey_dock_active_capsule").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_downloads").performClick()
        assertEquals(1, selectedIdx)
        composeRule.onNodeWithTag("nav_library").performClick()
        assertEquals(2, selectedIdx)
        composeRule.onNodeWithTag("nav_settings").performClick()
        assertEquals(3, selectedIdx)
    }

    @Test
    fun `downloads completed card opens on tap shares directly and exposes overflow menu actions`() {
        var opened = false
        var shared = false
        var hidden = false
        val completedItem = DownloadItem(
            id = "job_4k",
            sourceUrl = "https://youtube.com/watch?v=demo4k",
            title = "4K Nature Documentary Sample",
            creator = "Studio Archive",
            thumbnailUrl = null,
            selectedFormatId = "313+251",
            formatSelector = "bestvideo+bestaudio",
            qualityLabel = "2160p",
            mode = DownloadMode.VIDEO_AUDIO,
            outputContainer = "mp4",
            audioOutputFormat = AudioOutputFormat.ORIGINAL,
            thumbnailOutputFormat = ThumbnailOutputFormat.ORIGINAL,
            requiresMerge = true,
            stage = DownloadStage.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 128_000_000L,
            totalBytes = 128_000_000L,
            speedText = null,
            etaSeconds = null,
            statusMessage = "Saved",
            destinationTreeUri = null,
            destinationUri = "content://media/external/video/media/42",
            outputDisplayName = "4K Nature Documentary Sample.mp4",
            mimeType = "video/mp4",
            createdAt = 1_700_000_000_000L,
            startedAt = 1_700_000_001_000L,
            completedAt = 1_700_000_010_000L,
            lastError = null,
            technicalError = null,
            retryCount = 0
        )

        composeRule.setContent {
            ShreyTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    DownloadsScreenContent(
                        state = DownloadsUiState(completed = listOf(completedItem)),
                        onCancel = {},
                        onRetry = {},
                        onRemoveHistory = { hidden = true },
                        onDeleteFile = {},
                        onOpenFile = { opened = true },
                        onShareFile = { shared = true },
                        contentBottomPadding = PaddingValues(bottom = 124.dp)
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("download_card_job_4k").assertIsDisplayed().performClick()
        assertTrue(opened)

        composeRule.onNodeWithTag("download_share_job_4k").assertIsDisplayed().performClick()
        assertTrue(shared)

        composeRule.onNodeWithTag("download_menu_job_4k").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("download_hide_job_4k").performClick()
        assertTrue(hidden)
    }

    @Test
    fun `humanizeDownloadError strips internal yt-dlp and ffmpeg jargon`() {
        val cleaned = humanizeDownloadError("yt-dlp failed with exit code 1 during FFmpeg remux", DownloadStage.FAILED)
        assertFalse(cleaned.contains("yt-dlp", ignoreCase = true))
        assertFalse(cleaned.contains("FFmpeg", ignoreCase = true))
        assertFalse(cleaned.contains("exit code", ignoreCase = true))
    }

    @Test
    fun `floating navigation dock never overlaps bottom settings item on narrow width and large font scale`() {
        val destinations = listOf(
            ShreyNavDestination("home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
            ShreyNavDestination("downloads", "Downloads", Icons.Outlined.Download, Icons.Filled.Download, 2),
            ShreyNavDestination("library", "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
            ShreyNavDestination("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)
        )
        val sampleUpdateSnapshot = com.shrey.downloader.core.update.UpdateSnapshot(
            checkState = com.shrey.downloader.core.update.UpdateCheckState.UP_TO_DATE,
            lastCheckedAtMillis = 1_750_000_000_000L,
            engine = com.shrey.downloader.core.update.EngineUpdateStatus(
                installedVersion = "2026.11.23",
                lastKnownGoodVersion = "2026.11.23",
                installedEjsVersion = "0.8.0",
                installedPythonVersion = "3.12.11",
                installedQuickJsVersion = "2025-04-26",
                availableVersion = "2026.11.23",
                compatibilityStatus = com.shrey.downloader.core.update.EngineCompatibilityStatus.COMPATIBLE
            ),
            app = com.shrey.downloader.core.update.AppUpdateStatus(
                installedVersionName = "0.0.4-dev",
                installedVersionCode = 4L,
                latestVersionName = "0.0.4-dev"
            )
        )

        composeRule.setContent {
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    density = baseDensity.density,
                    fontScale = 1.4f
                )
            ) {
                ShreyTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        androidx.compose.material3.Scaffold(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            bottomBar = {
                                ShreyNavigationDock(
                                    destinations = destinations,
                                    selectedIndex = 3,
                                    onSelectIndex = {}
                                )
                            }
                        ) { innerPadding ->
                            SettingsScreenContent(
                                settings = ShreySettings(),
                                engineState = readyEngine,
                                updateSnapshot = sampleUpdateSnapshot,
                                onThemeSelected = {},
                                onDefaultModeSelected = {},
                                onDefaultVideoQualitySelected = {},
                                onDefaultAudioFormatSelected = {},
                                onChooseFolder = {},
                                onResetFolder = {},
                                onAllowMobileDataChanged = {},
                                onHapticsChanged = {},
                                onNotificationsChanged = {},
                                onOpenLicenses = {},
                                onOpenAbout = {},
                                contentBottomPadding = innerPadding
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shrey_floating_bottom_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_tab_about").performClick()
        composeRule.waitForIdle()
        repeat(8) {
            composeRule.onNodeWithTag("settings_scroll_container").performTouchInput {
                swipeUp(durationMillis = 120)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_licenses_row").assertIsDisplayed()

        val lastRowBounds = composeRule.onNodeWithTag("settings_licenses_row").fetchSemanticsNode().boundsInRoot
        val bottomBarBounds = composeRule.onNodeWithTag("shrey_floating_bottom_bar").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected last Settings item (bottom=${lastRowBounds.bottom}) to sit above floating dock (top=${bottomBarBounds.top})",
            lastRowBounds.bottom <= bottomBarBounds.top + 1f
        )
    }

    @Test
    fun `settings updates card displays only Shrey app updates and handles actions`() {
        var checkedNow = false
        var downloadApkClicked = false
        val updateSnapshot = com.shrey.downloader.core.update.UpdateSnapshot(
            checkState = com.shrey.downloader.core.update.UpdateCheckState.UPDATE_AVAILABLE,
            lastCheckedAtMillis = 1_750_000_000_000L,
            engine = com.shrey.downloader.core.update.EngineUpdateStatus(
                installedVersion = "2026.11.23",
                lastKnownGoodVersion = "2026.11.23",
                installedEjsVersion = "0.8.0",
                installedPythonVersion = "3.12.11",
                installedQuickJsVersion = "2025-04-26",
                availableVersion = "2026.12.01",
                compatibilityStatus = com.shrey.downloader.core.update.EngineCompatibilityStatus.UNSIGNED_UPSTREAM_ONLY,
                updateAvailable = true
            ),
            app = com.shrey.downloader.core.update.AppUpdateStatus(
                installedVersionName = "0.0.4-dev",
                installedVersionCode = 4L,
                latestVersionName = "0.0.5",
                latestTagName = "v0.0.5",
                updateAvailable = true,
                releaseNotes = "Polished interface and improved reliability.",
                releasePageUrl = "https://github.com/NoWayShub/Shrey/releases/tag/v0.0.5",
                apkDownloadUrl = "https://github.com/NoWayShub/Shrey/releases/download/v0.0.5/Shrey-v0.0.5.apk",
                apkFileName = "Shrey-v0.0.5.apk",
                apkSizeBytes = 248_000_000L
            )
        )

        composeRule.setContent {
            ShreyTheme {
                com.shrey.downloader.feature.settings.SettingsUpdatesCard(
                    snapshot = updateSnapshot,
                    onCheckNow = { checkedNow = true },
                    onDownloadAppApk = { downloadApkClicked = true },
                    onOpenReleasePage = {},
                    onOpenVerifiedApk = {},
                    onAutoCheckChanged = {},
                    onNotifyOnUpdatesChanged = {},
                    onChannelSelected = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_updates_card").assertIsDisplayed()
        composeRule.onNodeWithText("Shrey").assertIsDisplayed()
        composeRule.onAllNodesWithText("yt-dlp", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("FFmpeg", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Diagnostics", substring = true).assertCountEquals(0)

        composeRule.onNodeWithTag("updates_check_now_button").performClick()
        assertTrue(checkedNow)

        composeRule.onNodeWithTag("updates_download_apk_button").performClick()
        assertTrue(downloadApkClicked)

        composeRule.onNodeWithTag("updates_release_notes_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Shrey v0.0.5").assertIsDisplayed()
    }

    @Test
    fun `settings updates card shows up to date when only internal engine has an upstream release`() {
        val engineOnlySnapshot = com.shrey.downloader.core.update.UpdateSnapshot(
            checkState = com.shrey.downloader.core.update.UpdateCheckState.UPDATE_AVAILABLE,
            lastCheckedAtMillis = 1_750_000_000_000L,
            engine = com.shrey.downloader.core.update.EngineUpdateStatus(
                installedVersion = "2026.11.23",
                lastKnownGoodVersion = "2026.11.23",
                installedEjsVersion = "0.8.0",
                installedPythonVersion = "3.12.11",
                installedQuickJsVersion = "2025-04-26",
                availableVersion = "2026.12.01",
                compatibilityStatus = com.shrey.downloader.core.update.EngineCompatibilityStatus.UNSIGNED_UPSTREAM_ONLY,
                updateAvailable = true
            ),
            app = com.shrey.downloader.core.update.AppUpdateStatus(
                installedVersionName = "0.0.4-dev",
                installedVersionCode = 4L,
                latestVersionName = "0.0.2-beta",
                updateAvailable = false
            )
        )

        composeRule.setContent {
            ShreyTheme {
                com.shrey.downloader.feature.settings.SettingsUpdatesCard(
                    snapshot = engineOnlySnapshot,
                    onCheckNow = {},
                    onDownloadAppApk = {},
                    onOpenReleasePage = {},
                    onOpenVerifiedApk = {},
                    onAutoCheckChanged = {},
                    onNotifyOnUpdatesChanged = {},
                    onChannelSelected = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Up to date").assertIsDisplayed()
        composeRule.onNodeWithText("You're up to date.").assertIsDisplayed()
        composeRule.onAllNodesWithText("Update available").assertCountEquals(0)
    }

    @Test
    fun `settings updates card blocks in-place update CTA and guides to fresh installation when signing key changed`() {
        var openedReleaseUrl: String? = null
        val migrationSnapshot = com.shrey.downloader.core.update.UpdateSnapshot(
            checkState = com.shrey.downloader.core.update.UpdateCheckState.UPDATE_AVAILABLE,
            lastCheckedAtMillis = 1_750_000_000_000L,
            engine = com.shrey.downloader.core.update.EngineUpdateStatus(
                installedVersion = "2026.11.23",
                lastKnownGoodVersion = "2026.11.23",
                installedEjsVersion = "0.9.0",
                installedPythonVersion = "3.12.11",
                installedQuickJsVersion = "2025-04-26"
            ),
            app = com.shrey.downloader.core.update.AppUpdateStatus(
                installedVersionName = "0.0.5-beta",
                installedVersionCode = 5L,
                latestVersionName = "1.0.0",
                latestVersionCode = 6L,
                latestTagName = "v1.0.0",
                updateAvailable = true,
                releaseNotes = "Requires a fresh installation due to a new production signing key.",
                releasePageUrl = "https://github.com/NoWayShub/Shrey/releases/tag/v1.0.0",
                apkDownloadUrl = "https://github.com/NoWayShub/Shrey/releases/download/v1.0.0/Shrey-v1.0.0.apk",
                apkFileName = "Shrey-v1.0.0.apk",
                apkSizeBytes = 250_000_000L,
                verificationError = com.shrey.downloader.core.update.ApkUpdateVerifier.FRESH_INSTALL_SIGNING_MIGRATION_MESSAGE,
                requiresFreshInstallForSigningChange = true
            )
        )

        composeRule.setContent {
            ShreyTheme {
                com.shrey.downloader.feature.settings.SettingsUpdatesCard(
                    snapshot = migrationSnapshot,
                    onCheckNow = {},
                    onDownloadAppApk = {},
                    onOpenReleasePage = { openedReleaseUrl = it },
                    onOpenVerifiedApk = {},
                    onAutoCheckChanged = {},
                    onNotifyOnUpdatesChanged = {},
                    onChannelSelected = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("fresh installation", substring = true, ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithTag("updates_open_release_for_fresh_install_button").assertIsDisplayed()
        composeRule.onAllNodesWithText("Download Update").assertCountEquals(0)
        composeRule.onAllNodesWithText("Install Update").assertCountEquals(0)

        composeRule.onNodeWithTag("updates_open_release_for_fresh_install_button").performClick()
        assertEquals("https://github.com/NoWayShub/Shrey/releases/tag/v1.0.0", openedReleaseUrl)
    }

    @Test
    fun `floating navigation dock never overlaps bottom home media preview controls`() {
        val destinations = listOf(
            ShreyNavDestination("home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
            ShreyNavDestination("downloads", "Downloads", Icons.Outlined.Download, Icons.Filled.Download),
            ShreyNavDestination("library", "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
            ShreyNavDestination("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)
        )
        val options = FormatSelectionMapper.buildOptions(sampleMedia, DownloadMode.VIDEO_AUDIO)

        composeRule.setContent {
            ShreyTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    androidx.compose.material3.Scaffold(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        contentWindowInsets = WindowInsets.navigationBars,
                        bottomBar = {
                            ShreyNavigationDock(
                                destinations = destinations,
                                selectedIndex = 0,
                                onSelectIndex = {}
                            )
                        }
                    ) { innerPadding ->
                        HomeScreenContent(
                            urlInput = sampleMedia.originalUrl,
                            uiState = HomeUiState.Ready(
                                media = sampleMedia,
                                selectedMode = DownloadMode.VIDEO_AUDIO,
                                selectedAudioFormat = AudioOutputFormat.ORIGINAL,
                                selectedThumbnailFormat = ThumbnailOutputFormat.ORIGINAL,
                                options = options,
                                selectedOption = options.firstOrNull(),
                                showTechnicalDetails = true
                            ),
                            engineState = readyEngine,
                            onUrlChanged = {},
                            onPasteClick = {},
                            onClearClick = {},
                            onAnalyzeClick = {},
                            onRetryEngine = {},
                            onModeSelected = {},
                            onOptionSelected = {},
                            onAudioFormatSelected = {},
                            onThumbnailFormatSelected = {},
                            onToggleTechnicalDetails = {},
                            onStartDownload = {},
                            onOpenDownloads = {},
                            onOpenSettings = {},
                            contentBottomPadding = innerPadding
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shrey_floating_bottom_bar").assertIsDisplayed()
        repeat(8) {
            composeRule.onNodeWithTag("home_scroll_container").performTouchInput {
                swipeUp(durationMillis = 120)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("start_download_button").assertIsDisplayed()

        val actionBounds = composeRule.onNodeWithTag("start_download_button").fetchSemanticsNode().boundsInRoot
        val bottomBarBounds = composeRule.onNodeWithTag("shrey_floating_bottom_bar").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected Home primary download CTA (bottom=${actionBounds.bottom}) to sit above floating dock (top=${bottomBarBounds.top})",
            actionBounds.bottom <= bottomBarBounds.top + 1f
        )
    }

    @Test
    fun `ambiguous url choice card prompts video vs playlist without auto-downloading`() {
        var choseVideo = false
        var chosePlaylist = false
        val classified = com.shrey.downloader.core.validation.MediaUrlClassifier.classify(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890abcdef"
        )

        composeRule.setContent {
            ShreyTheme {
                HomeScreenContent(
                    urlInput = classified.normalizedUrl,
                    uiState = HomeUiState.AmbiguousUrl(classified),
                    engineState = readyEngine,
                    onUrlChanged = {},
                    onPasteClick = {},
                    onClearClick = {},
                    onAnalyzeClick = {},
                    onRetryEngine = {},
                    onModeSelected = {},
                    onOptionSelected = {},
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = {},
                    onOpenDownloads = {},
                    onOpenSettings = {},
                    contentBottomPadding = PaddingValues(bottom = 124.dp),
                    onChooseAmbiguousVideo = { choseVideo = true },
                    onChooseAmbiguousPlaylist = { chosePlaylist = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ambiguous_url_card").assertIsDisplayed()
        composeRule.onNodeWithTag("ambiguous_choose_video_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("ambiguous_choose_playlist_button").performScrollTo().performClick()
        assertTrue(choseVideo)
        assertTrue(chosePlaylist)
    }

    @Test
    fun `playlist preview renders selection controls quality presets and starts batch download`() {
        var started = false
        var toggledId: String? = null
        val preview = com.shrey.downloader.domain.model.CollectionPreview(
            sourceType = com.shrey.downloader.domain.model.MediaSourceType.PLAYLIST,
            sourceUrl = "https://www.youtube.com/playlist?list=PLui12345678",
            canonicalId = "PLui12345678",
            title = "Kotlin Architecture Series",
            creator = "Android Lab",
            thumbnailUrl = null,
            declaredTotalCount = 3,
            entries = listOf(
                com.shrey.downloader.domain.model.CollectionEntry("v1", 1, "Episode 1", "https://www.youtube.com/watch?v=v1", 420L),
                com.shrey.downloader.domain.model.CollectionEntry("v2", 2, "Episode 2", "https://www.youtube.com/watch?v=v2", 510L),
                com.shrey.downloader.domain.model.CollectionEntry(
                    "v3", 3, "[Private video]", "https://www.youtube.com/watch?v=v3", null,
                    availability = com.shrey.downloader.domain.model.EntryAvailability.PRIVATE_OR_MEMBERS
                )
            ),
            hasMoreEntries = false,
            nextStartIndex = 4
        )

        composeRule.setContent {
            ShreyTheme {
                HomeScreenContent(
                    urlInput = preview.sourceUrl,
                    uiState = HomeUiState.PlaylistReady(
                        preview = preview,
                        selectedMediaIds = setOf("v1", "v2"),
                        qualityPreset = com.shrey.downloader.domain.model.BulkQualityPreset.P1080,
                        audioOutputFormat = AudioOutputFormat.M4A,
                        wifiOnly = true,
                        availableStorageBytes = 8_000_000_000L
                    ),
                    engineState = readyEngine,
                    onUrlChanged = {},
                    onPasteClick = {},
                    onClearClick = {},
                    onAnalyzeClick = {},
                    onRetryEngine = {},
                    onModeSelected = {},
                    onOptionSelected = {},
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = {},
                    onOpenDownloads = {},
                    onOpenSettings = {},
                    contentBottomPadding = PaddingValues(bottom = 124.dp),
                    onTogglePlaylistEntry = { toggledId = it },
                    onStartPlaylistBatch = { started = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playlist_preview_title").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_entry_v1").performScrollTo().performClick()
        assertEquals("v1", toggledId)
        composeRule.onNodeWithTag("start_playlist_download_button").performScrollTo().performClick()
        assertTrue(started)
    }

    @Test
    fun `channel preview requires explicit confirmation dialog before starting bulk download`() {
        var confirmed = false
        val classified = com.shrey.downloader.core.validation.MediaUrlClassifier.classify("https://www.youtube.com/@ChannelDemo")
        val preview = com.shrey.downloader.domain.model.CollectionPreview(
            sourceType = com.shrey.downloader.domain.model.MediaSourceType.CHANNEL,
            sourceUrl = "https://www.youtube.com/@ChannelDemo",
            canonicalId = "@ChannelDemo",
            title = "Channel Demo",
            creator = "Channel Demo",
            thumbnailUrl = null,
            declaredTotalCount = 12,
            entries = listOf(
                com.shrey.downloader.domain.model.CollectionEntry("c1", 1, "Video 1", "https://www.youtube.com/watch?v=c1", 300L),
                com.shrey.downloader.domain.model.CollectionEntry("c2", 2, "Video 2", "https://www.youtube.com/watch?v=c2", 400L)
            ),
            hasMoreEntries = true,
            nextStartIndex = 51
        )

        composeRule.setContent {
            var showDialog by remember { mutableStateOf(false) }
            ShreyTheme {
                HomeScreenContent(
                    urlInput = preview.sourceUrl,
                    uiState = HomeUiState.ChannelReady(
                        classified = classified,
                        preview = preview,
                        selectedTabs = setOf(com.shrey.downloader.domain.model.ChannelContentTab.VIDEOS),
                        scopePreset = com.shrey.downloader.domain.model.ChannelScopePreset.LATEST_10,
                        qualityPreset = com.shrey.downloader.domain.model.BulkQualityPreset.P720,
                        audioOutputFormat = AudioOutputFormat.M4A,
                        wifiOnly = true,
                        availableStorageBytes = 12_000_000_000L,
                        showConfirmDialog = showDialog
                    ),
                    engineState = readyEngine,
                    onUrlChanged = {},
                    onPasteClick = {},
                    onClearClick = {},
                    onAnalyzeClick = {},
                    onRetryEngine = {},
                    onModeSelected = {},
                    onOptionSelected = {},
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = {},
                    onOpenDownloads = {},
                    onOpenSettings = {},
                    contentBottomPadding = PaddingValues(bottom = 124.dp),
                    onRequestChannelConfirm = { showDialog = true },
                    onDismissChannelConfirm = { showDialog = false },
                    onConfirmChannelBatch = {
                        showDialog = false
                        confirmed = true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("channel_preview_title").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("channel_review_download_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Channel Download").assertIsDisplayed()
        composeRule.onNodeWithTag("channel_confirm_start_button").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun `downloads batch card shows overall progress bytes counter and expands individual items`() {
        var paused = false
        val batch = com.shrey.downloader.domain.model.DownloadBatch(
            batchId = "batch_1",
            sourceUrl = "https://www.youtube.com/playlist?list=PLbatch12345",
            canonicalId = "PLbatch12345",
            sourceType = com.shrey.downloader.domain.model.MediaSourceType.PLAYLIST,
            displayName = "Design Talks Playlist",
            creator = "Design Conf",
            thumbnailUrl = null,
            status = com.shrey.downloader.domain.model.BatchStatus.ACTIVE,
            qualityPreset = com.shrey.downloader.domain.model.BulkQualityPreset.P1080,
            downloadMode = DownloadMode.VIDEO_AUDIO,
            audioOutputFormat = AudioOutputFormat.M4A,
            wifiOnly = true,
            discoveredCount = 5,
            selectedCount = 5,
            completedCount = 2,
            failedCount = 1,
            skippedCount = 0,
            activeCount = 1,
            totalBytesDownloaded = 94_000_000L,
            checkpointNextIndex = 6,
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_100_000L
        )
        val items = listOf(
            com.shrey.downloader.domain.model.BatchItem(
                itemId = "bi_1", batchId = "batch_1", downloadId = "d1", mediaId = "v1", position = 1,
                title = "Talk One", sourceUrl = "https://www.youtube.com/watch?v=v1", thumbnailUrl = null,
                durationSeconds = 300L, tab = null, status = com.shrey.downloader.domain.model.BatchItemStatus.COMPLETED,
                progressPercent = 100f, downloadedBytes = 47_000_000L, totalBytes = 47_000_000L,
                speedText = null, etaSeconds = null, destinationUri = "content://media/1",
                outputDisplayName = "Talk One.mp4", mimeType = "video/mp4", errorMessage = null,
                technicalError = null, retryCount = 0, updatedAt = 1_700_000_050_000L
            ),
            com.shrey.downloader.domain.model.BatchItem(
                itemId = "bi_2", batchId = "batch_1", downloadId = "d2", mediaId = "v2", position = 2,
                title = "Talk Two", sourceUrl = "https://www.youtube.com/watch?v=v2", thumbnailUrl = null,
                durationSeconds = 360L, tab = null, status = com.shrey.downloader.domain.model.BatchItemStatus.ACTIVE,
                progressPercent = 54f, downloadedBytes = 25_000_000L, totalBytes = 47_000_000L,
                speedText = "4.2 MiB/s", etaSeconds = 6L, destinationUri = null,
                outputDisplayName = null, mimeType = null, errorMessage = null,
                technicalError = null, retryCount = 0, updatedAt = 1_700_000_080_000L
            )
        )

        composeRule.setContent {
            ShreyTheme {
                DownloadsScreenContent(
                    state = DownloadsUiState(
                        batches = listOf(com.shrey.downloader.domain.model.BatchWithItems(batch, items))
                    ),
                    onCancel = {},
                    onRetry = {},
                    onRemoveHistory = {},
                    onDeleteFile = {},
                    onOpenFile = {},
                    onShareFile = {},
                    contentBottomPadding = PaddingValues(bottom = 124.dp),
                    onPauseBatch = { paused = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("batch_card_batch_1").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_progress_label_batch_1").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_bytes_batch_1").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_item_bi_1").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_item_bi_2").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_pause_batch_1").performClick()
        assertTrue(paused)
    }

    @Test
    fun `media preview supports multi-select subtitles deselect zero-selected off clear all and manual vs auto`() {
        val captionedMedia = sampleMedia.copy(
            liveStatus = "post_live",
            manualSubtitles = listOf(
                com.shrey.downloader.domain.model.SubtitleTrack("en", "English", isAutoGenerated = false, listOf("vtt", "srt")),
                com.shrey.downloader.domain.model.SubtitleTrack("es", "Spanish", isAutoGenerated = false, listOf("vtt")),
                com.shrey.downloader.domain.model.SubtitleTrack("fr", "French", isAutoGenerated = false, listOf("vtt"))
            ),
            automaticSubtitles = listOf(
                com.shrey.downloader.domain.model.SubtitleTrack("en-orig", "English (Original)", isAutoGenerated = true, listOf("vtt")),
                com.shrey.downloader.domain.model.SubtitleTrack("hi", "Hindi", isAutoGenerated = true, listOf("vtt"))
            )
        )
        var selectedMode = com.shrey.downloader.domain.model.SubtitleMode.OFF
        var selectedLangs: List<String> = emptyList()

        composeRule.setContent {
            var subMode by remember { mutableStateOf(com.shrey.downloader.domain.model.SubtitleMode.OFF) }
            var subLangs by remember { mutableStateOf<List<String>>(emptyList()) }
            val options = FormatSelectionMapper.buildOptions(captionedMedia, DownloadMode.VIDEO_AUDIO)

            ShreyTheme {
                MediaPreviewCard(
                    state = HomeUiState.Ready(
                        media = captionedMedia,
                        selectedMode = DownloadMode.VIDEO_AUDIO,
                        selectedAudioFormat = AudioOutputFormat.ORIGINAL,
                        selectedThumbnailFormat = ThumbnailOutputFormat.ORIGINAL,
                        options = options,
                        selectedOption = options.firstOrNull(),
                        subtitleMode = subMode,
                        selectedSubtitleLangs = subLangs
                    ),
                    onModeSelected = {},
                    onOptionSelected = {},
                    onAudioFormatSelected = {},
                    onThumbnailFormatSelected = {},
                    onToggleTechnicalDetails = {},
                    onStartDownload = {},
                    onOpenDownloads = {},
                    onSubtitleModeSelected = { mode ->
                        subMode = mode
                        selectedMode = mode
                        val available = when (mode) {
                            com.shrey.downloader.domain.model.SubtitleMode.MANUAL -> captionedMedia.manualSubtitles.map { it.languageCode }.toSet()
                            com.shrey.downloader.domain.model.SubtitleMode.AUTO -> captionedMedia.automaticSubtitles.map { it.languageCode }.toSet()
                            com.shrey.downloader.domain.model.SubtitleMode.OFF -> emptySet()
                        }
                        subLangs = subLangs.filter { it in available }
                        selectedLangs = subLangs
                    },
                    onToggleSubtitleLanguage = { lang ->
                        subLangs = if (lang in subLangs) subLangs - lang else subLangs + lang
                        selectedLangs = subLangs
                    },
                    onClearAllSubtitles = {
                        subLangs = emptyList()
                        selectedLangs = emptyList()
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Post-Live").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("subtitle_selector_section").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("subtitle_mode_manual").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(com.shrey.downloader.domain.model.SubtitleMode.MANUAL, selectedMode)
        assertEquals(emptyList<String>(), selectedLangs)

        composeRule.onNodeWithTag("subtitle_lang_en").performScrollTo().performClick()
        composeRule.onNodeWithTag("subtitle_lang_es").performScrollTo().performClick()
        composeRule.onNodeWithTag("subtitle_lang_fr").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("en", "es", "fr"), selectedLangs)

        composeRule.onNodeWithTag("subtitle_lang_es").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("en", "fr"), selectedLangs)

        composeRule.onNodeWithTag("subtitle_clear_all").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selectedLangs)

        composeRule.onNodeWithTag("subtitle_mode_auto").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(com.shrey.downloader.domain.model.SubtitleMode.AUTO, selectedMode)
        composeRule.onNodeWithTag("subtitle_lang_en-orig").performScrollTo().performClick()
        composeRule.onNodeWithTag("subtitle_lang_hi").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("en-orig", "hi"), selectedLangs)
    }

    @Test
    fun `downloads screen exposes clear history and overflow confirmed delete file`() {
        var clearedHistory = false
        var deletedId: String? = null
        val completedItem = DownloadItem(
            id = "dl_hist_1",
            sourceUrl = "https://youtube.com/watch?v=hist1",
            title = "Completed History Video",
            creator = "Creator",
            thumbnailUrl = null,
            selectedFormatId = "18",
            formatSelector = "18",
            qualityLabel = "360p",
            mode = DownloadMode.VIDEO_AUDIO,
            outputContainer = "mp4",
            audioOutputFormat = AudioOutputFormat.ORIGINAL,
            thumbnailOutputFormat = ThumbnailOutputFormat.ORIGINAL,
            requiresMerge = false,
            stage = DownloadStage.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 8_000_000L,
            totalBytes = 8_000_000L,
            speedText = null,
            etaSeconds = null,
            statusMessage = "Saved",
            destinationTreeUri = null,
            destinationUri = "content://media/external/video/media/99",
            outputDisplayName = "Completed History Video.mp4",
            mimeType = "video/mp4",
            createdAt = 1_700_000_000_000L,
            startedAt = 1_700_000_001_000L,
            completedAt = 1_700_000_010_000L,
            lastError = null,
            technicalError = null,
            retryCount = 0
        )

        composeRule.setContent {
            ShreyTheme {
                DownloadsScreenContent(
                    state = DownloadsUiState(completed = listOf(completedItem)),
                    onCancel = {},
                    onRetry = {},
                    onRemoveHistory = {},
                    onDeleteFile = { deletedId = it },
                    onOpenFile = {},
                    onShareFile = {},
                    onClearHistory = { clearedHistory = true },
                    contentBottomPadding = PaddingValues(bottom = 124.dp)
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("downloads_clear_history_button").assertIsDisplayed().performClick()
        assertTrue(clearedHistory)

        composeRule.onNodeWithTag("download_menu_dl_hist_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("download_delete_dl_hist_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete file from device?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_file_button").performClick()
        assertEquals("dl_hist_1", deletedId)
    }

    @Test
    fun `library screen supports tap to open overflow hide hidden recovery unhide and confirmed delete`() {
        var openedId: String? = null
        var hiddenId: String? = null
        var unhiddenId: String? = null
        var deletedId: String? = null
        val savedItem = DownloadItem(
            id = "lib_1",
            sourceUrl = "https://youtube.com/watch?v=lib1",
            title = "Library Documentary",
            creator = "Archive",
            thumbnailUrl = null,
            selectedFormatId = "137+140",
            formatSelector = "137+140",
            qualityLabel = "1080p",
            mode = DownloadMode.VIDEO_AUDIO,
            outputContainer = "mp4",
            audioOutputFormat = AudioOutputFormat.ORIGINAL,
            thumbnailOutputFormat = ThumbnailOutputFormat.ORIGINAL,
            requiresMerge = true,
            stage = DownloadStage.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 42_000_000L,
            totalBytes = 42_000_000L,
            speedText = null,
            etaSeconds = null,
            statusMessage = "Saved",
            destinationTreeUri = null,
            destinationUri = "content://media/external/video/media/77",
            outputDisplayName = "Library Documentary.mp4",
            mimeType = "video/mp4",
            createdAt = 1_700_000_000_000L,
            startedAt = 1_700_000_001_000L,
            completedAt = 1_700_000_010_000L,
            lastError = null,
            technicalError = null,
            retryCount = 0
        )
        val hiddenEntry = com.shrey.downloader.feature.library.LibraryMediaEntry(
            item = savedItem.copy(id = "lib_hidden", title = "Hidden Podcast", hiddenFromLibrary = true),
            isAccessible = true
        )

        composeRule.setContent {
            var showHidden by remember { mutableStateOf(false) }
            ShreyTheme {
                LibraryScreenContent(
                    state = LibraryUiState(
                        entries = listOf(com.shrey.downloader.feature.library.LibraryMediaEntry(savedItem, isAccessible = true)),
                        hiddenEntries = listOf(hiddenEntry),
                        showHiddenItems = showHidden,
                        totalVisibleCount = 1,
                        videoCount = 1
                    ),
                    onFilterSelected = {},
                    onOpen = { openedId = it.id },
                    onShare = {},
                    onRemoveRecord = {},
                    onDeleteFile = { deletedId = it },
                    onHideItem = { hiddenId = it },
                    onUnhideItem = { unhiddenId = it },
                    onToggleShowHidden = { showHidden = !showHidden },
                    contentBottomPadding = PaddingValues(bottom = 124.dp)
                )
            }
        }

        composeRule.waitForIdle()
        // Tap card directly to Open
        composeRule.onNodeWithTag("library_card_lib_1").assertIsDisplayed().performClick()
        assertEquals("lib_1", openedId)

        // Open overflow menu -> Hide from Library
        composeRule.onNodeWithTag("library_menu_lib_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_hide_lib_1").performClick()
        assertEquals("lib_1", hiddenId)

        // Expand hidden items and verify Unhide recovery
        composeRule.onNodeWithTag("library_toggle_hidden_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_hidden_section_header").assertIsDisplayed()
        composeRule.onNodeWithTag("library_unhide_lib_hidden").assertIsDisplayed().performClick()
        assertEquals("lib_hidden", unhiddenId)

        // Open overflow menu -> Delete File requires explicit confirmation
        composeRule.onNodeWithTag("library_menu_lib_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_delete_lib_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete file from device?").assertIsDisplayed()
        composeRule.onNodeWithTag("library_confirm_delete_file_button").performClick()
        assertEquals("lib_1", deletedId)
    }
}
