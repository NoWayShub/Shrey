package com.shrey.downloader.core.engine

import com.shrey.downloader.core.service.DownloadQueueManager
import com.shrey.downloader.core.validation.UrlValidator
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DefaultVideoQuality
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.SubtitleSelection
import com.shrey.downloader.domain.model.ThumbnailOutputFormat
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YtDlpJsonParserAndFormatMapperTest {

    private val sampleJson = """
        {
          "id": "abc123",
          "webpage_url": "https://example.org/watch?v=abc123",
          "title": "Sample Architecture Film",
          "channel": "Studio Archive",
          "duration": 312,
          "extractor_key": "Vimeo",
          "is_live": false,
          "thumbnail": "https://cdn.example.org/thumb_hd.jpg",
          "thumbnails": [
            {"url": "https://cdn.example.org/thumb_sm.jpg", "width": 320, "height": 180},
            {"url": "https://cdn.example.org/thumb_hd.jpg", "width": 1280, "height": 720}
          ],
          "formats": [
            {"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard"},
            {"format_id": "18", "ext": "mp4", "width": 640, "height": 360, "fps": 30, "vcodec": "avc1.42001E", "acodec": "mp4a.40.2", "filesize": 12000000},
            {"format_id": "137", "ext": "mp4", "width": 1920, "height": 1080, "fps": 60, "vcodec": "avc1.64002a", "acodec": "none", "filesize_approx": 95000000, "dynamic_range": "HDR10"},
            {"format_id": "248", "ext": "webm", "width": 1920, "height": 1080, "fps": 30, "vcodec": "vp9", "acodec": "none", "filesize": 70000000},
            {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "filesize": 5000000},
            {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 160.0, "filesize": 6200000}
          ]
        }
    """.trimIndent()

    @Test
    fun `parses real yt-dlp json and ignores storyboard formats`() {
        val info = YtDlpJsonParser.parseMediaInfo(sampleJson, "https://example.org/watch?v=abc123")
        assertEquals("abc123", info.id)
        assertEquals("Sample Architecture Film", info.title)
        assertEquals("Studio Archive", info.creator)
        assertEquals(312L, info.durationSeconds)
        assertEquals("Vimeo", info.platform)
        assertFalse(info.isLive)
        assertEquals(5, info.formats.size) // Storyboard excluded

        val fmt137 = info.formats.first { it.formatId == "137" }
        assertTrue(fmt137.isFilesizeEstimated)
        assertTrue(fmt137.isHdr)
        assertTrue(fmt137.requiresMerge)
    }

    @Test
    fun `video with audio maps only real extracted resolutions and pairs compatible audio for adaptive streams`() {
        val info = YtDlpJsonParser.parseMediaInfo(sampleJson, "https://example.org/watch?v=abc123")
        val options = FormatSelectionMapper.buildOptions(info, DownloadMode.VIDEO_AUDIO)

        assertTrue(options.isNotEmpty())
        // Must NEVER fabricate 4K or 8K when max extracted height is 1080p
        assertFalse(options.any { it.label.contains("2160p") || it.label.contains("4320p") })

        val best = options.first()
        assertTrue(best.isBestAvailable)
        assertEquals("137+140", best.formatSelector) // mp4 video pairs with compatible m4a audio
        assertEquals("mp4", best.outputExtension)
        assertTrue(best.requiresMerge)

        val direct360 = options.first { it.formatSelector == "18" }
        assertFalse(direct360.requiresMerge)
        assertFalse(direct360.isSizeEstimated)

        // Default quality preference <= 720p selects 360p (highest available <= 720p)
        val selected720 = FormatSelectionMapper.selectDefaultOption(options, DefaultVideoQuality.P720)
        assertEquals("18", selected720?.formatSelector)
    }

    @Test
    fun `audio only supports original and ffmpeg transcoding options truthfully`() {
        val info = YtDlpJsonParser.parseMediaInfo(sampleJson, "https://example.org/watch?v=abc123")
        val originalOpts = FormatSelectionMapper.buildOptions(info, DownloadMode.AUDIO_ONLY, AudioOutputFormat.ORIGINAL)
        val mp3Opts = FormatSelectionMapper.buildOptions(info, DownloadMode.AUDIO_ONLY, AudioOutputFormat.MP3)

        assertEquals("251", originalOpts.first().formatSelector) // Highest bitrate (160 kbps opus)
        assertEquals("webm", originalOpts.first().outputExtension)

        assertEquals("mp3", mp3Opts.first().outputExtension)
        assertTrue(mp3Opts.first().subtitle.contains("FFmpeg transcode"))
    }

    @Test
    fun `video only never attaches audio merge selector`() {
        val info = YtDlpJsonParser.parseMediaInfo(sampleJson, "https://example.org/watch?v=abc123")
        val videoOnlyOpts = FormatSelectionMapper.buildOptions(info, DownloadMode.VIDEO_ONLY)

        assertTrue(videoOnlyOpts.isNotEmpty())
        videoOnlyOpts.forEach { opt ->
            assertFalse(opt.requiresMerge)
            assertFalse(opt.formatSelector.contains("+"))
            assertTrue(opt.primaryFormat?.hasAudio == false)
        }
    }

    @Test
    fun `thumbnail only picks highest resolution thumbnail and honors output format`() {
        val info = YtDlpJsonParser.parseMediaInfo(sampleJson, "https://example.org/watch?v=abc123")
        val pngOpts = FormatSelectionMapper.buildOptions(
            media = info,
            mode = DownloadMode.THUMBNAIL_ONLY,
            thumbnailOutputFormat = ThumbnailOutputFormat.PNG
        )
        assertEquals(1, pngOpts.size)
        assertEquals("https://cdn.example.org/thumb_hd.jpg", pngOpts.first().formatSelector)
        assertEquals("png", pngOpts.first().outputExtension)
        assertEquals("1280 × 720", pngOpts.first().label)
    }

    @Test
    fun `handles missing optional fields and detects live streams`() {
        val liveJson = """{"id": "live1", "is_live": true, "formats": []}"""
        val info = YtDlpJsonParser.parseMediaInfo(liveJson, "https://example.org/live")
        assertTrue(info.isLive)
        assertEquals("Untitled Media", info.title)
        assertNotNull(info.platform)
    }

    @Test
    fun `excludes explicitly DRM-protected formats from parsed streams`() {
        val drmJson = """
            {
              "id": "drm1",
              "title": "Protected Stream Sample",
              "formats": [
                {"format_id": "137", "ext": "mp4", "width": 1920, "height": 1080, "vcodec": "avc1", "acodec": "none", "has_drm": true},
                {"format_id": "18", "ext": "mp4", "width": 640, "height": 360, "vcodec": "avc1", "acodec": "mp4a", "has_drm": false}
              ]
            }
        """.trimIndent()
        val info = YtDlpJsonParser.parseMediaInfo(drmJson, "https://example.org/watch?v=drm1")
        assertEquals(1, info.formats.size)
        assertEquals("18", info.formats.first().formatId)
        val options = FormatSelectionMapper.buildOptions(info, DownloadMode.VIDEO_AUDIO)
        assertFalse(options.any { it.formatSelector.contains("137") })
    }

    @Test
    fun `parses manual and automatic subtitle tracks while filtering live_chat and unsafe codes`() {
        val subJson = """
            {
              "id": "sub_vid",
              "title": "Documentary with Captions",
              "formats": [
                {"format_id": "18", "ext": "mp4", "width": 640, "height": 360, "vcodec": "avc1", "acodec": "mp4a"}
              ],
              "subtitles": {
                "live_chat": [{"ext": "json", "url": "https://example.org/chat.json"}],
                "es": [{"ext": "vtt", "name": "Spanish"}, {"ext": "srt", "name": "Spanish"}],
                "en": [{"ext": "vtt", "name": "English"}],
                "--exec": [{"ext": "vtt", "name": "Injected"}]
              },
              "automatic_captions": {
                "hi": [{"ext": "vtt", "name": "Hindi"}],
                "en-orig": [{"ext": "vtt", "name": "English (Original)"}]
              }
            }
        """.trimIndent()

        val info = YtDlpJsonParser.parseMediaInfo(subJson, "https://www.youtube.com/watch?v=sub_vid")
        assertTrue(info.hasAnySubtitles)
        assertEquals(listOf("en", "es"), info.manualSubtitles.map { it.languageCode })
        assertEquals(listOf("en-orig", "hi"), info.automaticSubtitles.map { it.languageCode })
        assertFalse(info.manualSubtitles.any { it.languageCode == "live_chat" || it.languageCode.startsWith("-") })
    }

    @Test
    fun `allows post_live and was_live streams while keeping active live and upcoming streams blocked`() {
        val postLiveJson = """
            {
              "id": "pl1",
              "title": "Just Finished Keynote",
              "is_live": false,
              "live_status": "post_live",
              "formats": [
                {"format_id": "137", "ext": "mp4", "width": 1920, "height": 1080, "vcodec": "avc1", "acodec": "none"},
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a", "abr": 128.0}
              ]
            }
        """.trimIndent()

        val postLiveInfo = YtDlpJsonParser.parseMediaInfo(postLiveJson, "https://www.youtube.com/watch?v=pl1")
        assertFalse(postLiveInfo.isLive)
        assertTrue(postLiveInfo.isPostLive)
        assertTrue(postLiveInfo.warnings.any { it.contains("recently ended", ignoreCase = true) })
        assertTrue(FormatSelectionMapper.buildOptions(postLiveInfo, DownloadMode.VIDEO_AUDIO).isNotEmpty())

        val wasLiveJson = """{"id": "wl1", "title": "Archived Stream", "is_live": false, "live_status": "was_live", "formats": [{"format_id": "18", "ext": "mp4", "width": 640, "height": 360, "vcodec": "avc1", "acodec": "mp4a"}]}"""
        val wasLiveInfo = YtDlpJsonParser.parseMediaInfo(wasLiveJson, "https://www.youtube.com/watch?v=wl1")
        assertFalse(wasLiveInfo.isLive)
        assertTrue(wasLiveInfo.wasLive)

        val upcomingJson = """{"id": "up1", "title": "Premiere", "is_live": false, "live_status": "is_upcoming", "formats": []}"""
        assertTrue(YtDlpJsonParser.parseMediaInfo(upcomingJson, "https://www.youtube.com/watch?v=up1").isLive)
    }

    @Test
    fun `subtitle download options validate multi-language codes and emit safe yt-dlp flags`() {
        assertTrue(UrlValidator.isSafeSubtitleLanguage("en"))
        assertTrue(UrlValidator.isSafeSubtitleLanguage("zh-Hans"))
        assertTrue(UrlValidator.isSafeSubtitleLanguage("en-orig"))
        assertFalse(UrlValidator.isSafeSubtitleLanguage("--exec"))
        assertFalse(UrlValidator.isSafeSubtitleLanguage("en;rm -rf /"))
        assertFalse(UrlValidator.isSafeSubtitleLanguage(""))

        val manualReq = YoutubeDLRequest("https://www.youtube.com/watch?v=abc")
        val manualApplied = YtDlpDownloadEngine.applySubtitleOptions(
            ytRequest = manualReq,
            selection = SubtitleSelection(
                mode = SubtitleMode.MANUAL,
                languageCodes = listOf("en", "es", "--exec", "fr", "es"),
                languageLabels = listOf("English", "Spanish", "French")
            ),
            ffmpegAvailable = true
        )
        assertTrue(manualApplied)
        val manualArgs = manualReq.buildCommand()
        assertTrue(manualArgs.contains("--write-subs"))
        assertFalse(manualArgs.contains("--write-auto-subs"))
        assertTrue(manualArgs.contains("--sub-langs") && manualArgs.contains("en,es,fr"))
        assertTrue(manualArgs.contains("--convert-subs") && manualArgs.contains("srt"))

        val autoReq = YoutubeDLRequest("https://www.youtube.com/watch?v=abc")
        val autoApplied = YtDlpDownloadEngine.applySubtitleOptions(
            ytRequest = autoReq,
            selection = SubtitleSelection(
                mode = SubtitleMode.AUTO,
                languageCodes = listOf("en-orig", "hi")
            ),
            ffmpegAvailable = false
        )
        assertTrue(autoApplied)
        val autoArgs = autoReq.buildCommand()
        assertTrue(autoArgs.contains("--write-auto-subs"))
        assertFalse(autoArgs.contains("--write-subs"))
        assertTrue(autoArgs.contains("--sub-langs") && autoArgs.contains("en-orig,hi"))
        assertFalse(autoArgs.contains("--convert-subs"))

        // Zero selected languages must behave as Off
        val emptyReq = YoutubeDLRequest("https://www.youtube.com/watch?v=abc")
        assertFalse(
            YtDlpDownloadEngine.applySubtitleOptions(
                ytRequest = emptyReq,
                selection = SubtitleSelection(mode = SubtitleMode.MANUAL, languageCodes = emptyList()),
                ffmpegAvailable = true
            )
        )

        val unsafeReq = YoutubeDLRequest("https://www.youtube.com/watch?v=abc")
        assertFalse(
            YtDlpDownloadEngine.applySubtitleOptions(
                ytRequest = unsafeReq,
                selection = SubtitleSelection(mode = SubtitleMode.MANUAL, languageCodes = listOf("--exec")),
                ffmpegAvailable = true
            )
        )

        assertEquals(
            "en-US",
            YtDlpDownloadEngine.extractLanguageSuffixFromSubtitleFile(File("media_output.en-US.srt"), "en")
        )
    }

    @Test
    fun `multi-language subtitle persistence round-trips across restarts and keeps legacy format compatibility`() {
        val selection = SubtitleSelection(
            mode = SubtitleMode.MANUAL,
            languageCodes = listOf("en", "es", "ja"),
            languageLabels = listOf("English", "Spanish", "Japanese")
        )
        val encoded = DownloadQueueManager.encodeSubtitleSelection(selection)
        assertNotNull(encoded)

        val decoded = DownloadQueueManager.decodeSubtitleSelection(encoded)
        assertNotNull(decoded)
        assertEquals(SubtitleMode.MANUAL, decoded?.mode)
        assertEquals(listOf("en", "es", "ja"), decoded?.languageCodes)
        assertEquals(listOf("English", "Spanish", "Japanese"), decoded?.languageLabels)

        // Legacy single-language stored preference remains readable after upgrade
        val legacy = DownloadQueueManager.decodeSubtitleSelection("AUTO|en-orig|English (Original)")
        assertEquals(SubtitleMode.AUTO, legacy?.mode)
        assertEquals(listOf("en-orig"), legacy?.languageCodes)
        assertEquals(listOf("English (Original)"), legacy?.languageLabels)

        // Off / empty selection encodes to null
        assertEquals(null, DownloadQueueManager.encodeSubtitleSelection(SubtitleSelection.NONE))
        assertEquals(
            null,
            DownloadQueueManager.encodeSubtitleSelection(
                SubtitleSelection(mode = SubtitleMode.MANUAL, languageCodes = emptyList())
            )
        )
    }

    @Test
    fun `portrait video labels resolution using shorter dimension and never mislabels 1080x1920 as 1920p`() {
        val portraitJson = """
            {
              "id": "short1",
              "title": "Vertical City Timelapse",
              "formats": [
                {"format_id": "v1080", "ext": "mp4", "width": 1080, "height": 1920, "fps": 30, "vcodec": "avc1.64002a", "acodec": "none", "filesize": 24000000},
                {"format_id": "v720", "ext": "mp4", "width": 720, "height": 1280, "fps": 30, "vcodec": "avc1.4d401f", "acodec": "none", "filesize": 12000000},
                {"format_id": "v360", "ext": "mp4", "width": 360, "height": 640, "fps": 30, "vcodec": "avc1.42001e", "acodec": "mp4a.40.2", "filesize": 4000000},
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "filesize": 2000000}
              ]
            }
        """.trimIndent()

        val info = YtDlpJsonParser.parseMediaInfo(portraitJson, "https://www.youtube.com/shorts/short1")
        val f1080 = info.formats.first { it.formatId == "v1080" }
        assertTrue(f1080.isPortrait)
        assertEquals(1080, f1080.qualityTierHeight)
        assertEquals("1080p", f1080.compactResolutionLabel)
        assertEquals("1080p · 1080×1920", f1080.resolutionLabel)

        val options = FormatSelectionMapper.buildOptions(info, DownloadMode.VIDEO_AUDIO)
        assertFalse(options.any { it.label.contains("1920p") || it.label.contains("1280p") || it.label.contains("640p") })
        assertTrue(options.any { it.label.contains("1080p · 1080×1920") })

        val cap720 = FormatSelectionMapper.selectDefaultOption(options, DefaultVideoQuality.P720)
        assertEquals("v720+140", cap720?.formatSelector)
    }
}

