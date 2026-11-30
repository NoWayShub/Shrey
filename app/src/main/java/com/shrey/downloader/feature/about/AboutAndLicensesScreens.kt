package com.shrey.downloader.feature.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreySectionHeader
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val scroll = rememberScrollState()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = statusBarTop + 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SubScreenTopBar(title = "About Shrey", onBack = onBack)

            ShreySurfaceCard(
                tone = ShreyCardTone.Elevated,
                elevation = ShreyElevation.raised,
                contentPadding = PaddingValues(20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                    Text(
                        text = "Shrey",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} · Native Android",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Shrey is a local-first native Android media downloader designed around clarity, speed, and restraint. Inspect available qualities, save videos, audio tracks, playlists, and channels directly to your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }

            ShreySectionHeader(title = "Privacy")
            ShreySurfaceCard(tone = ShreyCardTone.Elevated) {
                Text(
                    text = "Shrey includes no accounts, cloud relays, analytics SDKs, or tracking telemetry. All media inspection, format conversion, and storage happen directly on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }

            ShreySectionHeader(title = "Responsible Use")
            ShreySurfaceCard(tone = ShreyCardTone.Elevated) {
                Text(
                    text = "Shrey is intended exclusively for media you own or have permission to save. It does not bypass DRM, paywalls, private authentication gates, or regional restrictions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }
    }
}

private data class LicenseNotice(
    val name: String,
    val license: String,
    val notes: String
)

private val shreyLicenses = listOf(
    LicenseNotice(
        name = "yt-dlp",
        license = "The Unlicense (Public Domain)",
        notes = "Core media metadata extraction and stream downloader."
    ),
    LicenseNotice(
        name = "youtubedl-android (library & ffmpeg)",
        license = "GNU General Public License v3.0 (GPL-3.0)",
        notes = "Android wrapper bundling Python runtime, yt-dlp, and FFmpeg binaries. Distribution of APKs containing GPLv3 components requires complying with GPLv3 source-availability obligations."
    ),
    LicenseNotice(
        name = "FFmpeg",
        license = "LGPL v2.1+ / GPL v2+ (depending on build configuration)",
        notes = "Local stream muxing and audio transcoding (M4A, MP3, Opus)."
    ),
    LicenseNotice(
        name = "Jetpack Compose, AndroidX, Room, DataStore, Navigation",
        license = "Apache License 2.0",
        notes = "Official Android UI, persistence, lifecycle, and navigation libraries."
    ),
    LicenseNotice(
        name = "Coil & OkHttp",
        license = "Apache License 2.0",
        notes = "Memory-aware thumbnail loading and TLS-verified HTTP client."
    ),
    LicenseNotice(
        name = "Outfit, Plus Jakarta Sans & JetBrains Mono",
        license = "SIL Open Font License 1.1",
        notes = "Bundled typography assets."
    )
)

@Composable
fun LicensesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val scroll = rememberScrollState()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = statusBarTop + 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SubScreenTopBar(title = "Licenses & Acknowledgements", onBack = onBack)

            ShreySurfaceCard(tone = ShreyCardTone.Elevated) {
                shreyLicenses.forEachIndexed { index, notice ->
                    if (index > 0) {
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = palette.divider)
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(
                        text = notice.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = notice.license,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = notice.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SubScreenTopBar(
    title: String,
    onBack: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShreyIconButton(
            icon = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "Navigate back",
            onClick = onBack,
            elevated = true,
            modifier = Modifier.testTag("subscreen_back_button")
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = palette.textPrimary
        )
    }
}
