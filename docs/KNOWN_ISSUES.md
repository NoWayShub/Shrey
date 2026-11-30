# Shrey — Known Issues and Technical Limitations

This document tracks technical limitations and known boundaries in **Shrey**.

---

## 1. Engine and Platform Boundaries

### YouTube JavaScript Challenge Runtime (`yt-dlp-ejs` / QuickJS)
- **Context:** Upstream `yt-dlp` relies on JavaScript challenge solvers (`yt_dlp_ejs`) paired with a JS runtime for certain YouTube extraction paths.
- **Current Behavior:** `EngineCoordinator` inspects the extracted `yt-dlp` zipimport archive, probes `yt_dlp_ejs` Python loadability (`core.min.js`, `lib.min.js`), and verifies bundled QuickJS (`libqjs.so`) execution on-device. Diagnostic status is surfaced live in Settings.
- **Limitation:** If an upstream platform introduces new challenge formats requiring newer solver scripts or binaries than bundled, extraction may report warnings until the `yt-dlp` archive or app release is updated.

### Unsupported Content Types
- **Live Streams:** Active real-time live broadcasts are unsupported (`LiveContentUnsupported`).
- **DRM-Protected Media:** Encrypted DRM streams (e.g., Widevine) are not decrypted or supported.
- **Authenticated / Private Streams:** Private or paywalled media requiring account sign-ins or session cookies is unsupported.

---

## 2. Device & Storage Behavior

- **Universal APK Footprint:** Bundling native Python, `yt-dlp`, QuickJS, and FFmpeg shared libraries across `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86` results in an APK size of roughly 235–260 MB.
- **OEM Storage Access & Background Policies:** Aggressive OEM battery optimization may interrupt long background foreground-service jobs unless exempted in device battery settings; SAF custom directory writes depend on the user granting persistent tree URI permissions via Android's document picker.

---

## 3. Physical-Device Testing Scope

Core YouTube 4K video downloading, MediaStore publishing, and library playback have been validated on a Samsung Galaxy smartphone. Broader multi-device testing across audio transcoding (`M4A`/`MP3`/`Opus`), multi-language subtitle sidecars, large channel batch downloads, and unstable cellular/Wi-Fi handovers remains ongoing with each beta release.
