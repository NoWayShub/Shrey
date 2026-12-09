package com.shrey.downloader.core.utilities

import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

object Formatters {

    private val authHeaderRegex = Regex("""(?i)(authorization|cookie|token|api[_-]?key|password|secret)\s*[:=]\s*\S+""")
    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+""")
    private val sensitiveCookieRegex = Regex(
        """(?i)\b(sapisid|__secure-[a-z0-9_]+|hsid|ssid|apisid|psid|sessionid|csrf[_-]?token)\s*=\s*[^;\s"']+"""
    )
    private val sensitiveQueryRegex = Regex(
        """(?i)([?&](?:sig|signature|lsig|n|pot|token|access_token|auth|key|api_key|cookie|ip|sparams)=)[^&\s"'<>]+"""
    )
    private val localPathRegex = Regex("""/(data|storage|sdcard|mnt)/[^\s"']+""")

    fun formatDuration(totalSeconds: Long?): String {
        if (totalSeconds == null || totalSeconds < 0) return "—"
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0) return "—"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSizeWithEstimate(bytes: Long?, estimated: Boolean): String? {
        if (bytes == null || bytes <= 0) return null
        val formatted = formatBytes(bytes)
        return if (estimated) "Est. $formatted" else formatted
    }

    fun formatEta(etaSeconds: Long?): String? {
        if (etaSeconds == null || etaSeconds < 0) return null
        val hours = etaSeconds / 3600
        val minutes = (etaSeconds % 3600) / 60
        val seconds = etaSeconds % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatBitrate(kbps: Double?): String? {
        if (kbps == null || kbps <= 0.0) return null
        return if (kbps >= 1000.0) {
            String.format(Locale.US, "%.1f Mbps", kbps / 1000.0)
        } else {
            "${kbps.roundToInt()} kbps"
        }
    }

    fun formatFps(fps: Double?): String? {
        if (fps == null || fps <= 0.0) return null
        return "${fps.roundToInt()} fps"
    }

    fun mimeTypeForExtension(
        extension: String,
        mode: com.shrey.downloader.domain.model.DownloadMode? = null
    ): String {
        val ext = extension.lowercase().trim().trimStart('.')
        if (mode == com.shrey.downloader.domain.model.DownloadMode.AUDIO_ONLY) {
            return when (ext) {
                "webm", "weba" -> "audio/webm"
                "mp4", "m4a", "m4b", "f4a" -> "audio/mp4"
                "mp3" -> "audio/mpeg"
                "opus" -> "audio/opus"
                "ogg", "oga" -> "audio/ogg"
                "wav" -> "audio/wav"
                "flac" -> "audio/flac"
                "aac" -> "audio/aac"
                "mkv", "mka" -> "audio/x-matroska"
                "3gp" -> "audio/3gpp"
                "amr" -> "audio/amr"
                else -> "application/octet-stream"
            }
        }
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "m4a", "m4b" -> "audio/mp4"
            "opus" -> "audio/opus"
            "ogg", "oga" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "aac" -> "audio/aac"
            "weba" -> "audio/webm"
            "mka" -> "audio/x-matroska"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            "ass", "ssa" -> "text/x-ssa"
            "ttml" -> "application/ttml+xml"
            "json3" -> "application/json"
            "srv3" -> "application/xml"
            "lrc" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    fun extractSafeHost(url: String?): String {
        if (url.isNullOrBlank()) return "unknown"
        return runCatching {
            URI(url.trim()).host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "unknown"
    }

    fun redactTechnicalDiagnostics(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw
            .replace(authHeaderRegex) { "${it.groupValues[1]}=[REDACTED]" }
            .replace(bearerRegex, "Bearer [REDACTED]")
            .replace(sensitiveCookieRegex) { "${it.groupValues[1]}=[REDACTED]" }
            .replace(sensitiveQueryRegex) { "${it.groupValues[1]}[REDACTED]" }
            .replace(localPathRegex, "[LOCAL_PATH]")
            .trim()
            .take(1500)
    }
}
