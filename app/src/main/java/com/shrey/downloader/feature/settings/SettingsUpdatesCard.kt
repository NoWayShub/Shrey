package com.shrey.downloader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shrey.downloader.core.design.ShreyActionButton
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyProgressBar
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySegmentedControl
import com.shrey.downloader.core.design.ShreySettingsToggleRow
import com.shrey.downloader.core.design.ShreyStatusPill
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.update.UpdateChannel
import com.shrey.downloader.core.update.UpdateCheckState
import com.shrey.downloader.core.update.UpdateSnapshot
import com.shrey.downloader.core.utilities.Formatters

/**
 * Consumer-focused Updates card presenting ONLY Shrey Android app version and release status.
 * Internal extraction engine and native bundler details are intentionally omitted from the UI.
 */
@Composable
fun SettingsUpdatesCard(
    snapshot: UpdateSnapshot,
    onCheckNow: () -> Unit,
    onDownloadAppApk: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onOpenVerifiedApk: (String) -> Unit,
    onAutoCheckChanged: (Boolean) -> Unit,
    onNotifyOnUpdatesChanged: (Boolean) -> Unit,
    onChannelSelected: (UpdateChannel) -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") onAutoInstallEngineChanged: (Boolean) -> Unit = {}
) {
    val palette = ShreyThemeTokens.palette
    var showReleaseNotesDialog by remember { mutableStateOf(false) }

    val app = snapshot.app
    val releaseUrl = app.releasePageUrl ?: "https://github.com/NoWayShub/Shrey/releases"
    val isChecking = snapshot.checkState == UpdateCheckState.CHECKING
    val isFailed = snapshot.checkState == UpdateCheckState.FAILED
    val hasAppUpdate = app.updateAvailable && !isFailed
    val hasChecked = snapshot.lastCheckedAtMillis != null && !isChecking && !isFailed

    val (badgeLabel, badgeFg, badgeBg) = when {
        isChecking -> Triple("Checking…", palette.accent, palette.accentSoft)
        isFailed -> Triple("Check failed", palette.statusError, palette.statusErrorSoft)
        hasAppUpdate -> Triple("Update available", palette.accent, palette.accentSoft)
        hasChecked -> Triple("Up to date", palette.statusSuccess, palette.statusSuccessSoft)
        else -> Triple("Ready", palette.textSecondary, palette.surfaceTinted)
    }

    val statusHeadline = when {
        isChecking -> "Checking for Shrey updates…"
        isFailed -> "Couldn't check for updates right now."
        hasAppUpdate -> {
            val latest = app.latestVersionName ?: app.latestTagName ?: "A new version"
            val sizeSuffix = app.apkSizeBytes?.takeIf { it > 0L }
                ?.let { " · ${Formatters.formatBytes(it)}" }.orEmpty()
            "Shrey $latest is available$sizeSuffix"
        }
        hasChecked -> "You're up to date."
        else -> "Check for the latest version of Shrey."
    }

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        modifier = modifier.testTag("settings_updates_card"),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        // App Version & Status Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shrey",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Version ${app.installedVersionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                ShreyStatusPill(
                    text = badgeLabel,
                    textColor = badgeFg,
                    backgroundColor = badgeBg,
                    modifier = Modifier.testTag("updates_status_badge")
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = statusHeadline,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFailed) palette.statusError else palette.textSecondary,
                modifier = Modifier.testTag("updates_app_status_message")
            )

            // APK download progress / verification banner
            if (app.isDownloadingApk) {
                Spacer(Modifier.height(12.dp))
                ShreyProgressBar(
                    progressFraction = app.apkDownloadProgress ?: 0f,
                    indeterminate = app.apkDownloadProgress == null
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = app.verificationStatusMessage ?: "Downloading Shrey update…",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            } else if (!app.verificationError.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = app.verificationError,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.statusError
                )
            } else if (!app.verificationStatusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = app.verificationStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.statusSuccess
                )
            }

            Spacer(Modifier.height(14.dp))

            // Primary App Update CTA when an update is ready or verified
            if (hasAppUpdate && app.requiresFreshInstallForSigningChange) {
                ShreyActionButton(
                    text = "Open Release Page",
                    leadingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                    useAccentFill = true,
                    onClick = { onOpenReleasePage(releaseUrl) },
                    height = 48.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("updates_open_release_for_fresh_install_button")
                )
                Spacer(Modifier.height(8.dp))
            } else if (app.verifiedApkUri != null) {
                ShreyActionButton(
                    text = "Install Update",
                    leadingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                    useAccentFill = true,
                    onClick = { onOpenVerifiedApk(app.verifiedApkUri) },
                    height = 48.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("updates_install_apk_button")
                )
                Spacer(Modifier.height(8.dp))
            } else if (hasAppUpdate && !app.apkDownloadUrl.isNullOrBlank()) {
                ShreyActionButton(
                    text = if (app.isDownloadingApk) "Downloading…" else "Download Update",
                    leadingIcon = Icons.Outlined.Download,
                    enabled = !app.isDownloadingApk,
                    loading = app.isDownloadingApk,
                    useAccentFill = true,
                    onClick = onDownloadAppApk,
                    height = 48.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("updates_download_apk_button")
                )
                Spacer(Modifier.height(8.dp))
            }

            // Secondary row: Check for Updates + Release Notes (when notes/update exist)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShreySecondaryButton(
                    text = if (isChecking) "Checking…" else "Check for Updates",
                    leadingIcon = Icons.Outlined.Refresh,
                    enabled = !isChecking,
                    onClick = onCheckNow,
                    height = 42.dp,
                    horizontalPadding = 12.dp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("updates_check_now_button")
                )
                if (hasAppUpdate || !app.releaseNotes.isNullOrBlank()) {
                    ShreySecondaryButton(
                        text = "Release Notes",
                        leadingIcon = Icons.Outlined.Description,
                        onClick = { showReleaseNotesDialog = true },
                        contentColor = palette.textSecondary,
                        height = 42.dp,
                        horizontalPadding = 12.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("updates_release_notes_button")
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = palette.divider)
            Spacer(Modifier.height(12.dp))

            Text(
                text = "Release Channel",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            ShreySegmentedControl(
                items = UpdateChannel.entries,
                selectedItem = snapshot.preferences.channel,
                labelFor = { it.label },
                onSelect = onChannelSelected,
                testTagPrefix = "update_channel",
                itemHeight = 38.dp
            )
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(
            color = palette.divider,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        ShreySettingsToggleRow(
            title = "Daily update checks",
            subtitle = "Check once a day for new Shrey releases",
            checked = snapshot.preferences.autoCheckEnabled,
            onCheckedChange = onAutoCheckChanged,
            testTag = "toggle_auto_check_updates"
        )
        HorizontalDivider(
            color = palette.divider,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        ShreySettingsToggleRow(
            title = "Update notifications",
            subtitle = "Notify when a new version of Shrey is available",
            checked = snapshot.preferences.notifyOnUpdates,
            onCheckedChange = onNotifyOnUpdatesChanged,
            testTag = "toggle_update_notifications"
        )
    }

    if (showReleaseNotesDialog) {
        AlertDialog(
            onDismissRequest = { showReleaseNotesDialog = false },
            title = {
                Text(app.latestTagName?.let { "Shrey $it" } ?: "Shrey Release Notes")
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = app.releaseNotes?.takeIf { it.isNotBlank() }
                            ?: "No release notes available yet. Tap Check for Updates or open the official Releases page.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReleaseNotesDialog = false
                        onOpenReleasePage(releaseUrl)
                    }
                ) {
                    Text("Open Releases")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReleaseNotesDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}
