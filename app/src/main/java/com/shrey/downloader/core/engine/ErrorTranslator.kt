package com.shrey.downloader.core.engine

import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.ShreyError
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ErrorTranslator {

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
        val lower = rawMessage.lowercase()
        val redacted = Formatters.redactTechnicalDiagnostics(rawMessage)

        return when {
            throwable is TimeoutCancellationException ||
                throwable is SocketTimeoutException ||
                lower.contains("timed out") ||
                lower.contains("read timeout") -> {
                ShreyError.ExtractionTimeout(redacted)
            }

            throwable is UnknownHostException ||
                lower.contains("unable to resolve host") ||
                lower.contains("failed to establish a new connection") ||
                lower.contains("network is unreachable") ||
                lower.contains("temporary failure in name resolution") -> {
                ShreyError.NetworkUnavailable(redacted)
            }

            // Explicit media-request HTTP 403 Forbidden (distinct from generic extraction failures)
            lower.contains("http error 403") ||
                lower.contains("403: forbidden") ||
                lower.contains("403 forbidden") ||
                (lower.contains("unable to download video data") && lower.contains("403")) -> {
                ShreyError.MediaRequestForbidden(redacted)
            }

            // Explicit HTTP 429 rate limiting
            lower.contains("http error 429") ||
                lower.contains("429: too many requests") ||
                lower.contains("too many requests") -> {
                ShreyError.RateLimited(redacted)
            }

            lower.contains("no supported javascript runtime") ||
                lower.contains("n challenge solving failed") ||
                lower.contains("js challenge provider") ||
                (lower.contains("yt-dlp-ejs") && !lower.contains("http error 403")) ||
                (lower.contains("ejs") && lower.contains("runtime")) -> {
                ShreyError.MissingRuntimeDependency(redacted)
            }

            lower.contains("drm") ||
                lower.contains("widevine") ||
                lower.contains("fairplay") ||
                lower.contains("playready") ||
                (lower.contains("protected") && lower.contains("encrypted")) -> {
                ShreyError.ContentInaccessible(redacted)
            }

            lower.contains("this playlist type is unviewable") ||
                lower.contains("you cannot view a list") -> {
                ShreyError.PlaylistUnavailable(
                    title = "YouTube Mix can't be listed",
                    userMessage = "YouTube auto-generated Mixes and dynamic queues aren't exposed as standalone public playlists.",
                    actionHint = "Paste an individual video link or a standard public playlist link instead.",
                    details = redacted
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
                    details = redacted
                )
            }

            lower.contains("sign in to confirm") ||
                lower.contains("login required") ||
                lower.contains("authentication") ||
                (lower.contains("cookies") && lower.contains("required")) ||
                lower.contains("private video") ||
                lower.contains("members-only") -> {
                ShreyError.AuthenticationRequired(redacted)
            }

            lower.contains("geo-restricted") ||
                lower.contains("not available in your country") ||
                lower.contains("uploader has not made this video available in your country") -> {
                ShreyError.GeoRestricted(redacted)
            }

            lower.contains("video unavailable") ||
                lower.contains("has been removed") ||
                lower.contains("http error 404") ||
                lower.contains("404: not found") ||
                lower.contains("account associated with this video has been terminated") -> {
                ShreyError.ContentUnavailable(redacted)
            }

            // FFmpeg / post-processing / muxing / codec errors
            lower.contains("ffmpeg") ||
                lower.contains("ffprobe") ||
                lower.contains("postprocessing") ||
                lower.contains("conversion failed") ||
                lower.contains("muxing") ||
                lower.contains("error while opening encoder") -> {
                ShreyError.ConversionFailed(redacted)
            }

            // Storage / disk space / file permission failures
            lower.contains("no space left on device") ||
                lower.contains("enospc") -> {
                ShreyError.InsufficientStorage(redacted)
            }

            lower.contains("permission denied") ||
                lower.contains("eacces") ||
                lower.contains("read-only file system") ||
                lower.contains("erofs") ||
                lower.contains("could not write") ||
                lower.contains("failed to create mediastore") ||
                lower.contains("documentfile") -> {
                ShreyError.StorageWriteFailed(redacted)
            }

            // Extractor compatibility / SABR-only / signature mismatch issues
            lower.contains("forcing sabr streaming") ||
                lower.contains("sabr streaming") ||
                lower.contains("unable to extract") ||
                lower.contains("signature extraction failed") ||
                (lower.contains("older than 90 days") && lower.contains("missing a url")) ||
                (lower.contains("unsupported") && lower.contains("python")) -> {
                ShreyError.ExtractorCompatibilityError(redacted)
            }

            lower.contains("unsupported url") ||
                (lower.contains("no video formats found") && lower.contains("generic")) -> {
                ShreyError.UnsupportedLink(redacted)
            }

            lower.contains("requested format is not available") ||
                lower.contains("no video formats found") -> {
                ShreyError.MissingFormats(redacted)
            }

            lower.contains("is_live") || lower.contains("live event will begin") -> {
                ShreyError.LiveContentUnsupported(redacted)
            }

            throwable is IOException -> {
                ShreyError.DownloadInterrupted(redacted)
            }

            else -> {
                ShreyError.ExtractorFailure(
                    message = "Unable to process this link with the local extractor.",
                    details = redacted
                )
            }
        }
    }
}
