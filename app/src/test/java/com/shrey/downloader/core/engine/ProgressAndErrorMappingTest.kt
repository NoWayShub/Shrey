package com.shrey.downloader.core.engine

import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.ShreyError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ProgressAndErrorMappingTest {

    @Test
    fun `parses download stdout progress speed size and stage transitions`() {
        val downloading = ProgressParser.parseCallback(
            downloadId = "dl-1",
            progressFloat = 42.5f,
            etaSeconds = 9L,
            line = "[download]  42.5% of ~ 50.00MiB at  3.20MiB/s ETA 00:09",
            previousStage = DownloadStage.EXTRACTING
        )
        assertEquals(DownloadStage.DOWNLOADING, downloading.stage)
        assertEquals(42.5f, downloading.progressPercent)
        assertEquals("3.20MiB/s", downloading.speedText)
        assertEquals(9L, downloading.etaSeconds)
        assertTrue((downloading.totalBytes ?: 0L) > 50_000_000L)

        val merging = ProgressParser.parseCallback(
            downloadId = "dl-1",
            progressFloat = 100f,
            etaSeconds = -1L,
            line = "[Merger] Merging formats into \"media_output.mp4\"",
            previousStage = DownloadStage.DOWNLOADING
        )
        assertEquals(DownloadStage.MERGING, merging.stage)

        val converting = ProgressParser.parseCallback(
            downloadId = "dl-1",
            progressFloat = 100f,
            etaSeconds = -1L,
            line = "[ExtractAudio] Destination: media_output.mp3",
            previousStage = DownloadStage.DOWNLOADING
        )
        assertEquals(DownloadStage.CONVERTING, converting.stage)
    }

    @Test
    fun `translates common exceptions into typed ShreyErrors`() {
        assertTrue(ErrorTranslator.translate(SocketTimeoutException("timeout")) is ShreyError.ExtractionTimeout)
        assertTrue(ErrorTranslator.translate(UnknownHostException("no dns")) is ShreyError.NetworkUnavailable)
        assertTrue(
            ErrorTranslator.translate(RuntimeException("WARNING: [youtube] No supported JavaScript runtime could be found"))
                is ShreyError.MissingRuntimeDependency
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: Sign in to confirm you're not a bot"))
                is ShreyError.AuthenticationRequired
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: This video is DRM protected"))
                is ShreyError.ContentInaccessible
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: Video unavailable"))
                is ShreyError.ContentUnavailable
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: Postprocessing: FFmpeg conversion failed"))
                is ShreyError.ConversionFailed
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: HTTP Error 429: Too Many Requests"))
                is ShreyError.RateLimited
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("WARNING: YouTube is forcing SABR streaming for this client"))
                is ShreyError.ExtractorCompatibilityError
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("ERROR: [Errno 28] No space left on device (ENOSPC)"))
                is ShreyError.InsufficientStorage
        )
        assertTrue(
            ErrorTranslator.translate(RuntimeException("Failed to create MediaStore entry: Permission denied"))
                is ShreyError.StorageWriteFailed
        )
    }

    @Test
    fun `classifies confirmed real-device HTTP 403 and SABR log as MediaRequestForbidden`() {
        val realDeviceLog = """
            WARNING: Your yt-dlp version (2025.11.12) is older than 90 days!
            WARNING: Some web client https formats have been skipped as they are missing a URL. YouTube is forcing SABR streaming for this client.
            ERROR: unable to download video data: HTTP Error 403: Forbidden
        """.trimIndent()

        val translated = ErrorTranslator.translateMessage(realDeviceLog)
        assertTrue(translated is ShreyError.MediaRequestForbidden)
        assertFalse(translated is ShreyError.ExtractorFailure)
        assertEquals("Download request blocked", translated.title)
        assertTrue(translated.userMessage.isNotBlank())
        assertTrue(translated.technicalDetails.orEmpty().contains("403"))
    }

    @Test
    fun `redacts sensitive tokens and local paths from diagnostics`() {
        val raw = "Failed at /data/user/0/com.shrey.downloader/cache/out.mp4 with authorization=BearerSecret123 cookie=abc"
        val redacted = Formatters.redactTechnicalDiagnostics(raw).orEmpty()
        assertFalse(redacted.contains("BearerSecret123"))
        assertFalse(redacted.contains("/data/user/0"))
        assertTrue(redacted.contains("[REDACTED]"))
        assertTrue(redacted.contains("[LOCAL_PATH]"))
    }

    @Test
    fun `keeps progress indeterminate without fake zero percent during extracting merging and converting`() {
        val extracting = ProgressParser.parseCallback(
            downloadId = "dl-2",
            progressFloat = 0f,
            etaSeconds = -1L,
            line = "[youtube] Extracting URL: https://www.youtube.com/watch?v=abc",
            previousStage = DownloadStage.PREPARING
        )
        assertEquals(DownloadStage.EXTRACTING, extracting.stage)
        assertNull(extracting.progressPercent)

        val merging = ProgressParser.parseCallback(
            downloadId = "dl-2",
            progressFloat = 100f,
            etaSeconds = -1L,
            line = "[Merger] Merging formats into \"out.mp4\"",
            previousStage = DownloadStage.DOWNLOADING
        )
        assertEquals(DownloadStage.MERGING, merging.stage)
        assertNull(merging.progressPercent)
        assertFalse(merging.message.orEmpty().contains("FFmpeg", ignoreCase = true))
    }

    @Test
    fun `maps dynamic YouTube Mix and missing playlist errors to PlaylistUnavailable instead of generic ExtractorFailure`() {
        val unviewableMix = ErrorTranslator.translateCollectionError(
            rawMessage = "ERROR: [youtube:tab] RDCMF123456: YouTube said: This playlist type is unviewable.",
            isDynamicMix = true
        )
        assertTrue(unviewableMix is ShreyError.PlaylistUnavailable)
        assertFalse(unviewableMix is ShreyError.ExtractorFailure)
        assertTrue(unviewableMix.userMessage.contains("Mix", ignoreCase = true))

        val emptyMix = ErrorTranslator.translateCollectionError(
            rawMessage = "Empty collection response",
            isDynamicMix = true
        )
        assertTrue(emptyMix is ShreyError.PlaylistUnavailable)

        val missingPlaylist = ErrorTranslator.translateMessage(
            "ERROR: [youtube:tab] PLmissing123: YouTube said: The playlist does not exist."
        )
        assertTrue(missingPlaylist is ShreyError.PlaylistUnavailable)
    }
}

