package com.shrey.downloader.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.shrey.downloader.core.storage.MediaStoragePublisher
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.core.validation.UrlValidationResult
import com.shrey.downloader.core.validation.UrlValidator
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadProgress
import com.shrey.downloader.domain.model.DownloadRequest
import com.shrey.downloader.domain.model.DownloadResult
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.ShreyError
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.SubtitleSelection
import com.shrey.downloader.domain.model.ThumbnailOutputFormat
import com.shrey.downloader.domain.repository.DownloadEngine
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class YtDlpDownloadEngine(
    private val context: Context,
    private val engineCoordinator: EngineCoordinator,
    private val storagePublisher: MediaStoragePublisher,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : DownloadEngine {

    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val activeHttpCalls = ConcurrentHashMap<String, okhttp3.Call>()

    override suspend fun download(
        request: DownloadRequest,
        onProgress: (DownloadProgress) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        cancelledIds.remove(request.downloadId)

        val workDir = File(context.cacheDir, "shrey_work/${request.downloadId}")
        if (workDir.exists()) {
            workDir.deleteRecursively()
        }
        workDir.mkdirs()

        try {
            onProgress(
                DownloadProgress(
                    downloadId = request.downloadId,
                    stage = DownloadStage.PREPARING,
                    progressPercent = null,
                    message = "Preparing download…"
                )
            )

            if (request.mode == DownloadMode.THUMBNAIL_ONLY) {
                executeThumbnailDownload(request, workDir, onProgress)
            } else {
                executeMediaDownload(request, workDir, onProgress)
            }
        } catch (ce: CancellationException) {
            cancelledIds.add(request.downloadId)
            runCatching { YoutubeDL.getInstance().destroyProcessById(request.downloadId) }
            activeHttpCalls.remove(request.downloadId)?.cancel()
            DownloadResult.Cancelled
        } catch (t: Throwable) {
            if (cancelledIds.contains(request.downloadId)) {
                DownloadResult.Cancelled
            } else {
                DownloadResult.Failure(ErrorTranslator.translate(t))
            }
        } finally {
            activeHttpCalls.remove(request.downloadId)
            runCatching { workDir.deleteRecursively() }
        }
    }

    override suspend fun cancel(downloadId: String) {
        cancelledIds.add(downloadId)
        withContext(Dispatchers.IO) {
            activeHttpCalls.remove(downloadId)?.cancel()
            runCatching { YoutubeDL.getInstance().destroyProcessById(downloadId) }
            runCatching { YoutubeDL.getInstance().destroyProcessById("${downloadId}_sub_manual") }
            runCatching { YoutubeDL.getInstance().destroyProcessById("${downloadId}_sub_auto") }
        }
    }

    private suspend fun executeMediaDownload(
        request: DownloadRequest,
        workDir: File,
        onProgress: (DownloadProgress) -> Unit
    ): DownloadResult {
        val validatedUrl = when (val check = UrlValidator.normalizeAndValidate(request.sourceUrl)) {
            is UrlValidationResult.Invalid -> return DownloadResult.Failure(check.error)
            is UrlValidationResult.Valid -> check.normalizedUrl
        }

        val host = Formatters.extractSafeHost(validatedUrl)
        val remainingCooldown = HostRateLimitTracker.remainingCooldownSeconds(host)
        if (remainingCooldown > 0L) {
            Log.w(
                TAG,
                "stage=media_download outcome=cooldown_blocked host=$host id=${request.downloadId} remaining=${remainingCooldown}s"
            )
            return DownloadResult.Failure(
                ShreyError.RateLimited(
                    details = "Host cooldown active for $host (${remainingCooldown}s remaining)",
                    retryAfterSeconds = remainingCooldown
                )
            )
        }

        if (!UrlValidator.isSafeFormatSelector(request.formatSelector)) {
            return DownloadResult.Failure(
                ShreyError.MissingFormats("Unsafe or malformed format selector")
            )
        }

        val initResult = engineCoordinator.ensureInitialized()
        if (initResult.isFailure) {
            val err = initResult.exceptionOrNull() as? ShreyError
                ?: ShreyError.EngineInitializationFailed(initResult.exceptionOrNull()?.message)
            return DownloadResult.Failure(err)
        }
        val diagnostics = initResult.getOrNull()

        if ((request.requiresMerge ||
                (request.mode == DownloadMode.AUDIO_ONLY && request.audioOutputFormat != AudioOutputFormat.ORIGINAL)) &&
            diagnostics?.ffmpegAvailable != true
        ) {
            return DownloadResult.Failure(
                ShreyError.ConversionFailed("FFmpeg is unavailable for merging or transcoding")
            )
        }

        val outputTemplate = File(workDir, "media_output.%(ext)s").absolutePath
        val cacheDir = engineCoordinator.getYtDlpCacheDir()
        val ytRequest = YoutubeDLRequest(validatedUrl).apply {
            addOption("-f", request.formatSelector)
            addOption("--no-playlist")
            addOption("--no-exec")
            addOption("--no-mtime")
            addOption("--cache-dir", cacheDir.absolutePath)
            addOption("--socket-timeout", "30")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("-o", outputTemplate)

            when (request.mode) {
                DownloadMode.VIDEO_AUDIO -> {
                    if (request.requiresMerge && request.outputExtension.isNotBlank()) {
                        addOption("--merge-output-format", request.outputExtension)
                    }
                }
                DownloadMode.AUDIO_ONLY -> {
                    val targetAudio = request.audioOutputFormat.ytDlpAudioFormat
                    if (targetAudio != null) {
                        addOption("-x")
                        addOption("--audio-format", targetAudio)
                        addOption("--audio-quality", "0")
                        addOption("--add-metadata")
                    }
                }
                DownloadMode.VIDEO_ONLY -> {
                    // Strictly preserve video-only stream without attaching audio
                }
                DownloadMode.THUMBNAIL_ONLY -> Unit
            }

            if (request.mode == DownloadMode.VIDEO_AUDIO || request.mode == DownloadMode.VIDEO_ONLY) {
                applySubtitleOptions(
                    ytRequest = this,
                    selection = request.subtitleSelection,
                    ffmpegAvailable = diagnostics?.ffmpegAvailable == true
                )
            }
        }

        var currentStage = DownloadStage.EXTRACTING
        onProgress(
            DownloadProgress(
                downloadId = request.downloadId,
                stage = currentStage,
                progressPercent = null,
                message = "Extracting streams…"
            )
        )

        val recentDiagnosticLines = ArrayDeque<String>(24)
        try {
            runInterruptible {
                YoutubeDL.getInstance().execute(ytRequest, request.downloadId) { progress, etaInSeconds, line ->
                    if (cancelledIds.contains(request.downloadId)) return@execute
                    if (!line.isNullOrBlank()) {
                        synchronized(recentDiagnosticLines) {
                            if (recentDiagnosticLines.size >= 24) {
                                recentDiagnosticLines.removeFirst()
                            }
                            recentDiagnosticLines.addLast(line.trim())
                        }
                    }
                    val parsed = ProgressParser.parseCallback(
                        downloadId = request.downloadId,
                        progressFloat = progress,
                        etaSeconds = etaInSeconds,
                        line = line,
                        previousStage = currentStage
                    )
                    currentStage = parsed.stage
                    onProgress(parsed)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (cancelledIds.contains(request.downloadId)) {
                return DownloadResult.Cancelled
            }
            val combinedDiagnostics = buildString {
                t.message?.takeIf { it.isNotBlank() }?.let { append(it) }
                val tail = synchronized(recentDiagnosticLines) { recentDiagnosticLines.joinToString("\n") }
                if (tail.isNotBlank() && !this.contains(tail)) {
                    if (isNotEmpty()) append("\n")
                    append(tail)
                }
            }
            val translated = ErrorTranslator.translateMessage(combinedDiagnostics, t)
            val finalError = if (translated is ShreyError.RateLimited) {
                val appliedSeconds = HostRateLimitTracker.recordRateLimit(host, translated.retryAfterSeconds)
                ShreyError.RateLimited(
                    details = translated.technicalDetails,
                    retryAfterSeconds = appliedSeconds
                )
            } else {
                translated
            }
            val summary = ErrorTranslator.summarizeForLog(combinedDiagnostics, t, finalError)
            Log.e(TAG, "stage=media_download outcome=error host=$host id=${request.downloadId} ${summary.toLogString()}")
            return DownloadResult.Failure(finalError)
        }

        if (cancelledIds.contains(request.downloadId)) {
            return DownloadResult.Cancelled
        }
        HostRateLimitTracker.recordSuccess(host)

        val preferredExt = if (request.mode == DownloadMode.AUDIO_ONLY) {
            request.audioOutputFormat.extension.ifBlank { request.outputExtension }
        } else {
            request.outputExtension
        }
        val producedFile = findProducedMediaFile(workDir, preferredExt)
            ?: run {
                val listed = workDir.listFiles()
                    ?.joinToString(", ") { "${it.extension.ifBlank { "noext" }}(${it.length()}B)" }
                    .orEmpty()
                Log.e(
                    TAG,
                    "No valid media output found id=${request.downloadId} mode=${request.mode} audioFmt=${request.audioOutputFormat} workFiles=[$listed]"
                )
                return DownloadResult.Failure(
                    ShreyError.StorageWriteFailed(
                        "yt-dlp completed without producing a valid output file [mode=${request.mode} audioFmt=${request.audioOutputFormat} files=$listed]"
                    )
                )
            }

        if (producedFile.length() <= 0L) {
            Log.e(
                TAG,
                "Produced media file is empty id=${request.downloadId} mode=${request.mode} ext=${producedFile.extension}"
            )
            return DownloadResult.Failure(
                ShreyError.StorageWriteFailed(
                    "Produced media file is empty [mode=${request.mode} ext=${producedFile.extension}]"
                )
            )
        }

        onProgress(
            DownloadProgress(
                downloadId = request.downloadId,
                stage = DownloadStage.SAVING,
                downloadedBytes = producedFile.length(),
                totalBytes = producedFile.length(),
                progressPercent = 98f,
                message = "Saving file to device storage…"
            )
        )

        val actualExtension = producedFile.extension.ifBlank { preferredExt }
        val published = try {
            storagePublisher.publishFile(
                sourceFile = producedFile,
                desiredTitle = request.mediaTitle,
                extension = actualExtension,
                mode = request.mode,
                customTreeUriString = request.destinationTreeUri,
                relativeSubfolder = request.relativeSubfolder
            )
        } catch (t: Throwable) {
            Log.e(
                TAG,
                "Storage publish failed id=${request.downloadId} mode=${request.mode} audioFmt=${request.audioOutputFormat} ext=$actualExtension size=${producedFile.length()} customSaf=${!request.destinationTreeUri.isNullOrBlank()}: ${t::class.java.simpleName}: ${t.message}",
                t
            )
            return DownloadResult.Failure(translateStorageFailure(t))
        }

        val publishedSubtitles = mutableListOf<String>()
        var associatedSubtitleUri: String? = null
        var associatedSubtitleLanguage: String? = null
        var associatedSubtitleFormat: String? = null
        var associatedSubtitleIsAuto = false

        if (request.subtitleSelection.isEnabled &&
            (request.mode == DownloadMode.VIDEO_AUDIO || request.mode == DownloadMode.VIDEO_ONLY)
        ) {
            val subtitleFiles = findProducedSubtitleFiles(workDir)
            for (subFile in subtitleFiles) {
                val subExt = subFile.extension.lowercase().ifBlank { "srt" }
                val langSuffix = extractLanguageSuffixFromSubtitleFile(
                    file = subFile,
                    fallbackLang = request.subtitleSelection.languageCode
                )
                runCatching {
                    storagePublisher.publishSidecarSubtitle(
                        sourceFile = subFile,
                        desiredTitle = request.mediaTitle,
                        languageTag = langSuffix,
                        extension = subExt,
                        customTreeUriString = request.destinationTreeUri,
                        relativeSubfolder = request.relativeSubfolder
                    )
                }.onSuccess { savedSub ->
                    publishedSubtitles += savedSub.displayName
                }
            }
        } else if (request.mode == DownloadMode.AUDIO_ONLY && !cancelledIds.contains(request.downloadId)) {
            val fetchedLyrics = runCatching {
                fetchAndPersistAudioTimedSubtitles(
                    validatedUrl = validatedUrl,
                    request = request,
                    workDir = workDir,
                    cacheDir = cacheDir
                )
            }.onFailure { err ->
                Log.w(
                    TAG,
                    "Non-fatal audio lyrics fetch failed id=${request.downloadId}: ${err::class.java.simpleName}: ${err.message}"
                )
            }.getOrNull()
            if (fetchedLyrics != null) {
                associatedSubtitleUri = fetchedLyrics.uriString
                associatedSubtitleLanguage = fetchedLyrics.languageCode
                associatedSubtitleFormat = fetchedLyrics.format
                associatedSubtitleIsAuto = fetchedLyrics.isAutoGenerated
                fetchedLyrics.sidecarDisplayName?.let { publishedSubtitles += it }
            }
        }

        return DownloadResult.Success(
            destinationUri = published.uriString,
            displayName = published.displayName,
            mimeType = published.mimeType,
            fileSizeBytes = published.sizeBytes,
            subtitleDisplayNames = publishedSubtitles,
            subtitleUri = associatedSubtitleUri,
            subtitleLanguage = associatedSubtitleLanguage,
            subtitleFormat = associatedSubtitleFormat,
            subtitleIsAutoGenerated = associatedSubtitleIsAuto
        )
    }

    private data class SavedAudioLyrics(
        val uriString: String,
        val languageCode: String?,
        val format: String,
        val isAutoGenerated: Boolean,
        val sidecarDisplayName: String? = null
    )

    /**
     * Best-effort, strictly non-fatal timed subtitle retrieval for audio downloads.
     * Prefers manual subtitles over automatic captions and requests timing-rich formats
     * (`json3/vtt/srv3/lrc/srt/best`) without converting to SRT so word-level timestamps survive.
     */
    private suspend fun fetchAndPersistAudioTimedSubtitles(
        validatedUrl: String,
        request: DownloadRequest,
        workDir: File,
        cacheDir: File
    ): SavedAudioLyrics? {
        if (cancelledIds.contains(request.downloadId)) return null
        val host = Formatters.extractSafeHost(validatedUrl)
        if (HostRateLimitTracker.remainingCooldownSeconds(host) > 0L) {
            Log.w(TAG, "Skipping best-effort audio lyrics fetch id=${request.downloadId}: host cooldown active for $host")
            return null
        }

        val explicitSelection = request.subtitleSelection.takeIf { it.isEnabled }
        val fallbackLangs = AudioSubtitleSelector.buildFallbackLanguageCandidates(
            preferredAudioLanguage = request.preferredAudioLanguage
        )
        val explicitLangs = explicitSelection?.languageCodes
            ?.filter { UrlValidator.isSafeSubtitleLanguage(it) }
            ?.distinct()
            .orEmpty()

        var chosenFile: File? = null
        var isAutoGenerated = false
        var preferredLangsForPick: List<String> = explicitLangs.ifEmpty { fallbackLangs }

        // Pass 1: Manual subtitles first (unless MediaInfo explicitly indicated only auto captions exist)
        if (explicitSelection == null || explicitSelection.mode == SubtitleMode.MANUAL) {
            val manualLangs = if (explicitSelection?.mode == SubtitleMode.MANUAL && explicitLangs.isNotEmpty()) {
                explicitLangs
            } else {
                fallbackLangs
            }
            val manualDir = File(workDir, "audio_subs_manual").apply { mkdirs() }
            val manualPass = executeBestEffortSubtitlePass(
                validatedUrl = validatedUrl,
                host = host,
                processId = "${request.downloadId}_sub_manual",
                outputDir = manualDir,
                cacheDir = cacheDir,
                languages = manualLangs,
                autoGenerated = false
            )
            if (manualPass.rateLimited) {
                return null
            }
            chosenFile = AudioSubtitleSelector.pickBestSubtitleFile(manualPass.files, manualLangs)
            if (chosenFile != null) {
                isAutoGenerated = false
                preferredLangsForPick = manualLangs
            }
        }

        // Pass 2: Fall back to automatic captions ONLY when no matching manual subtitle was retrieved
        if (chosenFile == null && !cancelledIds.contains(request.downloadId) &&
            HostRateLimitTracker.remainingCooldownSeconds(host) == 0L
        ) {
            val autoLangs = if (explicitSelection?.mode == SubtitleMode.AUTO && explicitLangs.isNotEmpty()) {
                explicitLangs
            } else {
                fallbackLangs
            }
            val autoDir = File(workDir, "audio_subs_auto").apply { mkdirs() }
            val autoPass = executeBestEffortSubtitlePass(
                validatedUrl = validatedUrl,
                host = host,
                processId = "${request.downloadId}_sub_auto",
                outputDir = autoDir,
                cacheDir = cacheDir,
                languages = autoLangs,
                autoGenerated = true
            )
            if (autoPass.rateLimited) {
                return null
            }
            chosenFile = AudioSubtitleSelector.pickBestSubtitleFile(autoPass.files, autoLangs)
            if (chosenFile != null) {
                isAutoGenerated = true
                preferredLangsForPick = autoLangs
            }
        }

        val subtitleFile = chosenFile ?: return null
        val subExt = subtitleFile.extension.lowercase().ifBlank { "vtt" }
        val langSuffix = extractLanguageSuffixFromSubtitleFile(
            file = subtitleFile,
            fallbackLang = preferredLangsForPick.firstOrNull()
        )

        val offlineSaved = storagePublisher.publishOfflineAudioLyrics(
            downloadId = request.downloadId,
            sourceFile = subtitleFile,
            languageTag = langSuffix,
            extension = subExt
        )

        // When using a custom SAF folder, also save a sidecar copy alongside the audio file
        val sidecarName = if (!request.destinationTreeUri.isNullOrBlank()) {
            runCatching {
                storagePublisher.publishSidecarSubtitle(
                    sourceFile = subtitleFile,
                    desiredTitle = request.mediaTitle,
                    languageTag = langSuffix,
                    extension = subExt,
                    customTreeUriString = request.destinationTreeUri,
                    relativeSubfolder = request.relativeSubfolder
                ).displayName
            }.getOrNull()
        } else {
            null
        }

        return SavedAudioLyrics(
            uriString = offlineSaved.uriString,
            languageCode = langSuffix,
            format = subExt,
            isAutoGenerated = isAutoGenerated,
            sidecarDisplayName = sidecarName
        )
    }

    private data class SubtitlePassResult(
        val files: List<File>,
        val rateLimited: Boolean = false
    )

    private suspend fun executeBestEffortSubtitlePass(
        validatedUrl: String,
        host: String,
        processId: String,
        outputDir: File,
        cacheDir: File,
        languages: List<String>,
        autoGenerated: Boolean
    ): SubtitlePassResult {
        val validLangs = languages
            .map { it.trim() }
            .filter { UrlValidator.isSafeSubtitleLanguage(it) }
            .distinct()
        if (validLangs.isEmpty()) return SubtitlePassResult(emptyList())

        val outputTemplate = File(outputDir, "media_output.%(ext)s").absolutePath
        val subRequest = YoutubeDLRequest(validatedUrl).apply {
            addOption("--skip-download")
            addOption("--no-playlist")
            addOption("--no-exec")
            addOption("--no-mtime")
            addOption("--cache-dir", cacheDir.absolutePath)
            addOption("--socket-timeout", "15")
            addOption("--retries", "1")
            addOption("--ignore-errors")
            if (autoGenerated) {
                addOption("--write-auto-subs")
            } else {
                addOption("--write-subs")
            }
            addOption("--sub-langs", validLangs.joinToString(","))
            addOption("--sub-format", AudioSubtitleSelector.TIMED_SUBTITLE_FORMAT_PRIORITY)
            addOption("-o", outputTemplate)
        }

        var rateLimited = false
        runCatching {
            runInterruptible {
                YoutubeDL.getInstance().execute(subRequest, processId)
            }
        }.onSuccess { response ->
            val stderr = response.err.orEmpty()
            if (stderr.isNotBlank() && ErrorTranslator.isExplicitHttp429(stderr.lowercase())) {
                rateLimited = true
                val retryAfter = ErrorTranslator.parseRetryAfterSeconds(stderr)
                val applied = HostRateLimitTracker.recordRateLimit(host, retryAfter)
                Log.w(TAG, "Best-effort subtitle pass hit HTTP 429 host=$host cooldown=${applied}s")
            }
        }.onFailure { err ->
            val translated = ErrorTranslator.translate(err)
            if (translated is ShreyError.RateLimited) {
                rateLimited = true
                val applied = HostRateLimitTracker.recordRateLimit(host, translated.retryAfterSeconds)
                Log.w(TAG, "Best-effort subtitle pass rate-limited host=$host cooldown=${applied}s")
            }
        }
        return SubtitlePassResult(
            files = findProducedSubtitleFiles(outputDir),
            rateLimited = rateLimited
        )
    }

    private fun executeThumbnailDownload(
        request: DownloadRequest,
        workDir: File,
        onProgress: (DownloadProgress) -> Unit
    ): DownloadResult {
        val thumbUrlRaw = request.formatSelector.ifBlank { request.thumbnailUrl.orEmpty() }
        val validatedUrl = when (val check = UrlValidator.normalizeAndValidate(thumbUrlRaw)) {
            is UrlValidationResult.Invalid -> return DownloadResult.Failure(check.error)
            is UrlValidationResult.Valid -> check.normalizedUrl
        }
        val host = Formatters.extractSafeHost(validatedUrl)
        val remainingCooldown = HostRateLimitTracker.remainingCooldownSeconds(host)
        if (remainingCooldown > 0L) {
            return DownloadResult.Failure(
                ShreyError.RateLimited(
                    details = "Host cooldown active for $host (${remainingCooldown}s remaining)",
                    retryAfterSeconds = remainingCooldown
                )
            )
        }

        onProgress(
            DownloadProgress(
                downloadId = request.downloadId,
                stage = DownloadStage.DOWNLOADING,
                progressPercent = 10f,
                message = "Downloading thumbnail image…"
            )
        )

        val httpRequest = Request.Builder()
            .url(validatedUrl)
            .get()
            .build()

        val call = httpClient.newCall(httpRequest)
        activeHttpCalls[request.downloadId] = call

        val rawFile = File(workDir, "raw_thumbnail")
        var contentTypeExt: String? = null

        call.execute().use { response ->
            if (!response.isSuccessful) {
                val reason = response.message.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                if (response.code == 429) {
                    val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
                    val appliedSeconds = HostRateLimitTracker.recordRateLimit(host, retryAfter)
                    return DownloadResult.Failure(
                        ShreyError.RateLimited(
                            details = "Thumbnail HTTP Error 429$reason",
                            retryAfterSeconds = appliedSeconds
                        )
                    )
                }
                throw IOException("Thumbnail HTTP Error ${response.code}$reason")
            }
            HostRateLimitTracker.recordSuccess(host)
            // Validate final redirected URL as well to block SSRF redirects
            val finalUrl = response.request.url.toString()
            if (UrlValidator.normalizeAndValidate(finalUrl) is UrlValidationResult.Invalid) {
                throw ShreyError.InvalidUrl("Thumbnail redirect target blocked for security")
            }

            val body = response.body ?: throw IOException("Empty thumbnail response")
            val totalLength = body.contentLength().takeIf { it > 0L }
            if (totalLength != null && totalLength > MAX_THUMBNAIL_BYTES) {
                throw ShreyError.StorageWriteFailed("Thumbnail exceeds 25 MB safety limit")
            }

            contentTypeExt = when (body.contentType()?.subtype?.lowercase()) {
                "jpeg", "jpg" -> "jpg"
                "png" -> "png"
                "webp" -> "webp"
                else -> null
            }

            body.byteStream().use { input ->
                FileOutputStream(rawFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    while (true) {
                        if (cancelledIds.contains(request.downloadId)) {
                            return DownloadResult.Cancelled
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        downloaded += read
                        if (downloaded > MAX_THUMBNAIL_BYTES) {
                            throw ShreyError.StorageWriteFailed("Thumbnail exceeded safety size limit")
                        }
                        output.write(buffer, 0, read)
                        val pct = if (totalLength != null) {
                            ((downloaded.toFloat() / totalLength.toFloat()) * 80f).coerceIn(10f, 85f)
                        } else {
                            50f
                        }
                        onProgress(
                            DownloadProgress(
                                downloadId = request.downloadId,
                                stage = DownloadStage.DOWNLOADING,
                                downloadedBytes = downloaded,
                                totalBytes = totalLength,
                                progressPercent = pct,
                                message = "Downloading thumbnail…"
                            )
                        )
                    }
                    output.flush()
                }
            }
        }

        if (cancelledIds.contains(request.downloadId)) {
            return DownloadResult.Cancelled
        }

        val (finalFile, finalExt) = when (request.thumbnailOutputFormat) {
            ThumbnailOutputFormat.ORIGINAL -> {
                rawFile to (contentTypeExt ?: request.outputExtension.ifBlank { "jpg" })
            }
            ThumbnailOutputFormat.JPG -> {
                onProgress(
                    DownloadProgress(
                        downloadId = request.downloadId,
                        stage = DownloadStage.CONVERTING,
                        progressPercent = 90f,
                        message = "Encoding thumbnail as JPG…"
                    )
                )
                val bitmap = BitmapFactory.decodeFile(rawFile.absolutePath)
                    ?: throw ShreyError.ConversionFailed("Could not decode source thumbnail for JPG conversion")
                val outFile = File(workDir, "converted.jpg")
                try {
                    FileOutputStream(outFile).use { fos ->
                        val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                        if (!ok) throw ShreyError.ConversionFailed("JPEG compression failed")
                    }
                } finally {
                    bitmap.recycle()
                }
                outFile to "jpg"
            }
            ThumbnailOutputFormat.PNG -> {
                onProgress(
                    DownloadProgress(
                        downloadId = request.downloadId,
                        stage = DownloadStage.CONVERTING,
                        progressPercent = 90f,
                        message = "Encoding thumbnail as PNG…"
                    )
                )
                val bitmap = BitmapFactory.decodeFile(rawFile.absolutePath)
                    ?: throw ShreyError.ConversionFailed("Could not decode source thumbnail for PNG conversion")
                val outFile = File(workDir, "converted.png")
                try {
                    FileOutputStream(outFile).use { fos ->
                        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        if (!ok) throw ShreyError.ConversionFailed("PNG compression failed")
                    }
                } finally {
                    bitmap.recycle()
                }
                outFile to "png"
            }
        }

        onProgress(
            DownloadProgress(
                downloadId = request.downloadId,
                stage = DownloadStage.SAVING,
                downloadedBytes = finalFile.length(),
                totalBytes = finalFile.length(),
                progressPercent = 98f,
                message = "Saving thumbnail to device…"
            )
        )

        val published = try {
            storagePublisher.publishFile(
                sourceFile = finalFile,
                desiredTitle = request.mediaTitle,
                extension = finalExt,
                mode = DownloadMode.THUMBNAIL_ONLY,
                customTreeUriString = request.destinationTreeUri
            )
        } catch (t: Throwable) {
            return DownloadResult.Failure(translateStorageFailure(t))
        }

        return DownloadResult.Success(
            destinationUri = published.uriString,
            displayName = published.displayName,
            mimeType = published.mimeType,
            fileSizeBytes = published.sizeBytes
        )
    }

    private fun translateStorageFailure(t: Throwable): ShreyError {
        if (t is ShreyError) return t
        val rawDetails = "${t::class.java.simpleName}: ${t.message.orEmpty()}".trim().trimEnd(':')
        val redacted = Formatters.redactTechnicalDiagnostics(rawDetails) ?: t::class.java.simpleName
        val lower = rawDetails.lowercase()
        return if (lower.contains("enospc") || lower.contains("no space left")) {
            ShreyError.InsufficientStorage(redacted)
        } else {
            ShreyError.StorageWriteFailed(redacted)
        }
    }

    private fun findProducedMediaFile(workDir: File, preferredExtension: String? = null): File? {
        val ignoredExtensions = setOf("part", "ytdl", "temp", "tmp") + SUBTITLE_EXTENSIONS
        val candidates = workDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.extension.lowercase() !in ignoredExtensions &&
                    !file.name.endsWith(".part", ignoreCase = true)
            }
            .orEmpty()
        if (candidates.isEmpty()) return null
        val normalizedPreferred = preferredExtension?.trim()?.trimStart('.')?.lowercase().orEmpty()
        if (normalizedPreferred.isNotBlank()) {
            val matchingPreferred = candidates
                .filter { it.extension.lowercase() == normalizedPreferred }
                .maxByOrNull { it.length() }
            if (matchingPreferred != null) return matchingPreferred
        }
        return candidates.maxByOrNull { it.length() }
    }

    private fun findProducedSubtitleFiles(workDir: File): List<File> {
        return workDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.extension.lowercase() in SUBTITLE_EXTENSIONS &&
                    !file.name.endsWith(".part", ignoreCase = true)
            }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    companion object {
        private const val TAG = "YtDlpDownloadEngine"
        private const val MAX_THUMBNAIL_BYTES = 25L * 1024L * 1024L
        internal val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa", "ttml", "lrc", "srv1", "srv2", "srv3", "json3")

        internal fun applySubtitleOptions(
            ytRequest: YoutubeDLRequest,
            selection: SubtitleSelection,
            ffmpegAvailable: Boolean
        ): Boolean {
            if (!selection.isEnabled) return false
            val validLangs = selection.languageCodes
                .map { it.trim() }
                .filter { UrlValidator.isSafeSubtitleLanguage(it) }
                .distinct()
            if (validLangs.isEmpty()) return false

            when (selection.mode) {
                SubtitleMode.MANUAL -> ytRequest.addOption("--write-subs")
                SubtitleMode.AUTO -> ytRequest.addOption("--write-auto-subs")
                SubtitleMode.OFF -> return false
            }
            ytRequest.addOption("--sub-langs", validLangs.joinToString(","))
            ytRequest.addOption("--sub-format", "srt/vtt/best")
            if (ffmpegAvailable) {
                ytRequest.addOption("--convert-subs", "srt")
            }
            return true
        }

        internal fun extractLanguageSuffixFromSubtitleFile(file: File, fallbackLang: String?): String? {
            // yt-dlp names sidecar subtitles like "media_output.en.srt" or "media_output.en-US.vtt"
            val nameWithoutExt = file.nameWithoutExtension
            val candidate = nameWithoutExt.removePrefix("media_output").trimStart('.')
            return candidate.takeIf { UrlValidator.isSafeSubtitleLanguage(it) }
                ?: fallbackLang?.takeIf { UrlValidator.isSafeSubtitleLanguage(it) }
        }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
