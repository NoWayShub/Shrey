package com.shrey.downloader.core.engine

import com.shrey.downloader.core.validation.UrlValidator
import com.shrey.downloader.domain.model.MediaInfo
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.SubtitleSelection
import com.shrey.downloader.domain.model.SubtitleTrack
import java.io.File
import java.util.Locale

/**
 * Selects the best matching-language timed subtitle track for audio downloads.
 *
 * Rules:
 * 1. Prefer manual subtitles over automatic captions whenever a matching-language manual track exists.
 * 2. Prefer the source media's original language (explicit `language` metadata or `*-orig` track),
 *    then device locale language, then English fallback.
 * 3. Preserve timing-rich formats (`json3` > `vtt` > `srv3` > `lrc` > `srt`) so genuine word-level
 *    timestamps survive intact when available.
 */
object AudioSubtitleSelector {

    const val TIMED_SUBTITLE_FORMAT_PRIORITY = "json3/vtt/srv3/lrc/srt/best"

    private val formatRank = mapOf(
        "json3" to 0,
        "vtt" to 1,
        "srv3" to 2,
        "lrc" to 3,
        "srt" to 4,
        "srv2" to 5,
        "srv1" to 6,
        "ttml" to 7,
        "ass" to 8,
        "ssa" to 9
    )

    fun selectForMedia(
        media: MediaInfo,
        deviceLanguage: String = Locale.getDefault().language
    ): SubtitleSelection {
        val preferredBases = buildPreferredBaseLanguages(
            mediaLanguage = media.language,
            manualTracks = media.manualSubtitles,
            autoTracks = media.automaticSubtitles,
            deviceLanguage = deviceLanguage
        )

        val bestManual = findBestMatchingTrack(media.manualSubtitles, preferredBases)
        if (bestManual != null) {
            return SubtitleSelection(
                mode = SubtitleMode.MANUAL,
                languageCodes = listOf(bestManual.languageCode),
                languageLabels = listOf(bestManual.languageName),
                preferredExtension = preferredExtension(bestManual.availableExtensions)
            )
        }

        val bestAuto = findBestMatchingTrack(media.automaticSubtitles, preferredBases)
        if (bestAuto != null) {
            return SubtitleSelection(
                mode = SubtitleMode.AUTO,
                languageCodes = listOf(bestAuto.languageCode),
                languageLabels = listOf(bestAuto.languageName),
                preferredExtension = preferredExtension(bestAuto.availableExtensions)
            )
        }

        return SubtitleSelection.NONE
    }

    /**
     * Builds a bounded list of safe language codes for yt-dlp `--sub-langs` when an audio download
     * runs without pre-extracted [MediaInfo] (e.g., playlist/channel audio batches or retries).
     */
    fun buildFallbackLanguageCandidates(
        preferredAudioLanguage: String?,
        deviceLanguage: String = Locale.getDefault().language
    ): List<String> {
        val candidates = linkedSetOf<String>()

        fun addLanguageVariants(raw: String?) {
            val cleaned = raw?.trim()?.takeIf { UrlValidator.isSafeSubtitleLanguage(it) } ?: return
            val base = normalizeBaseLanguage(cleaned)
            if (base.isNotBlank() && UrlValidator.isSafeSubtitleLanguage(base)) {
                candidates += "$base-orig"
                candidates += base
            }
            if (cleaned.lowercase(Locale.ROOT) != base) {
                candidates += cleaned
            }
        }

        addLanguageVariants(preferredAudioLanguage)
        addLanguageVariants(deviceLanguage)
        addLanguageVariants("en")
        return candidates.toList()
    }

    /**
     * Chooses the single best timed subtitle file from a yt-dlp working folder based on
     * format timing fidelity (`json3` > `vtt` > `srv3` > `lrc` > `srt`) and language priority.
     */
    fun pickBestSubtitleFile(
        files: List<File>,
        preferredLanguages: List<String>
    ): File? {
        if (files.isEmpty()) return null
        val preferredBases = preferredLanguages
            .mapNotNull { normalizeBaseLanguage(it).takeIf { base -> base.isNotBlank() } }
            .distinct()

        return files.minWithOrNull(
            compareBy<File>(
                { file ->
                    val lang = YtDlpDownloadEngine.extractLanguageSuffixFromSubtitleFile(file, null)
                    languageMatchRank(lang, preferredBases)
                },
                { file ->
                    formatRank[file.extension.lowercase(Locale.ROOT)] ?: 100
                },
                { file -> file.name.lowercase(Locale.ROOT) }
            )
        )
    }

    private fun buildPreferredBaseLanguages(
        mediaLanguage: String?,
        manualTracks: List<SubtitleTrack>,
        autoTracks: List<SubtitleTrack>,
        deviceLanguage: String
    ): List<String> {
        val bases = linkedSetOf<String>()

        mediaLanguage?.let { normalizeBaseLanguage(it) }
            ?.takeIf { it.isNotBlank() }
            ?.let { bases += it }

        // YouTube tags the video's native spoken language track with "-orig"
        (manualTracks + autoTracks)
            .filter { it.languageCode.endsWith("-orig", ignoreCase = true) }
            .mapNotNull { normalizeBaseLanguage(it.languageCode).takeIf { b -> b.isNotBlank() } }
            .forEach { bases += it }

        normalizeBaseLanguage(deviceLanguage)
            .takeIf { it.isNotBlank() }
            ?.let { bases += it }

        bases += "en"
        return bases.toList()
    }

    private fun findBestMatchingTrack(
        tracks: List<SubtitleTrack>,
        preferredBases: List<String>
    ): SubtitleTrack? {
        if (tracks.isEmpty()) return null

        for (base in preferredBases) {
            val matches = tracks.filter { normalizeBaseLanguage(it.languageCode) == base }
            if (matches.isNotEmpty()) {
                return matches.minWithOrNull(
                    compareBy<SubtitleTrack>(
                        { trackVariantPriority(it.languageCode, base) },
                        { bestFormatRank(it.availableExtensions) },
                        { it.languageCode.lowercase(Locale.ROOT) }
                    )
                )
            }
        }
        return null
    }

    private fun trackVariantPriority(languageCode: String, base: String): Int {
        val lower = languageCode.lowercase(Locale.ROOT)
        return when {
            lower == "$base-orig" -> 0
            lower == base -> 1
            lower.startsWith("$base-") || lower.startsWith("${base}_") -> 2
            else -> 3
        }
    }

    private fun languageMatchRank(fileLanguage: String?, preferredBases: List<String>): Int {
        if (fileLanguage.isNullOrBlank()) return preferredBases.size * 10 + 9
        val base = normalizeBaseLanguage(fileLanguage)
        val baseIndex = preferredBases.indexOf(base)
        if (baseIndex < 0) return preferredBases.size * 10 + 5
        return baseIndex * 10 + trackVariantPriority(fileLanguage, base)
    }

    private fun bestFormatRank(extensions: List<String>): Int {
        return extensions.minOfOrNull { formatRank[it.lowercase(Locale.ROOT)] ?: 100 } ?: 100
    }

    private fun preferredExtension(extensions: List<String>): String {
        return extensions.minByOrNull { formatRank[it.lowercase(Locale.ROOT)] ?: 100 }
            ?.lowercase(Locale.ROOT)
            ?: "vtt"
    }

    internal fun normalizeBaseLanguage(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        val withoutOrig = trimmed.removeSuffix("-orig")
        return withoutOrig.substringBefore('-').substringBefore('_')
    }
}
