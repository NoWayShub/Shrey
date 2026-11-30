package com.shrey.downloader.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.LocalShreyGlassBackdrop
import com.shrey.downloader.core.design.ShreyBottomBarDefaults
import com.shrey.downloader.core.design.ShreyMotion
import com.shrey.downloader.core.design.ShreyNavDestination
import com.shrey.downloader.core.design.ShreyNavigationDock
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberShreyGlassBackdropState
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
import com.shrey.downloader.feature.settings.SettingsScreen
import com.shrey.downloader.feature.settings.SettingsViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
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
    val showBottomBar = isTopLevelRoute && !isKeyboardVisible && !isInMediaDetail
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
    val useGlassDock = ShreyPerfDebugConfig.glassDockEnabled
    val glassBackdropState = rememberShreyGlassBackdropState(enabled = useGlassDock)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backgroundPrimary)
    ) {
        CompositionLocalProvider(LocalShreyGlassBackdrop provides glassBackdropState) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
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
                        ShreyNavigationDock(
                            destinations = destinations,
                            selectedIndex = currentPage,
                            onSelectIndex = navigateToTab,
                            pagePositionProvider = pagePositionProvider,
                            modifier = Modifier.onSizeChanged { size ->
                                if (size.height > 0) {
                                    measuredBottomBarHeightPx = size.height
                                }
                            }
                        )
                    }
                }
            ) { innerPadding ->
                val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val measuredBottomBarHeight = with(density) { measuredBottomBarHeightPx.toDp() }
                val scaffoldBottom = innerPadding.calculateBottomPadding()
                val resolvedBottomPadding = if (showBottomBar) {
                    maxOf(
                        scaffoldBottom,
                        measuredBottomBarHeight,
                        ShreyBottomBarDefaults.MinBarHeight + navBarBottom
                    )
                } else {
                    maxOf(scaffoldBottom, navBarBottom)
                }
                val effectiveBottomPadding = remember(resolvedBottomPadding) {
                    PaddingValues(bottom = resolvedBottomPadding)
                }
                val dockStripHeightPx = remember(resolvedBottomPadding, density) {
                    with(density) {
                        maxOf(resolvedBottomPadding + 24.dp, 116.dp).roundToPx()
                    }
                }

                CompositionLocalProvider(LocalShreyBottomBarPadding provides effectiveBottomPadding) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shreyGlassBackdropSource(
                                state = glassBackdropState,
                                active = useGlassDock && showBottomBar,
                                stripHeightPx = dockStripHeightPx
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
                                        onGoHome = { navigateToTab(TAB_INDEX_HOME) }
                                    )

                                    TAB_INDEX_LIBRARY -> LibraryScreen(
                                        viewModel = libraryViewModel,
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
        }
    }
}
