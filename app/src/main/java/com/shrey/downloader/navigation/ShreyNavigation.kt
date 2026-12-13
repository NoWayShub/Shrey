package com.shrey.downloader.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.LocalShreyGlassBackdrop
import com.shrey.downloader.core.design.LocalShreyGlassOverlayHost
import com.shrey.downloader.core.design.ShreyBackdropCaptureMode
import com.shrey.downloader.core.design.ShreyBottomBarDefaults
import com.shrey.downloader.core.design.ShreyGlassOverlayHost
import com.shrey.downloader.core.design.ShreyMotion
import com.shrey.downloader.core.design.ShreyNavDestination
import com.shrey.downloader.core.design.ShreyNavigationDock
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberShreyGlassBackdropState
import com.shrey.downloader.core.design.rememberShreyGlassOverlayHostState
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.shreyGlassBackdropSource
import com.shrey.downloader.core.design.shreyStudioCanvas
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import com.shrey.downloader.core.diagnostics.ShreyPerfMonitor
import com.shrey.downloader.feature.about.AboutScreen
import com.shrey.downloader.feature.about.LicensesScreen
import com.shrey.downloader.feature.downloads.DownloadsScreen
import com.shrey.downloader.feature.downloads.DownloadsViewModel
import com.shrey.downloader.feature.home.HomeScreen
import com.shrey.downloader.feature.home.HomeUiState
import com.shrey.downloader.feature.home.HomeViewModel
import com.shrey.downloader.feature.library.LibraryScreen
import com.shrey.downloader.feature.library.LibraryViewModel
import com.shrey.downloader.feature.player.AudioPlayerViewModel
import com.shrey.downloader.feature.player.NowPlayingSheet
import com.shrey.downloader.feature.player.ShreyMiniPlayerBar
import com.shrey.downloader.feature.settings.SettingsScreen
import com.shrey.downloader.feature.settings.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object MainTabsRoute
@Serializable data object AboutRoute
@Serializable data object LicensesRoute

const val TAB_INDEX_HOME = 0
const val TAB_INDEX_DOWNLOADS = 1
const val TAB_INDEX_LIBRARY = 2
const val TAB_INDEX_SETTINGS = 3
const val MAIN_TAB_COUNT = 4

/**
 * Provides the exact, synchronously measured [Scaffold] bottom bar + navigation bar inset to all
 * top-level screens without capturing changing layout values inside [NavHost]'s graph builder lambda.
 */
val LocalShreyBottomBarPadding = compositionLocalOf { PaddingValues(0.dp) }

/**
 * Computes reliable scrollable bottom clearance that accounts for the floating navigation dock
 * height, the Android system gesture / 3-button navigation bar inset, and clean breathing room
 * so no scrollable content is ever obscured by the floating dock.
 */
@Composable
fun rememberShreyBottomScrollClearance(
    contentBottomPadding: PaddingValues,
    extraSpacing: Dp = ShreyBottomBarDefaults.ExtraScrollClearance
): Dp {
    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0
    val providedBottom = contentBottomPadding.calculateBottomPadding()
    return if (isKeyboardVisible) {
        maxOf(providedBottom, navBarBottom) + 12.dp
    } else {
        maxOf(providedBottom, ShreyBottomBarDefaults.MinBarHeight + navBarBottom) + extraSpacing
    }
}

@Composable
fun ShreyAppRoot(
    homeViewModel: HomeViewModel,
    downloadsViewModel: DownloadsViewModel,
    libraryViewModel: LibraryViewModel,
    settingsViewModel: SettingsViewModel,
    audioPlayerViewModel: AudioPlayerViewModel? = null,
    navigationTabRequests: SharedFlow<Int>? = null,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    // Narrow distinct streams prevent ShreyAppRoot from recomposing on download progress ticks
    // or Home text/format changes.
    val inProgressCount by remember(downloadsViewModel) {
        downloadsViewModel.uiState
            .map { it.inProgressCount }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0)

    val isHomeDetailActive by remember(homeViewModel) {
        homeViewModel.uiState
            .map { state ->
                state is HomeUiState.Ready ||
                    state is HomeUiState.PlaylistReady ||
                    state is HomeUiState.ChannelReady
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    // Narrow boolean streams ensure 80ms audio playback ticks never recompose ShreyAppRoot or the dock.
    val hasActiveAudioTrack by remember(audioPlayerViewModel) {
        audioPlayerViewModel?.playbackState
            ?.map { it.hasActiveTrack }
            ?.distinctUntilChanged()
            ?: flowOf(false)
    }.collectAsStateWithLifecycle(initialValue = false)

    val isNowPlayingExpanded by remember(audioPlayerViewModel) {
        audioPlayerViewModel?.isNowPlayingExpanded ?: flowOf(false)
    }.collectAsStateWithLifecycle(initialValue = false)

    // Ensure expanded state resets cleanly if playback is cleared externally (e.g. notification or deletion)
    LaunchedEffect(hasActiveAudioTrack, audioPlayerViewModel) {
        if (!hasActiveAudioTrack) {
            audioPlayerViewModel?.closeNowPlaying()
        }
    }

    val pagerState = rememberPagerState(
        initialPage = TAB_INDEX_HOME,
        pageCount = { MAIN_TAB_COUNT }
    )
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current

    val isTopLevelRoute = currentDestination == null ||
        currentDestination.hasRoute<MainTabsRoute>()

    val currentPage by remember(pagerState) {
        derivedStateOf { pagerState.currentPage }
    }
    val isInMediaDetail = currentPage == TAB_INDEX_HOME && isHomeDetailActive

    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboard = remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0
    // Keep the refractive glass dock and floating mini-player visible across all top-level tabs
    // including Home's Video / Playlist / Channel detail views.
    val showBottomBar = isTopLevelRoute && !isKeyboardVisible
    var measuredBottomBarHeightPx by remember { mutableIntStateOf(0) }

    val navigateToTab = remember(pagerState, coroutineScope, reducedMotion, navController, dismissKeyboard) {
        { targetIndex: Int ->
            val clamped = targetIndex.coerceIn(0, MAIN_TAB_COUNT - 1)
            dismissKeyboard()
            if (navController.currentDestination?.hasRoute<MainTabsRoute>() != true) {
                navController.popBackStack(MainTabsRoute, inclusive = false)
            }
            coroutineScope.launch {
                if (reducedMotion) {
                    pagerState.scrollToPage(clamped)
                } else {
                    pagerState.animateScrollToPage(
                        page = clamped,
                        animationSpec = ShreyMotion.pageSpring
                    )
                }
            }
            Unit
        }
    }

    // Clear input focus and dismiss the IME whenever leaving Home (via swipe or tab selection)
    // so HorizontalPager's kept-alive Home page never holds focus on Downloads, Library, or Settings.
    LaunchedEffect(pagerState, dismissKeyboard) {
        snapshotFlow { pagerState.currentPage to pagerState.targetPage }
            .distinctUntilChanged()
            .collect { (settledPage, targetPage) ->
                if (settledPage != TAB_INDEX_HOME || targetPage != TAB_INDEX_HOME) {
                    dismissKeyboard()
                }
            }
    }

    // Dismiss keyboard when entering full-screen media detail or secondary routes
    LaunchedEffect(isInMediaDetail, isTopLevelRoute, dismissKeyboard) {
        if (isInMediaDetail || !isTopLevelRoute) {
            dismissKeyboard()
        }
    }

    // Automatically bring user to Home when an external link is shared into Shrey
    LaunchedEffect(homeViewModel) {
        homeViewModel.incomingShareEvents.collect {
            navigateToTab(TAB_INDEX_HOME)
        }
    }

    // Route notification taps (e.g., ongoing/completed/failed download notifications) directly to the target tab
    LaunchedEffect(navigationTabRequests, audioPlayerViewModel) {
        navigationTabRequests?.collect { targetTab ->
            audioPlayerViewModel?.closeNowPlaying()
            navigateToTab(targetTab)
        }
    }

    // Debug-only active screen attribution for ShreyPerf logcat diagnostics
    LaunchedEffect(currentPage, isInMediaDetail) {
        val section = when {
            isInMediaDetail -> "home_detail"
            currentPage == TAB_INDEX_HOME -> "home"
            currentPage == TAB_INDEX_DOWNLOADS -> "downloads"
            currentPage == TAB_INDEX_LIBRARY -> "library"
            currentPage == TAB_INDEX_SETTINGS -> "settings"
            else -> "tab_$currentPage"
        }
        ShreyPerfMonitor.markActiveSection(section)
    }

    val destinations = remember(inProgressCount) {
        listOf(
            ShreyNavDestination(
                id = "home",
                label = "Home",
                icon = Icons.Outlined.Home,
                selectedIcon = Icons.Filled.Home
            ),
            ShreyNavDestination(
                id = "downloads",
                label = "Downloads",
                icon = Icons.Outlined.Download,
                selectedIcon = Icons.Filled.Download,
                badgeCount = inProgressCount
            ),
            ShreyNavDestination(
                id = "library",
                label = "Library",
                icon = Icons.Outlined.VideoLibrary,
                selectedIcon = Icons.Filled.VideoLibrary
            ),
            ShreyNavDestination(
                id = "settings",
                label = "Settings",
                icon = Icons.Outlined.Settings,
                selectedIcon = Icons.Filled.Settings
            )
        )
    }

    // Deferred reader so pager swipe frames NEVER trigger ShreyAppRoot recomposition
    val pagePositionProvider = remember(pagerState) {
        {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (MAIN_TAB_COUNT - 1).toFloat())
        }
    }

    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val context = LocalContext.current
    val loadedSettings by settingsViewModel.loadedSettings.collectAsStateWithLifecycle()
    val useGlassDock = ShreyPerfDebugConfig.glassDockEnabled
    val glassBackdropState = rememberShreyGlassBackdropState(enabled = useGlassDock)
    val glassOverlayHostState = rememberShreyGlassOverlayHostState()
    val isGlassOverlayBackdropNeeded = glassOverlayHostState.isBackdropNeeded

    LaunchedEffect(currentPage, isNowPlayingExpanded) {
        if (glassOverlayHostState.isOverlayVisible) {
            glassOverlayHostState.dismissActive()
        }
    }

    // First-launch Android 13+ (API 33+) notification permission prompt (once per fresh install,
    // only after initial UI settles and never over active playback or another modal overlay).
    var showFirstLaunchNotificationDialog by remember { mutableStateOf(false) }
    val firstLaunchNotificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        settingsViewModel.setNotificationsEnabled(granted)
    }

    val canShowFirstLaunchPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        loadedSettings != null &&
        loadedSettings?.notificationPermissionPrompted == false &&
        isTopLevelRoute &&
        !isInMediaDetail &&
        !hasActiveAudioTrack &&
        !isNowPlayingExpanded &&
        !isGlassOverlayBackdropNeeded &&
        !isKeyboardVisible

    LaunchedEffect(canShowFirstLaunchPrompt) {
        if (!canShowFirstLaunchPrompt) return@LaunchedEffect
        val alreadyGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (alreadyGranted) {
            settingsViewModel.markNotificationPermissionPrompted()
            return@LaunchedEffect
        }
        delay(550L)
        showFirstLaunchNotificationDialog = true
    }

    // Single unified expand/minimize driver (0f = minimized mini-player, 1f = full-screen player)
    val playerExpandProgress = remember { Animatable(0f) }
    var pendingDismissVelocity by remember { mutableFloatStateOf(0f) }
    var rootHeightPx by remember { mutableIntStateOf(1) }
    val dismissVelocityThresholdPx = remember(density) { with(density) { 780.dp.toPx() } }

    val isPlayerInTree by remember {
        derivedStateOf { playerExpandProgress.value > 0.004f }
    }
    val isPlayerFullyOpaque by remember {
        derivedStateOf { playerExpandProgress.value >= 0.99f }
    }

    LaunchedEffect(isNowPlayingExpanded, hasActiveAudioTrack, reducedMotion) {
        val target = if (isNowPlayingExpanded && hasActiveAudioTrack) 1f else 0f
        if (reducedMotion) {
            pendingDismissVelocity = 0f
            playerExpandProgress.snapTo(target)
        } else if (target == 1f) {
            pendingDismissVelocity = 0f
            playerExpandProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = 360f
                )
            )
        } else {
            val initialVel = pendingDismissVelocity
            pendingDismissVelocity = 0f
            playerExpandProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.95f,
                    stiffness = 430f
                ),
                initialVelocity = initialVel
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backgroundPrimary)
            .onSizeChanged { size ->
                if (size.height > 0) {
                    rootHeightPx = size.height
                }
            }
    ) {
        CompositionLocalProvider(
            LocalShreyGlassBackdrop provides glassBackdropState,
            LocalShreyGlassOverlayHost provides glassOverlayHostState
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = playerExpandProgress.value
                        if (!reducedMotion && p > 0.004f) {
                            val sc = 1f - 0.024f * p
                            scaleX = sc
                            scaleY = sc
                        }
                    },
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.navigationBars,
                bottomBar = {
                    AnimatedVisibility(
                        visible = showBottomBar,
                        enter = if (reducedMotion) {
                            EnterTransition.None
                        } else {
                            fadeIn(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                                slideInVertically(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)) { it / 2 }
                        },
                        exit = if (reducedMotion) {
                            ExitTransition.None
                        } else {
                            fadeOut(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                                slideOutVertically(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) { it / 2 }
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight()
                                .onSizeChanged { size ->
                                    if (size.height > 0) {
                                        measuredBottomBarHeightPx = size.height
                                    }
                                }
                        ) {
                            if (audioPlayerViewModel != null) {
                                AnimatedVisibility(
                                    visible = hasActiveAudioTrack,
                                    enter = if (reducedMotion) {
                                        EnterTransition.None
                                    } else {
                                        fadeIn(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                                            slideInVertically(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)) { it / 2 }
                                    },
                                    exit = if (reducedMotion) {
                                        ExitTransition.None
                                    } else {
                                        fadeOut(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                                            slideOutVertically(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) { it / 2 }
                                    }
                                ) {
                                    ShreyMiniPlayerHost(
                                        viewModel = audioPlayerViewModel,
                                        modifier = Modifier.graphicsLayer {
                                            val p = playerExpandProgress.value
                                            alpha = (1f - (p / 0.28f)).coerceIn(0f, 1f)
                                        }
                                    )
                                }
                            }
                            ShreyNavigationDock(
                                destinations = destinations,
                                selectedIndex = currentPage,
                                onSelectIndex = navigateToTab,
                                pagePositionProvider = pagePositionProvider
                            )
                        }
                    }
                }
            ) { innerPadding ->
                val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val measuredBottomBarHeight = with(density) { measuredBottomBarHeightPx.toDp() }
                val scaffoldBottom = innerPadding.calculateBottomPadding()
                val minCombinedBarHeight = ShreyBottomBarDefaults.MinBarHeight +
                    if (hasActiveAudioTrack) 68.dp else 0.dp
                val resolvedBottomPadding = if (showBottomBar) {
                    maxOf(
                        scaffoldBottom,
                        measuredBottomBarHeight,
                        minCombinedBarHeight + navBarBottom
                    )
                } else {
                    maxOf(scaffoldBottom, navBarBottom)
                }
                val effectiveBottomPadding = remember(resolvedBottomPadding) {
                    PaddingValues(bottom = resolvedBottomPadding)
                }
                val dockStripHeightPx = remember(resolvedBottomPadding, hasActiveAudioTrack, density) {
                    with(density) {
                        val minStrip = if (hasActiveAudioTrack) 204.dp else 116.dp
                        maxOf(resolvedBottomPadding + 28.dp, minStrip).roundToPx()
                    }
                }

                CompositionLocalProvider(LocalShreyBottomBarPadding provides effectiveBottomPadding) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shreyGlassBackdropSource(
                                state = glassBackdropState,
                                active = useGlassDock && showBottomBar && !(hasActiveAudioTrack && isPlayerFullyOpaque),
                                stripHeightPx = dockStripHeightPx,
                                captureMode = ShreyBackdropCaptureMode.BOTTOM_STRIP,
                                overlayActive = isGlassOverlayBackdropNeeded
                            )
                            .shreyStudioCanvas(palette)
                            .imePadding()
                    ) {
                    NavHost(
                        navController = navController,
                        startDestination = MainTabsRoute,
                        enterTransition = {
                            if (reducedMotion) {
                                EnterTransition.None
                            } else {
                                fadeIn(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)) +
                                    slideInHorizontally(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)) { it / 14 }
                            }
                        },
                        exitTransition = {
                            if (reducedMotion) {
                                ExitTransition.None
                            } else {
                                fadeOut(ShreyMotion.standardTween(ShreyMotion.FastDurationMs))
                            }
                        },
                        popEnterTransition = {
                            if (reducedMotion) {
                                EnterTransition.None
                            } else {
                                fadeIn(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs))
                            }
                        },
                        popExitTransition = {
                            if (reducedMotion) {
                                ExitTransition.None
                            } else {
                                fadeOut(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                                    slideOutHorizontally(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)) { it / 12 }
                            }
                        }
                    ) {
                        composable<MainTabsRoute> {
                            // Registered lowest-to-highest priority (LIFO):
                            // 1) Tab back -> Home, 2) Close media detail, 3) Dismiss open IME first.
                            BackHandler(enabled = !isInMediaDetail && currentPage != TAB_INDEX_HOME) {
                                navigateToTab(TAB_INDEX_HOME)
                            }

                            BackHandler(enabled = isInMediaDetail) {
                                homeViewModel.dismissDetail()
                            }

                            BackHandler(enabled = isKeyboardVisible) {
                                dismissKeyboard()
                            }

                            HorizontalPager(
                                state = pagerState,
                                beyondViewportPageCount = 1,
                                userScrollEnabled = !isKeyboardVisible && !isInMediaDetail,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("shrey_main_pager")
                            ) { page ->
                                when (page) {
                                    TAB_INDEX_HOME -> HomeScreen(
                                        viewModel = homeViewModel,
                                        onOpenDownloads = { navigateToTab(TAB_INDEX_DOWNLOADS) },
                                        onOpenSettings = { navigateToTab(TAB_INDEX_SETTINGS) }
                                    )

                                    TAB_INDEX_DOWNLOADS -> DownloadsScreen(
                                        viewModel = downloadsViewModel,
                                        audioPlayerViewModel = audioPlayerViewModel,
                                        onGoHome = { navigateToTab(TAB_INDEX_HOME) }
                                    )

                                    TAB_INDEX_LIBRARY -> LibraryScreen(
                                        viewModel = libraryViewModel,
                                        audioPlayerViewModel = audioPlayerViewModel,
                                        onGoHome = { navigateToTab(TAB_INDEX_HOME) }
                                    )

                                    TAB_INDEX_SETTINGS -> SettingsScreen(
                                        viewModel = settingsViewModel,
                                        onOpenAbout = { navController.navigate(AboutRoute) },
                                        onOpenLicenses = { navController.navigate(LicensesRoute) }
                                    )
                                }
                            }
                        }

                        composable<AboutRoute> {
                            AboutScreen(onBack = { navController.popBackStack() })
                        }

                        composable<LicensesRoute> {
                            LicensesScreen(onBack = { navController.popBackStack() })
                        }
                    }
                    }
                }
            }

            // Same-window glass dropdown host: renders Library & Downloads 3-dot menus in the
            // same Window/HardwareRenderer as glassBackdropState for real GPU blur & refraction.
            ShreyGlassOverlayHost(
                state = glassOverlayHostState,
                modifier = Modifier.fillMaxSize()
            )
        }

        val shouldMountPlayer = audioPlayerViewModel != null &&
            hasActiveAudioTrack &&
            (isNowPlayingExpanded || isPlayerInTree)

        if (shouldMountPlayer && audioPlayerViewModel != null) {
            // Subtle spatial dim behind the player as it expands/minimizes
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = (playerExpandProgress.value * 0.42f).coerceIn(0f, 0.42f)
                    }
                    .background(Color.Black)
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = playerExpandProgress.value.coerceIn(0f, 1f)
                        val inv = 1f - p
                        val h = rootHeightPx.toFloat().coerceAtLeast(1f)
                        translationY = inv * h * 0.86f
                        val sc = 0.92f + 0.08f * p
                        scaleX = sc
                        scaleY = sc
                        transformOrigin = TransformOrigin(0.5f, 0.88f)
                        alpha = (p / 0.22f).coerceIn(0f, 1f)
                        if (inv > 0.004f) {
                            val cornerPx = (inv * 32f).dp.toPx()
                            shape = RoundedCornerShape(cornerPx)
                            clip = true
                        } else {
                            clip = false
                        }
                    }
            ) {
                ShreyNowPlayingHost(
                    viewModel = audioPlayerViewModel,
                    isBackEnabled = isNowPlayingExpanded,
                    onMinimizeDragStart = {
                        coroutineScope.launch { playerExpandProgress.stop() }
                    },
                    onMinimizeDragDelta = { deltaPx, sheetHeightPx ->
                        val effectiveH = maxOf(sheetHeightPx, rootHeightPx.toFloat(), 1f)
                        val next = (playerExpandProgress.value - (deltaPx / effectiveH)).coerceIn(0f, 1f)
                        coroutineScope.launch { playerExpandProgress.snapTo(next) }
                    },
                    onMinimizeDragStopped = { velocityPxPerSec, sheetHeightPx ->
                        val effectiveH = maxOf(sheetHeightPx, rootHeightPx.toFloat(), 1f)
                        val draggedDownFrac = 1f - playerExpandProgress.value
                        val shouldDismiss = draggedDownFrac > 0.22f ||
                            (velocityPxPerSec > dismissVelocityThresholdPx && draggedDownFrac > 0.03f)
                        if (shouldDismiss) {
                            haptics.tap()
                            pendingDismissVelocity = (-velocityPxPerSec / effectiveH).coerceIn(-6.5f, 0f)
                            audioPlayerViewModel.closeNowPlaying()
                        } else {
                            coroutineScope.launch {
                                if (reducedMotion) {
                                    playerExpandProgress.snapTo(1f)
                                } else {
                                    playerExpandProgress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = spring(
                                            dampingRatio = 0.86f,
                                            stiffness = 420f
                                        ),
                                        initialVelocity = (-velocityPxPerSec / effectiveH).coerceIn(0f, 4f)
                                    )
                                }
                            }
                        }
                    }
                )
            }
        }

        if (showFirstLaunchNotificationDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AlertDialog(
                onDismissRequest = {
                    showFirstLaunchNotificationDialog = false
                    settingsViewModel.markNotificationPermissionPrompted()
                },
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = palette.textPrimary
                    )
                },
                title = {
                    Text(
                        text = "Allow download notifications?",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                },
                text = {
                    Text(
                        text = "Shrey uses notifications to show download progress and let you know when files finish. Downloads still work normally if you skip.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showFirstLaunchNotificationDialog = false
                            settingsViewModel.markNotificationPermissionPrompted()
                            firstLaunchNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryAction,
                            contentColor = palette.primaryActionContent
                        ),
                        modifier = Modifier.testTag("first_launch_notif_allow")
                    ) {
                        Text("Allow")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showFirstLaunchNotificationDialog = false
                            settingsViewModel.markNotificationPermissionPrompted()
                        },
                        modifier = Modifier.testTag("first_launch_notif_skip")
                    ) {
                        Text("Not now", color = palette.textSecondary)
                    }
                },
                containerColor = palette.surfaceElevated,
                shape = RoundedCornerShape(24.dp)
            )
        }
    }
}

@Composable
private fun ShreyMiniPlayerHost(
    viewModel: AudioPlayerViewModel,
    modifier: Modifier = Modifier
) {
    ShreyMiniPlayerBar(
        playbackStateFlow = viewModel.playbackState,
        onExpand = viewModel::openNowPlaying,
        onTogglePlayPause = viewModel::togglePlayPause,
        onSkipNext = viewModel::skipNext,
        onSkipPrevious = viewModel::skipPrevious,
        modifier = modifier
    )
}

@Composable
private fun ShreyNowPlayingHost(
    viewModel: AudioPlayerViewModel,
    isBackEnabled: Boolean,
    onMinimizeDragStart: () -> Unit,
    onMinimizeDragDelta: (deltaPx: Float, sheetHeightPx: Float) -> Unit,
    onMinimizeDragStopped: (velocityPxPerSec: Float, sheetHeightPx: Float) -> Unit
) {
    NowPlayingSheet(
        playbackStateFlow = viewModel.playbackState,
        onCollapse = viewModel::closeNowPlaying,
        onTogglePlayPause = viewModel::togglePlayPause,
        onSkipNext = viewModel::skipNext,
        onSkipPrevious = viewModel::skipPrevious,
        onSeekTo = viewModel::seekTo,
        onToggleRepeat = viewModel::toggleRepeatMode,
        onToggleShuffle = viewModel::toggleShuffle,
        onPlayQueueIndex = viewModel::playQueueIndex,
        onRemoveFromQueue = viewModel::removeFromQueue,
        onClearQueue = viewModel::clearQueue,
        onDismissError = viewModel::dismissError,
        isBackEnabled = isBackEnabled,
        onMinimizeDragStart = onMinimizeDragStart,
        onMinimizeDragDelta = onMinimizeDragDelta,
        onMinimizeDragStopped = onMinimizeDragStopped
    )
}
