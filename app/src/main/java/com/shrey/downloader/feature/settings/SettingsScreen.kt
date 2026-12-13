package com.shrey.downloader.feature.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyFrostedHeaderLayout
import com.shrey.downloader.core.design.ShreyGlassFilterBar
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySectionHeader
import com.shrey.downloader.core.design.ShreySegmentedControl
import com.shrey.downloader.core.design.ShreySelectableChip
import com.shrey.downloader.core.design.ShreySettingsRow
import com.shrey.downloader.core.design.ShreySettingsToggleRow
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.diagnostics.ShreyPerfMonitor
import com.shrey.downloader.core.update.UpdateChannel
import com.shrey.downloader.core.update.UpdateSnapshot
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DefaultVideoQuality
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.EngineState
import com.shrey.downloader.domain.model.GlassEffectMode
import com.shrey.downloader.domain.model.ShreySettings
import com.shrey.downloader.domain.model.ThemeMode
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance

private const val SHREY_OFFICIAL_WEBSITE_URL = "https://nowayshub.github.io/Shrey/"
private const val SHREY_GITHUB_REPO_URL = "https://github.com/NoWayShub/Shrey"
private const val SHREY_GITHUB_RELEASES_URL = "https://github.com/NoWayShub/Shrey/releases"

enum class SettingsSection(val label: String) {
    DOWNLOADS("Downloads"),
    EXPERIENCE("Experience"),
    UPDATES("Updates"),
    ABOUT("About")
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenAbout: () -> Unit,
    onOpenLicenses: () -> Unit,
    contentBottomPadding: PaddingValues? = null,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val updateSnapshot by viewModel.updateSnapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = DocumentFile.fromTreeUri(context, treeUri)?.name ?: "Custom Folder"
            viewModel.setCustomDestination(treeUri.toString(), label)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasOsNotificationPermission by remember {
        mutableStateOf(hasPostNotificationsPermission(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOsNotificationPermission = hasPostNotificationsPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openAppNotificationSettings: () -> Unit = remember(context) {
        {
            val notificationIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            val fallbackIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            runCatching {
                context.startActivity(notificationIntent)
            }.onFailure {
                runCatching { context.startActivity(fallbackIntent) }.onFailure {
                    Toast.makeText(context, "Unable to open notification settings", Toast.LENGTH_SHORT).show()
                }
            }
            Unit
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasOsNotificationPermission = granted || hasPostNotificationsPermission(context)
        viewModel.setNotificationsEnabled(granted)
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val activity = context.findHostActivity()
            val canShowSystemDialog = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            if (!canShowSystemDialog) {
                openAppNotificationSettings()
            }
        }
    }

    SettingsScreenContent(
        settings = settings,
        engineState = engineState,
        updateSnapshot = updateSnapshot,
        onThemeSelected = viewModel::setThemeMode,
        onGlassModeSelected = viewModel::setGlassEffectMode,
        onDefaultModeSelected = viewModel::setDefaultDownloadMode,
        onDefaultVideoQualitySelected = viewModel::setDefaultVideoQuality,
        onDefaultAudioFormatSelected = viewModel::setDefaultAudioFormat,
        onChooseFolder = { folderPicker.launch(null) },
        onResetFolder = { viewModel.setCustomDestination(null, null) },
        onAllowMobileDataChanged = viewModel::setAllowMobileData,
        onHapticsChanged = viewModel::setHapticsEnabled,
        onNotificationsChanged = { enable ->
            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (hasPostNotificationsPermission(context)) {
                    hasOsNotificationPermission = true
                    viewModel.setNotificationsEnabled(true)
                } else {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                viewModel.setNotificationsEnabled(enable)
            }
        },
        notificationPermissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasOsNotificationPermission,
        onOpenNotificationSettings = openAppNotificationSettings,
        onRetryEngine = viewModel::retryEngineInit,
        onCheckUpdatesNow = viewModel::checkForUpdatesNow,
        onDownloadAppApk = viewModel::downloadAndVerifyAppUpdate,
        onOpenReleasePage = { url ->
            runCatching {
                context.startActivity(viewModel.apkUpdateVerifier.buildReleasePageIntent(url))
            }.onFailure {
                Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
            }
        },
        onOpenVerifiedApk = { uriString ->
            runCatching {
                context.startActivity(viewModel.apkUpdateVerifier.buildOpenVerifiedApkIntent(uriString))
            }.onFailure {
                Toast.makeText(
                    context,
                    "Update saved in Downloads/Shrey. Open it from Files to install.",
                    Toast.LENGTH_LONG
                ).show()
            }
        },
        onAutoCheckUpdatesChanged = viewModel::setAutoCheckUpdates,
        onAutoInstallEngineChanged = viewModel::setAutoInstallEngineUpdates,
        onNotifyOnUpdatesChanged = viewModel::setNotifyOnUpdates,
        onUpdateChannelSelected = viewModel::setUpdateChannel,
        onOpenLicenses = onOpenLicenses,
        onOpenAbout = onOpenAbout,
        contentBottomPadding = effectiveBottomPadding,
        modifier = modifier
    )
}

@Composable
fun SettingsScreenContent(
    settings: ShreySettings,
    @Suppress("UNUSED_PARAMETER") engineState: EngineState = EngineState.Idle,
    onThemeSelected: (ThemeMode) -> Unit,
    @Suppress("UNUSED_PARAMETER") onGlassModeSelected: (GlassEffectMode) -> Unit = {},
    onDefaultModeSelected: (DownloadMode) -> Unit,
    onDefaultVideoQualitySelected: (DefaultVideoQuality) -> Unit,
    onDefaultAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onChooseFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onAllowMobileDataChanged: (Boolean) -> Unit,
    onHapticsChanged: (Boolean) -> Unit,
    onNotificationsChanged: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") onRetryEngine: () -> Unit = {},
    onOpenLicenses: () -> Unit,
    onOpenAbout: () -> Unit,
    contentBottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    updateSnapshot: UpdateSnapshot? = null,
    onCheckUpdatesNow: () -> Unit = {},
    onDownloadAppApk: () -> Unit = {},
    onOpenReleasePage: (String) -> Unit = {},
    onOpenVerifiedApk: (String) -> Unit = {},
    onAutoCheckUpdatesChanged: (Boolean) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onAutoInstallEngineChanged: (Boolean) -> Unit = {},
    onNotifyOnUpdatesChanged: (Boolean) -> Unit = {},
    onUpdateChannelSelected: (UpdateChannel) -> Unit = {},
    initialSection: SettingsSection = SettingsSection.DOWNLOADS,
    notificationPermissionMissing: Boolean = false,
    onOpenNotificationSettings: () -> Unit = {}
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val bottomScrollClearance = rememberShreyBottomScrollClearance(contentBottomPadding)

    var selectedSection by rememberSaveable { mutableStateOf(initialSection) }

    // Independent scroll positions per Settings section so returning to any tab restores cleanly
    val downloadsListState = rememberLazyListState()
    val experienceListState = rememberLazyListState()
    val updatesListState = rememberLazyListState()
    val aboutListState = rememberLazyListState()

    val activeListState = when (selectedSection) {
        SettingsSection.DOWNLOADS -> downloadsListState
        SettingsSection.EXPERIENCE -> experienceListState
        SettingsSection.UPDATES -> updatesListState
        SettingsSection.ABOUT -> aboutListState
    }

    LaunchedEffect(selectedSection) {
        ShreyPerfMonitor.markActiveSection("settings:${selectedSection.name.lowercase()}")
    }

    ShreyFrostedHeaderLayout(
        listState = activeListState,
        estimatedHeaderHeight = 136.dp,
        modifier = modifier,
        headerContent = {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Downloads, appearance & app updates",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            ShreyGlassFilterBar(
                items = SettingsSection.entries,
                selectedItem = selectedSection,
                labelFor = { it.label },
                onSelect = { section ->
                    if (section != selectedSection) {
                        selectedSection = section
                    }
                },
                testTagPrefix = "settings_tab"
            )
        }
    ) { topContentPadding ->
        AnimatedContent(
            targetState = selectedSection,
            transitionSpec = {
                if (reducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                }
            },
            contentAlignment = Alignment.TopCenter,
            label = "settings_section_transition",
            modifier = Modifier.fillMaxSize()
        ) { section ->
            when (section) {
                SettingsSection.DOWNLOADS -> DownloadsSettingsSection(
                    listState = downloadsListState,
                    settings = settings,
                    topContentPadding = topContentPadding,
                    bottomScrollClearance = bottomScrollClearance,
                    onDefaultModeSelected = onDefaultModeSelected,
                    onDefaultVideoQualitySelected = onDefaultVideoQualitySelected,
                    onDefaultAudioFormatSelected = onDefaultAudioFormatSelected,
                    onChooseFolder = onChooseFolder,
                    onResetFolder = onResetFolder,
                    onAllowMobileDataChanged = onAllowMobileDataChanged
                )

                SettingsSection.EXPERIENCE -> ExperienceSettingsSection(
                    listState = experienceListState,
                    settings = settings,
                    topContentPadding = topContentPadding,
                    bottomScrollClearance = bottomScrollClearance,
                    onThemeSelected = onThemeSelected,
                    onNotificationsChanged = onNotificationsChanged,
                    onHapticsChanged = onHapticsChanged,
                    notificationPermissionMissing = notificationPermissionMissing,
                    onOpenNotificationSettings = onOpenNotificationSettings
                )

                SettingsSection.UPDATES -> UpdatesSettingsSection(
                    listState = updatesListState,
                    updateSnapshot = updateSnapshot,
                    topContentPadding = topContentPadding,
                    bottomScrollClearance = bottomScrollClearance,
                    onCheckUpdatesNow = onCheckUpdatesNow,
                    onDownloadAppApk = onDownloadAppApk,
                    onOpenReleasePage = onOpenReleasePage,
                    onOpenVerifiedApk = onOpenVerifiedApk,
                    onAutoCheckUpdatesChanged = onAutoCheckUpdatesChanged,
                    onNotifyOnUpdatesChanged = onNotifyOnUpdatesChanged,
                    onUpdateChannelSelected = onUpdateChannelSelected
                )

                SettingsSection.ABOUT -> AboutSettingsSection(
                    listState = aboutListState,
                    topContentPadding = topContentPadding,
                    bottomScrollClearance = bottomScrollClearance,
                    onOpenAbout = onOpenAbout,
                    onOpenReleasePage = onOpenReleasePage,
                    onOpenLicenses = onOpenLicenses
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsSettingsSection(
    listState: LazyListState,
    settings: ShreySettings,
    topContentPadding: Dp,
    bottomScrollClearance: Dp,
    onDefaultModeSelected: (DownloadMode) -> Unit,
    onDefaultVideoQualitySelected: (DefaultVideoQuality) -> Unit,
    onDefaultAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onChooseFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onAllowMobileDataChanged: (Boolean) -> Unit
) {
    val palette = ShreyThemeTokens.palette
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("settings_scroll_container"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = topContentPadding,
            bottom = bottomScrollClearance
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings_downloads_card", contentType = "card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                contentPadding = PaddingValues(16.dp)
            ) {
                SettingSubLabel("Default Mode")
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DownloadMode.entries.forEach { mode ->
                        ShreySelectableChip(
                            label = mode.label,
                            selected = settings.defaultDownloadMode == mode,
                            onClick = { onDefaultModeSelected(mode) },
                            testTag = "default_mode_${mode.name.lowercase()}"
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.divider)
                Spacer(Modifier.height(12.dp))

                SettingSubLabel("Preferred Video Quality")
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DefaultVideoQuality.entries.forEach { quality ->
                        ShreySelectableChip(
                            label = quality.label,
                            selected = settings.defaultVideoQuality == quality,
                            onClick = { onDefaultVideoQualitySelected(quality) },
                            testTag = "default_quality_${quality.name.lowercase()}"
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.divider)
                Spacer(Modifier.height(12.dp))

                SettingSubLabel("Default Audio Format")
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioOutputFormat.entries.forEach { fmt ->
                        ShreySelectableChip(
                            label = fmt.label,
                            selected = settings.defaultAudioFormat == fmt,
                            onClick = { onDefaultAudioFormatSelected(fmt) },
                            testTag = "default_audio_${fmt.name.lowercase()}"
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.divider)
                Spacer(Modifier.height(12.dp))

                SettingSubLabel("Download Location")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (settings.customDestinationUri != null) {
                        settings.customDestinationLabel ?: "Custom Folder"
                    } else {
                        "Default device folders (Movies/Shrey, Music/Shrey, Pictures/Shrey)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShreySecondaryButton(
                        text = "Choose Folder",
                        leadingIcon = Icons.Outlined.FolderOpen,
                        onClick = onChooseFolder,
                        height = 42.dp,
                        horizontalPadding = 12.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("choose_folder_button")
                    )
                    if (settings.customDestinationUri != null) {
                        ShreySecondaryButton(
                            text = "Use Default",
                            onClick = onResetFolder,
                            contentColor = palette.textSecondary,
                            height = 42.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.testTag("reset_folder_button")
                        )
                    }
                }
            }
        }

        item(key = "settings_mobile_data_card", contentType = "toggle_card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                ShreySettingsToggleRow(
                    icon = Icons.Outlined.SignalCellularAlt,
                    title = "Download over mobile data",
                    subtitle = "Allow transfers when not connected to Wi-Fi",
                    checked = settings.allowMobileData,
                    onCheckedChange = onAllowMobileDataChanged,
                    testTag = "toggle_mobile_data"
                )
            }
        }
    }
}

@Composable
private fun ExperienceSettingsSection(
    listState: LazyListState,
    settings: ShreySettings,
    topContentPadding: Dp,
    bottomScrollClearance: Dp,
    onThemeSelected: (ThemeMode) -> Unit,
    onNotificationsChanged: (Boolean) -> Unit,
    onHapticsChanged: (Boolean) -> Unit,
    notificationPermissionMissing: Boolean = false,
    onOpenNotificationSettings: () -> Unit = {}
) {
    val palette = ShreyThemeTokens.palette
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("settings_scroll_container"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = topContentPadding,
            bottom = bottomScrollClearance
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings_appearance_card", contentType = "card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                contentPadding = PaddingValues(16.dp)
            ) {
                SettingSubLabel("Appearance")
                Spacer(Modifier.height(8.dp))
                ShreySegmentedControl(
                    items = ThemeMode.entries,
                    selectedItem = settings.themeMode,
                    labelFor = { it.label },
                    onSelect = onThemeSelected,
                    testTagPrefix = "theme",
                    itemHeight = 40.dp
                )
            }
        }

        item(key = "settings_feedback_card", contentType = "toggle_card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                ShreySettingsToggleRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Download notifications",
                    subtitle = if (notificationPermissionMissing) {
                        "Permission disabled in Android settings"
                    } else {
                        "Show progress and completion alerts"
                    },
                    checked = settings.notificationsEnabled && !notificationPermissionMissing,
                    onCheckedChange = onNotificationsChanged,
                    testTag = "toggle_notifications"
                )
                if (notificationPermissionMissing) {
                    HorizontalDivider(
                        color = palette.divider,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    ShreySettingsRow(
                        icon = Icons.Outlined.Notifications,
                        title = "Android notification settings",
                        subtitle = "Enable alerts for download progress and completion",
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.testTag("open_android_notification_settings")
                    )
                }
                HorizontalDivider(
                    color = palette.divider,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ShreySettingsToggleRow(
                    icon = Icons.Outlined.Vibration,
                    title = "Haptic feedback",
                    subtitle = "Subtle tactile response during interactions",
                    checked = settings.hapticsEnabled,
                    onCheckedChange = onHapticsChanged,
                    testTag = "toggle_haptics"
                )
            }
        }
    }
}

private fun hasPostNotificationsPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
private fun UpdatesSettingsSection(
    listState: LazyListState,
    updateSnapshot: UpdateSnapshot?,
    topContentPadding: Dp,
    bottomScrollClearance: Dp,
    onCheckUpdatesNow: () -> Unit,
    onDownloadAppApk: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onOpenVerifiedApk: (String) -> Unit,
    onAutoCheckUpdatesChanged: (Boolean) -> Unit,
    onNotifyOnUpdatesChanged: (Boolean) -> Unit,
    onUpdateChannelSelected: (UpdateChannel) -> Unit
) {
    val palette = ShreyThemeTokens.palette
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("settings_scroll_container"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = topContentPadding,
            bottom = bottomScrollClearance
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (updateSnapshot != null) {
            item(key = "settings_updates_card", contentType = "updates_card") {
                SettingsUpdatesCard(
                    snapshot = updateSnapshot,
                    onCheckNow = onCheckUpdatesNow,
                    onDownloadAppApk = onDownloadAppApk,
                    onOpenReleasePage = onOpenReleasePage,
                    onOpenVerifiedApk = onOpenVerifiedApk,
                    onAutoCheckChanged = onAutoCheckUpdatesChanged,
                    onNotifyOnUpdatesChanged = onNotifyOnUpdatesChanged,
                    onChannelSelected = onUpdateChannelSelected
                )
            }
        } else {
            item(key = "settings_updates_fallback_card", contentType = "updates_card") {
                ShreySurfaceCard(
                    tone = ShreyCardTone.Elevated,
                    contentPadding = PaddingValues(16.dp),
                    modifier = Modifier.testTag("settings_updates_card")
                ) {
                    Text(
                        text = "Shrey",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Installed version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    ShreySecondaryButton(
                        text = "Check for Updates",
                        leadingIcon = Icons.Outlined.Refresh,
                        onClick = onCheckUpdatesNow,
                        height = 42.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("updates_check_now_button")
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSettingsSection(
    listState: LazyListState,
    topContentPadding: Dp,
    bottomScrollClearance: Dp,
    onOpenAbout: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onOpenLicenses: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("settings_scroll_container"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = topContentPadding,
            bottom = bottomScrollClearance
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings_about_card", contentType = "about_card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                ShreySettingsRow(
                    icon = Icons.Outlined.Info,
                    title = "About Shrey",
                    subtitle = "Version ${BuildConfig.VERSION_NAME}",
                    onClick = onOpenAbout,
                    modifier = Modifier.testTag("settings_about_row")
                )
                HorizontalDivider(
                    color = palette.divider,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ShreySettingsRow(
                    icon = Icons.Outlined.Language,
                    title = "Official Website",
                    subtitle = "nowayshub.github.io/Shrey",
                    onClick = { onOpenReleasePage(SHREY_OFFICIAL_WEBSITE_URL) },
                    modifier = Modifier.testTag("settings_website_row")
                )
                HorizontalDivider(
                    color = palette.divider,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ShreySettingsRow(
                    icon = Icons.Outlined.Code,
                    title = "GitHub Repository",
                    subtitle = "github.com/NoWayShub/Shrey",
                    onClick = { onOpenReleasePage(SHREY_GITHUB_REPO_URL) },
                    modifier = Modifier.testTag("settings_github_row")
                )
                HorizontalDivider(
                    color = palette.divider,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ShreySettingsRow(
                    icon = Icons.Outlined.NewReleases,
                    title = "Releases",
                    subtitle = "View official Shrey releases",
                    onClick = { onOpenReleasePage(SHREY_GITHUB_RELEASES_URL) },
                    modifier = Modifier.testTag("settings_releases_row")
                )
                HorizontalDivider(
                    color = palette.divider,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ShreySettingsRow(
                    icon = Icons.Outlined.Description,
                    title = "Licenses & Acknowledgements",
                    subtitle = "Open-source software notices",
                    onClick = onOpenLicenses,
                    modifier = Modifier.testTag("settings_licenses_row")
                )
            }
        }

        item(key = "settings_privacy_card", contentType = "info_card") {
            ShreySurfaceCard(
                tone = ShreyCardTone.Tonal,
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.testTag("settings_privacy_summary_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = palette.textSecondary
                    )
                    ShreySectionHeader(title = "Privacy & Responsible Use")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Shrey is completely local-first with no accounts, analytics, or remote tracking. Only download media you own, have permission to save, or are permitted to access for offline personal use.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun SettingSubLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = ShreyThemeTokens.palette.textSecondary
    )
}
