package com.shrey.downloader.core.engine

import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.ShreyError
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ErrorTranslator {

    private val HTTP_STATUS_REGEX = Regex("""(?i)\b(?:http error|status code|status)\s+(\d{3})\b""")
    private val RETRY_AFTER_HEADER_REGEX = Regex("""(?i)\bretry-after\s*[:=]\s*(\d+)\b""")
    private val RETRY_AFTER_PROSE_REGEX = Regex(
        """(?i)\b(?:retry|try again)\s+(?:after|in)\s+(\d+)\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes)\b"""
    )

    data class FailureDiagnosticSummary(
        val exceptionType: String,
        val httpStatusCode: Int?,
        val mappedErrorType: String,
        val retryAfterSeconds: Long?,
        val warningCount: Int,
        val fatalErrorSummary: String?
    ) {
        fun toLogString(): String = buildString {
            append("ex=").append(exceptionType)
            append(" http=").append(httpStatusCode?.toString() ?: "none")
            append(" mapped=").append(mappedErrorType)
            if (retryAfterSeconds != null) {
                append(" retryAfter=").append(retryAfterSeconds).append('s')
            }
            append(" warnings=").append(warningCount)
            if (!fatalErrorSummary.isNullOrBlank()) {
                append(" detail=").append(fatalErrorSummary)
            }
        }
    }

    fun translate(throwable: Throwable): ShreyError {
        if (throwable is ShreyError) return throwable

        val rawMessage = buildString {
            throwable.message?.let { append(it) }
            throwable.cause?.message?.let {
                if (isNotEmpty()) append("\n")
                append(it)
            }
        }
        return translateMessage(rawMessage = rawMessage, throwable = throwable)
    }

    fun translateCollectionError(
        rawMessage: String,
        isDynamicMix: Boolean = false,
        throwable: Throwable? = null
    ): ShreyError {
        if (throwable is ShreyError) return throwable
        val combined = buildString {
            if (rawMessage.isNotBlank()) append(rawMessage)
            throwable?.message?.takeIf { it.isNotBlank() && !rawMessage.contains(it) }?.let {
                if (isNotEmpty()) append("\n")
                append(it)
            }
        }
        val lower = combined.lowercase()
        val redacted = Formatters.redactTechnicalDiagnostics(combined)

        val isUnviewableMixError = lower.contains("this playlist type is unviewable") ||
            lower.contains("you cannot view a list") ||
            lower.contains("unable to recognize playlist") ||
            (isDynamicMix && (
                lower.contains("playlist does not exist") ||
                    lower.contains("empty collection response") ||
                    lower.contains("returned no videos") ||
                    lower.contains("collection extractor returned empty") ||
                    lower.contains("non-json metadata") ||
                    lower.contains("does not exist")
                ))

        if (isUnviewableMixError) {
            return ShreyError.PlaylistUnavailable(
                title = "YouTube Mix can't be listed",
                userMessage = "YouTube auto-generated Mixes (RD...) are personalized queues that YouTube doesn't expose as standalone static playlists.",
                actionHint = "Paste a video link from the Mix (including ?v=...), or open a standard public playlist instead.",
                details = redacted
            )
        }

        val translated = translateMessage(combined, throwable)
        if (translated !is ShreyError.ExtractorFailure) {
            return translated
        }

        if (isDynamicMix) {
            return ShreyError.PlaylistUnavailable(
                title = "YouTube Mix unavailable",
                userMessage = "YouTube didn't return a public track list for this dynamic Mix link.",
                actionHint = "Try pasting an individual video link from the Mix, or a standard YouTube playlist.",
                details = redacted
            )
        }

        return translated
    }

    fun translateMessage(rawMessage: String, throwable: Throwable? = null): ShreyError {
        val redacted = Formatters.redactTechnicalDiagnostics(rawMessage)

        if (throwable is TimeoutCancellationException || throwable is SocketTimeoutException) {
            return ShreyError.ExtractionTimeout(redacted)
        }
        if (throwable is UnknownHostException) {
            return ShreyError.NetworkUnavailable(redacted)
        }

        val lines = rawMessage
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val fatalErrorLines = lines.filter { it.startsWith("ERROR:", ignoreCase = true) }
        val nonWarningLines = lines.filterNot { it.startsWith("WARNING:", ignoreCase = true) }

        if (fatalErrorLines.isNotEmpty()) {
            classifyMessageText(
                targetText = fatalErrorLines.joinToString("\n"),
                fullRawMessage = rawMessage,
                redactedDetails = redacted,
                allowHttpStatusClassification = true
            )?.let { return it }

            // If fatal ERROR lines did not match a specific pattern, check full text for
            // runtime/SABR/auth context without letting a non-fatal WARNING 429/403 override it.
            classifyMessageText(
                targetText = rawMessage,
                fullRawMessage = rawMessage,
                redactedDetails = redacted,
                allowHttpStatusClassification = false
            )?.let { return it }
        } else {
            if (nonWarningLines.isNotEmpty() && nonWarningLines.size < lines.size) {
                classifyMessageText(
                    targetText = nonWarningLines.joinToString("\n"),
                    fullRawMessage = rawMessage,
                    redactedDetails = redacted,
                    allowHttpStatusClassification = true
                )?.let { return it }
            }

            classifyMessageText(
                targetText = rawMessage,
                fullRawMessage = rawMessage,
                redactedDetails = redacted,
                allowHttpStatusClassification = true
            )?.let { return it }
        }

        if (throwable is IOException) {
            return ShreyError.DownloadInterrupted(redacted)
        }

        return ShreyError.ExtractorFailure(
            message = "Unable to process this link with the local extractor.",
            details = redacted
        )
    }

    internal fun isExplicitHttp429(lower: String): Boolean {
        return lower.contains("http error 429") ||
            lower.contains("429: too many requests") ||
            lower.contains("429 too many requests") ||
            lower.contains("status code 429") ||
            lower.contains("status 429") ||
            lower.contains("returned 429") ||
            (lower.contains("too many requests") &&
                (lower.contains("http") ||
                    lower.contains("429") ||
                    lower.contains("rate limit") ||
                    lower.contains("retry-after")))
    }

    internal fun parseRetryAfterSeconds(rawMessage: String): Long? {
        if (rawMessage.isBlank()) return null
        val headerMatch = RETRY_AFTER_HEADER_REGEX.find(rawMessage)
        if (headerMatch != null) {
            val seconds = headerMatch.groupValues[1].toLongOrNull()
            if (seconds != null && seconds > 0L) {
                return seconds.coerceIn(5L, 600L)
            }
        }
        val proseMatch = RETRY_AFTER_PROSE_REGEX.find(rawMessage)
        if (proseMatch != null) {
            val amount = proseMatch.groupValues[1].toLongOrNull()
            val unit = proseMatch.groupValues[2].lowercase()
            if (amount != null && amount > 0L) {
                val seconds = if (unit.startsWith("m")) amount * 60L else amount
                return seconds.coerceIn(5L, 600L)
            }
        }
        return null
    }

    internal fun extractHttpStatusCode(rawMessage: String): Int? {
        if (rawMessage.isBlank()) return null
        val lines = rawMessage.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val fatalText = lines.filter { it.startsWith("ERROR:", ignoreCase = true) }.joinToString("\n")
        val fatalMatch = if (fatalText.isNotBlank()) HTTP_STATUS_REGEX.find(fatalText) else null
        val match = fatalMatch ?: HTTP_STATUS_REGEX.find(rawMessage)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    internal fun summarizeForLog(
        rawMessage: String,
        throwable: Throwable?,
        mapped: ShreyError
    ): FailureDiagnosticSummary {
        val lines = rawMessage.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val warningCount = lines.count { it.startsWith("WARNING:", ignoreCase = true) }
        val errorLines = lines.filter { it.startsWith("ERROR:", ignoreCase = true) }
        val primaryLines = if (errorLines.isNotEmpty()) {
            errorLines.takeLast(2)
        } else {
            lines.takeLast(2)
        }
        val redactedSnippet = Formatters.redactTechnicalDiagnostics(primaryLines.joinToString(" | "))
            ?.replace('\n', ' ')
            ?.take(320)
        return FailureDiagnosticSummary(
            exceptionType = throwable?.javaClass?.simpleName ?: mapped.javaClass.simpleName,
            httpStatusCode = extractHttpStatusCode(rawMessage),
            mappedErrorType = mapped.javaClass.simpleName,
            retryAfterSeconds = (mapped as? ShreyError.RateLimited)?.retryAfterSeconds
                ?: parseRetryAfterSeconds(rawMessage),
            warningCount = warningCount,
            fatalErrorSummary = redactedSnippet
        )
    }

    private fun classifyMessageText(
        targetText: String,
        fullRawMessage: String,
        redactedDetails: String?,
        allowHttpStatusClassification: Boolean
    ): ShreyError? {
        val lower = targetText.lowercase()

        return when {
            lower.contains("timed out") ||
                lower.contains("read timeout") ||
                lower.contains("socket timeout") -> {
                ShreyError.ExtractionTimeout(redactedDetails)
            }

            lower.contains("unable to resolve host") ||
                lower.contains("failed to establish a new connection") ||
                lower.contains("network is unreachable") ||
                lower.contains("temporary failure in name resolution") ||
                lower.contains("no address associated with hostname") -> {
                ShreyError.NetworkUnavailable(redactedDetails)
            }

            // Explicit media-request HTTP 403 Forbidden (distinct from 429 and generic extraction failures)
            allowHttpStatusClassification && (
                lower.contains("http error 403") ||
                    lower.contains("403: forbidden") ||
                    lower.contains("403 forbidden") ||
                    (lower.contains("unable to download video data") && lower.contains("403"))
                ) -> {
                ShreyError.MediaRequestForbidden(redactedDetails)
            }

            // Genuine explicit HTTP 429 rate limiting
            allowHttpStatusClassification && isExplicitHttp429(lower) -> {
                ShreyError.RateLimited(
                    details = redactedDetails,
                    retryAfterSeconds = parseRetryAfterSeconds(fullRawMessage)
                )
            }

            lower.contains("no supported javascript runtime") ||
                lower.contains("n challenge solving failed") ||
                lower.contains("signature solving failed") ||
                lower.contains("error running quickjs process") ||
                lower.contains("no usable challenge solver") ||
                lower.contains("js challenge provider") ||
                (lower.contains("yt-dlp-ejs") && !lower.contains("http error 403")) ||
                (lower.contains("ejs") && lower.contains("runtime")) -> {
                ShreyError.MissingRuntimeDependency(redactedDetails)
            }

            lower.contains("drm") ||
                lower.contains("widevine") ||
                lower.contains("fairplay") ||
                lower.contains("playready") ||
                (lower.contains("protected") && lower.contains("encrypted")) -> {
                ShreyError.ContentInaccessible(redactedDetails)
            }

            lower.contains("this playlist type is unviewable") ||
                lower.contains("you cannot view a list") -> {
                ShreyError.PlaylistUnavailable(
                    title = "YouTube Mix can't be listed",
                    userMessage = "YouTube auto-generated Mixes and dynamic queues aren't exposed as standalone public playlists.",
                    actionHint = "Paste an individual video link or a standard public playlist link instead.",
                    details = redactedDetails
                )
            }

            lower.contains("the playlist does not exist") ||
                lower.contains("playlist does not exist") ||
                lower.contains("playlist is unavailable") ||
                lower.contains("playlist is private") ||
                lower.contains("playlist is empty") ||
                lower.contains("playlist returned no videos") ||
                lower.contains("empty collection response") ||
                lower.contains("collection extractor returned empty") -> {
                ShreyError.PlaylistUnavailable(
                    title = "Playlist unavailable",
                    userMessage = "This playlist is private, unavailable, or doesn't contain any public videos.",
                    actionHint = "Verify the playlist is public, or paste an individual video link instead.",
                    details = redactedDetails
                )
            }

            lower.contains("sign in to confirm") ||
                lower.contains("login required") ||
                lower.contains("authentication") ||
                (lower.contains("cookies") && lower.contains("required")) ||
                lower.contains("private video") ||
                lower.contains("members-only") -> {
                ShreyError.AuthenticationRequired(redactedDetails)
            }

            lower.contains("geo-restricted") ||
                lower.contains("not available in your country") ||
                lower.contains("uploader has not made this video available in your country") -> {
                ShreyError.GeoRestricted(redactedDetails)
            }

            lower.contains("video unavailable") ||
                lower.contains("has been removed") ||
                (allowHttpStatusClassification && (
                    lower.contains("http error 404") ||
                        lower.contains("404: not found")
                    )) ||
                lower.contains("account associated with this video has been terminated") -> {
                ShreyError.ContentUnavailable(redactedDetails)
            }

            // FFmpeg / post-processing / muxing / codec errors
            lower.contains("ffmpeg") ||
                lower.contains("ffprobe") ||
                lower.contains("postprocessing") ||
                lower.contains("conversion failed") ||
                lower.contains("muxing") ||
                lower.contains("error while opening encoder") -> {
                ShreyError.ConversionFailed(redactedDetails)
            }

            // Storage / disk space / file permission failures
            lower.contains("no space left on device") ||
                lower.contains("enospc") -> {
                ShreyError.InsufficientStorage(redactedDetails)
            }

            lower.contains("permission denied") ||
                lower.contains("eacces") ||
                lower.contains("read-only file system") ||
                lower.contains("erofs") ||
                lower.contains("could not write") ||
                lower.contains("failed to create mediastore") ||
                lower.contains("documentfile") -> {
                ShreyError.StorageWriteFailed(redactedDetails)
            }

            // Extractor compatibility / SABR-only / signature mismatch issues
            lower.contains("forcing sabr streaming") ||
                lower.contains("sabr streaming") ||
                lower.contains("unable to extract") ||
                lower.contains("signature extraction failed") ||
                (lower.contains("older than 90 days") && lower.contains("missing a url")) ||
                (lower.contains("unsupported") && lower.contains("python")) -> {
                ShreyError.ExtractorCompatibilityError(redactedDetails)
            }

            lower.contains("unsupported url") ||
                (lower.contains("no video formats found") && lower.contains("generic")) -> {
                ShreyError.UnsupportedLink(redactedDetails)
            }

            lower.contains("requested format is not available") ||
                lower.contains("no video formats found") -> {
                ShreyError.MissingFormats(redactedDetails)
            }

            lower.contains("is_live") || lower.contains("live event will begin") -> {
                ShreyError.LiveContentUnsupported(redactedDetails)
            }

            else -> null
        }
    }
}
