# Shrey — Implementation Status

## Current Release Baseline
- **Package ID:** `com.shrey.downloader`
- **Release Version:** `1.0.0` (`versionCode = 6`, Git tag `v1.0.0`)
- **Minimum / Target SDK:** Android 10 (API 29) / Android 16 (API 36)
- **Native ABIs:** `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`
- **Production Signing Certificate SHA-256:** `8879A799D63A6B7A98296740FF2ABD9E482C7EE25EC1D721AF0E073352C9E57C`

## Implemented Core Capabilities
- **Local Extraction & Conversion Engine (`core/engine/`):**
  - `EngineCoordinator`: Initializes bundled `yt-dlp` (`2026.12.06`), `youtubedl-android:0.18.1`, `FFmpeg` (`7.1.1`), embedded Python (`3.12.11`), `yt_dlp_ejs` (`0.9.0`), and QuickJS (`libqjs.so`) with live diagnostic probes and SHA-256 stale-archive refresh.
  - `YtDlpMediaExtractor` & `YtDlpCollectionExtractor`: Single-media inspection (`--dump-single-json`) and paginated playlist/channel discovery (`--flat-playlist`, `50` entries/page), protected by `HostRateLimitTracker`.
  - `YtDlpDownloadEngine` & `AudioSubtitleSelector`: Video+Audio (direct or FFmpeg mux), Audio Only (Original, M4A, MP3, Opus with metadata), Video Only, Thumbnail Only (Original, JPG, PNG), and multi-language sidecar subtitles/lyrics (`--write-subs` / `--write-auto-subs`).
- **Shrey Music & Synchronized Offline Lyrics (`core/player/`, `feature/player/`):**
  - `ShreyAudioPlaybackService` & `ShreyAudioPlayerController`: AndroidX Media3 (`1.11.1`) foreground media playback service with queue management, system media notification controls, and audio focus handling.
  - `OfflineLyricsRepository`, `TimedLyricsParser`, & `SyncedLyricsView`: Local parsing and synchronized display for `LRC`, word-timed enhanced `LRC`, `WebVTT`, and `SRT` sidecar tracks.
- **Batch & Queue Orchestration (`core/service/`, `core/database/`):**
  - `DownloadQueueManager` & `BatchDownloadCoordinator`: Room v3 (`ShreyDatabase`) sequential execution (`concurrency = 1`), cross-queue deduplication, per-tab channel discovery checkpoints, pause/resume/cancel, and process-death recovery.
  - `ShreyDownloadService`, `ShreyDownloadWorker`, & `DownloadNotificationManager`: Foreground `dataSync` service paired with WorkManager background worker fallback and live cancellation controls.
- **Storage, Validation & Updates (`core/storage/`, `core/validation/`, `core/update/`):**
  - `MediaStoragePublisher`: Atomic MediaStore `IS_PENDING` writes, sidecar subtitle publishing, SAF `DocumentFile` tree output, and consent-aware deletion (`RecoverableSecurityException` & `DocumentsContract`).
  - `UpdateManager`, `ApkUpdateVerifier`, & `UpdateManifestVerifier`: Strict certificate pinning against `8879A799D63A6B7A98296740FF2ABD9E482C7EE25EC1D721AF0E073352C9E57C` with fresh-install migration notices for older beta installs (`v0.0.1-beta`–`v0.0.5-beta`).

## Verification Notes
- `v1.0.0` (`versionCode = 6`) signed APK (`196.39 MB`, R8 minified and resource shrunk) verified via `apksigner` (APK Signature Scheme v2) and `aapt2`, and tested on physical Samsung Android hardware.
- Upgrading from `v0.0.1-beta`–`v0.0.5-beta` requires uninstalling the older beta build before installing `v1.0.0` due to the production signing certificate rotation.
