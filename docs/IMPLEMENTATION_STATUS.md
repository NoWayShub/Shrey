# Shrey — Implementation Status

## Current Source Baseline
- **Package ID:** `com.shrey.downloader`
- **Source Version:** `0.0.4-dev` (`versionCode = 4`, synchronized from development snapshot `shrey v0.0.52`; version bump and local verification build pending before `v0.0.5-beta` release)
- **Minimum / Target SDK:** Android 10 (API 29) / Android 16 (API 36)
- **Native ABIs:** `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`

## Implemented Core Capabilities
- **Local Extraction & Conversion Engine (`core/engine/`):**
  - `EngineCoordinator`: Initializes `youtubedl-android:0.18.1` (`yt-dlp`), `youtubedl-android:ffmpeg`, embedded Python, `yt_dlp_ejs` solver bundles, and QuickJS (`libqjs.so`) with live diagnostic probes.
  - `YtDlpMediaExtractor` & `YtDlpCollectionExtractor`: Single-media inspection (`--dump-single-json`) and paginated playlist/channel discovery (`--flat-playlist`, `50` entries/page).
  - `YtDlpDownloadEngine`: Video+Audio (direct or FFmpeg mux), Audio Only (Original, M4A, MP3, Opus with metadata), Video Only, Thumbnail Only (Original, JPG, PNG), and manual/auto multi-language sidecar subtitles (`--write-subs` / `--write-auto-subs`, FFmpeg `.srt` conversion).
- **Batch & Queue Orchestration (`core/service/`, `core/database/`):**
  - `DownloadQueueManager` & `BatchDownloadCoordinator`: Room v3 (`ShreyDatabase`) sequential execution (`concurrency = 1`), cross-queue deduplication, per-tab channel discovery checkpoints (`Videos`, `Shorts`, `Completed Streams`), pause/resume/cancel, and process-death recovery.
  - `ShreyDownloadService` & `DownloadNotificationManager`: Android `dataSync` Foreground Service with live progress and cancellation controls.
- **Storage & Validation (`core/storage/`, `core/validation/`):**
  - `MediaStoragePublisher`: Atomic MediaStore `IS_PENDING` writes, sidecar subtitle publishing, SAF `DocumentFile` tree output, subfolder sanitization, and storage deletion flows.
  - `UrlValidator`, `MediaUrlClassifier`, `FilenameSanitizer`: Scheme, loopback/private IP, and CLI flag-injection guards plus canonical URL classification.
- **Update Subsystem (`core/update/`):**
  - `UpdateManager`, `DailyUpdateCheckWorker` (`WorkManager`), `UpdateManifestVerifier` (ECDSA-SHA256 P-256), `ApkUpdateVerifier` (SHA-256 & signing certificate validation), and `SafeEngineUpdater` staged rollback support.

## Verification Notes
- Previous official beta releases (`v0.0.1-beta` through `v0.0.4-beta`) were signed with the production release key (`CN=Shrey Release`).
- Next release (`v0.0.5-beta`) requires bumping `versionCode` > `4` and aligning `versionName` to `0.0.5-beta`, followed by user local testing and production-signed APK generation.
