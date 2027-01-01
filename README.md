<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="128" alt="Shrey Logo" />

# Shrey

**Open-source Android media downloader powered by yt-dlp and FFmpeg.**

Download videos, playlists, channels, audio tracks, subtitles, and thumbnails directly on your device with no accounts, tracking, or relay servers.

<p>
  <a href="https://github.com/NoWayShub/Shrey/releases"><img src="https://img.shields.io/github/v/release/NoWayShub/Shrey?include_prereleases&label=Release" alt="Latest Release" /></a>
  <a href="https://www.android.com/"><img src="https://img.shields.io/badge/Android-10%2B%20(API%2029--36)-3DDC84?logo=android&logoColor=white" alt="Android 10+" /></a>
  <a href="https://kotlinlang.org/"><img src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/NoWayShub/Shrey" alt="License" /></a>
</p>

[Features](#features) | [Download](#download) | [Installation](#installation) | [Build](#build) | [FAQ](#faq) | [Contributing](#contributing) | [Website](https://shreydownloader.vercel.app/)

</div>

---

## Features

- **On-Device Metadata & Format Inspection:** Inspects available resolutions (up to 4K / 2160p), codecs, frame rates, bitrates, and stream sizes locally using embedded `yt-dlp`.
- **Four Download Modes:**
  - **Video + Audio:** Direct combined streams or adaptive video + audio stream merging via FFmpeg (`mp4`).
  - **Audio Only:** Original stream extraction or FFmpeg transcoding to `M4A`, `MP3`, or `Opus` with embedded metadata.
  - **Video Only:** Isolated video stream downloads without audio muxing.
  - **Thumbnail Only:** Source thumbnail downloads with optional `JPG` or `PNG` conversion.
- **Subtitles & Offline Synchronized Lyrics:** Supports manual and auto-generated multi-language subtitle tracks (`SRT`/`VTT`/`LRC`), sidecar storage, and synchronized offline lyrics playback in **Shrey Music**.
- **Shrey Music Player:** Integrated background audio playback via AndroidX Media3 (`ExoPlayer` / `MediaSessionService`) with queue management, lockscreen media controls, mini player bar, and synchronized lyrics view.
- **Playlists & Channel Bulk Downloads:** Paginated `--flat-playlist` discovery (`50` entries per chunk) for playlists and YouTube channels (`Videos`, `Shorts`, and `Completed Streams` tabs), bulk quality presets, item count limits, deduplication, and subfolder organization.
- **Durable Queue & Background Service:** Room-backed sequential queue (`concurrency = 1`) with process-death recovery, Android `dataSync` Foreground Service notifications with progress/cancellation, `WorkManager` background worker fallback, and metered-network policy checks.
- **Scoped Storage & SAF:** Atomic pending writes via Android MediaStore (`Movies/Shrey`, `Music/Shrey`, `Pictures/Shrey`) or custom folders via Storage Access Framework (`DocumentFile`).
- **Share Target:** Accepts links sent directly from browsers and other Android apps via the system Share sheet (`ACTION_SEND`).
- **Update Verification:** Manual and WorkManager-scheduled checks for app releases and `yt-dlp` updates, protected by ECDSA-SHA256 manifest verification, SHA-256 / signing-certificate checks, and staged rollback support.
- **Local-First Privacy:** Zero user accounts, advertising SDKs, analytics, or intermediary servers.

---

## Architecture Overview

Shrey runs extraction, muxing, transcoding, and storage directly on the Android device using [`youtubedl-android`](https://github.com/JunkFood02/youtubedl-android) (`0.18.1`), bundling Python, `yt-dlp`, QuickJS (`libqjs.so`), and FFmpeg:

1. **URL Validation & Classification (`UrlValidator`, `MediaUrlClassifier`):** Rejects non-HTTP(S) schemes, loopback/private IP addresses, and CLI flag-injection patterns, and classifies single media, playlists, and channel URLs.
2. **Engine Coordination (`EngineCoordinator`, `YtDlpArchiveInspector`):** Extracts and verifies the bundled `yt-dlp` zipimport archive, FFmpeg binary, embedded Python, `yt_dlp_ejs` solver scripts, and QuickJS execution.
3. **Extraction & Download Execution (`YtDlpMediaExtractor`, `YtDlpCollectionExtractor`, `YtDlpDownloadEngine`):** Runs single-item `--dump-single-json`, paginated `--flat-playlist` queries, stream downloads, FFmpeg muxing/transcoding, sidecar subtitles, and process cancellation inside isolated per-job temporary directories.
4. **Queue & Storage (`DownloadQueueManager`, `BatchDownloadCoordinator`, `MediaStoragePublisher`):** Persists queue state and channel discovery checkpoints in Room (`ShreyDatabase`) and publishes completed files atomically to MediaStore or SAF.

---

## Android Requirements

| Requirement | Specification |
| :--- | :--- |
| **Minimum OS** | Android 10 (API Level 29) |
| **Target SDK** | Android 16 (API Level 36) |
| **Supported ABIs** | `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86` |
| **Package ID** | `com.shrey.downloader` |
| **Network** | Direct internet access to target media hosts |

---

## Download

Official signed APKs are distributed through GitHub Releases and linked from the official website:

- **Official Website:** [https://shreydownloader.vercel.app/](https://shreydownloader.vercel.app/)
- **GitHub Releases:** [https://github.com/NoWayShub/Shrey/releases](https://github.com/NoWayShub/Shrey/releases)

Verify downloaded APK checksums against the SHA-256 digest published in each release's notes before installing.

---

## Installation

1. Download the signed `.apk` asset from [GitHub Releases](https://github.com/NoWayShub/Shrey/releases).
2. Tap the APK file on your Android 10+ device to install or update.
3. If prompted, permit your browser or file manager under **Settings > Apps > Special app access > Install unknown apps**.
4. Launch **Shrey** and grant notification permission when requested so active foreground downloads display live progress.
5. Upgrading from an earlier `v1.0.0+` release preserves existing queue history, library records, and preferences when signed with the same release certificate.
6. **Upgrading from Beta Builds (`v0.0.1-beta`–`v0.0.5-beta`):** `v1.0.0` introduces a **new permanent production signing certificate** (`8879A799D63A6B7A98296740FF2ABD9E482C7EE25EC1D721AF0E073352C9E57C`). In-place upgrades over old betas are blocked by Android. Please back up any important app data or preferences and **uninstall the old beta before installing `v1.0.0`**. Media files saved to shared `Movies`, `Music`, `Pictures`, and `Downloads` folders remain preserved.

---

## Build

Shrey uses the Gradle Wrapper (`9.3.1`) and requires JDK 17+, Android SDK Platform 36, Build-Tools 36+, and Android NDK. See [docs/BUILDING.md](docs/BUILDING.md) for full details.

```bash
git clone https://github.com/NoWayShub/Shrey.git
cd Shrey
```

Run unit and Robolectric tests:

```bash
./gradlew :app:testDebugUnitTest
```

Build a debug APK:

```bash
./gradlew :app:assembleDebug
```

Build a production-signed release APK (configure `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in your environment):

```bash
./gradlew :app:assembleRelease
```

---

## FAQ

- **Why is the APK around 196 MB (or ~240 MB unminified)?**  
  Shrey embeds native `Python`, `yt-dlp`, `QuickJS`, and `FFmpeg` libraries across four Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) so downloads and conversions run offline-capable on-device without external dependencies. Release builds enable R8 minification and resource shrinking (`196.39 MB` in `v1.0.0`).
- **Which URLs and formats are supported?**  
  Any media link supported by the bundled `yt-dlp` release that does not require DRM decryption, live-stream capture, or private authentication cookies.
- **Why do some sites fail or report missing JavaScript solver challenges?**  
  Certain platforms rotate JavaScript signature challenges. Shrey runs bundled `QuickJS` (`libqjs.so`) and `yt_dlp_ejs` diagnostics in Settings so you can inspect engine readiness directly.
- **Does Shrey collect user data or route downloads through a server?**  
  No. All requests go directly from your device to the media host, and history/preferences stay in local Room and DataStore storage.

---

## Contributing

Bug reports, reproduction logs, and pull requests are welcome:

- **Report a bug or request a capability:** [GitHub Issues](https://github.com/NoWayShub/Shrey/issues)
- **Known limitations & build notes:** [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) | [docs/BUILDING.md](docs/BUILDING.md)

Please verify changes pass `./gradlew :app:testDebugUnitTest` before opening a pull request.

---

## License & Legal Notice

- **License:** Shrey is open-source software licensed under the [GNU General Public License v3.0 (GPL-3.0)](LICENSE).
- **Third-Party Attributions:** Upstream notices for `yt-dlp`, `youtubedl-android`, `FFmpeg`, `Python`, `QuickJS`, AndroidX libraries, and fonts are listed in [LICENSES.md](LICENSES.md).
- **Responsible Use:** Use Shrey strictly for media you own or have explicit permission to download. Shrey is an independent project and is not affiliated with, authorized by, or endorsed by Google LLC, YouTube, or any third-party platform.
