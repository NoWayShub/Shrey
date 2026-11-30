package com.shrey.downloader.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile

class YtDlpArchiveInspectorTest {

    private fun findBundledYtDlp(): File {
        val candidates = listOf(
            File("src/main/res/raw/ytdlp"),
            File("app/src/main/res/raw/ytdlp")
        )
        val bundledFile = candidates.firstOrNull { it.exists() }
        assertTrue("Expected bundled res/raw/ytdlp archive to exist", bundledFile != null)
        return bundledFile!!
    }

    @Test
    fun `bundled raw ytdlp archive matches expected 2026_11_23 release ejs 0_8_0 and Android QuickJS patches`() {
        val bundledFile = findBundledYtDlp()

        val info = YtDlpArchiveInspector.inspect(bundledFile)
        assertEquals(EngineCoordinator.BUNDLED_YT_DLP_VERSION, info.ytDlpVersion)
        assertEquals("2026.11.23", info.ytDlpVersion)
        assertEquals(EngineCoordinator.BUNDLED_EJS_VERSION, info.ejsVersion)
        assertEquals("0.8.0", info.ejsVersion)
        assertTrue("Expected bundled yt_dlp_ejs solver scripts to be present", info.hasEjsSolverScripts)

        val sha256 = YtDlpArchiveInspector.computeSha256(bundledFile)
        assertNotNull(sha256)
        assertEquals(64, sha256!!.length)

        ZipFile(bundledFile).use { zip ->
            val jsRuntimePy = zip.getInputStream(zip.getEntry("yt_dlp/utils/_jsruntime.py"))
                .bufferedReader().use { it.readText() }
            val quickJsProviderPy = zip.getInputStream(zip.getEntry("yt_dlp/extractor/youtube/jsc/_builtin/quickjs.py"))
                .bufferedReader().use { it.readText() }

            assertTrue(
                "Expected multiline QuickJS version regex in _jsruntime.py",
                jsRuntimePy.contains("(?m)^QuickJS")
            )
            assertTrue(
                "Expected Android LD_LIBRARY_PATH sanitization helper in _jsruntime.py",
                jsRuntimePy.contains("_quickjs_subprocess_env")
            )
            assertTrue(
                "Expected expanded QuickJS --stack-size flag in quickjs.py",
                quickJsProviderPy.contains("--stack-size") && quickJsProviderPy.contains("4194304")
            )
            assertTrue(
                "Expected sanitized env usage in quickjs.py",
                quickJsProviderPy.contains("_quickjs_subprocess_env")
            )
        }
    }

    @Test
    fun `hash-based refresh upgrades older or differently patched bundled engine without overwriting newer verified engine`() {
        val bundledHash = "aaaa1111bbbb2222cccc3333dddd4444eeee5555ffff66667777888899990000"
        val differentHash = "1111aaaa2222bbbb3333cccc4444dddd5555eeee6666ffff7777888899990000"

        // Older bundled version (2026.10.26) must refresh to 2026.11.23
        assertTrue(
            EngineCoordinator.shouldRefreshExtractedEngine(
                existingInfo = YtDlpArchiveInfo("2026.10.26", "0.8.0", hasEjsSolverScripts = true),
                extractedHash = differentHash,
                bundledHash = bundledHash
            )
        )

        // Same version (2026.11.23) with mismatched SHA-256 must refresh to patched bundled archive
        assertTrue(
            EngineCoordinator.shouldRefreshExtractedEngine(
                existingInfo = YtDlpArchiveInfo("2026.11.23", "0.8.0", hasEjsSolverScripts = true),
                extractedHash = differentHash,
                bundledHash = bundledHash
            )
        )

        // Same version (2026.11.23) with identical SHA-256 and valid EJS must stay untouched
        assertFalse(
            EngineCoordinator.shouldRefreshExtractedEngine(
                existingInfo = YtDlpArchiveInfo("2026.11.23", "0.8.0", hasEjsSolverScripts = true),
                extractedHash = bundledHash,
                bundledHash = bundledHash
            )
        )

        // Newer verified engine (2026.12.01) with valid EJS must NEVER be overwritten
        assertFalse(
            EngineCoordinator.shouldRefreshExtractedEngine(
                existingInfo = YtDlpArchiveInfo("2026.12.01", "0.8.0", hasEjsSolverScripts = true),
                extractedHash = differentHash,
                bundledHash = bundledHash
            )
        )

        // Missing EJS solver scripts must trigger refresh
        assertTrue(
            EngineCoordinator.shouldRefreshExtractedEngine(
                existingInfo = YtDlpArchiveInfo("2026.11.23", "0.8.0", hasEjsSolverScripts = false),
                extractedHash = bundledHash,
                bundledHash = bundledHash
            )
        )
    }

    @Test
    fun `compares date-based yt-dlp versions accurately`() {
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan("2025.11.12", "2026.11.23"))
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan("2026.10.26", "2026.11.23"))
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan("2026.11.22", "2026.11.23"))
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan(null, "2026.11.23"))
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan("", "2026.11.23"))
        assertTrue(YtDlpArchiveInspector.isVersionOlderThan("invalid", "2026.11.23"))

        assertFalse(YtDlpArchiveInspector.isVersionOlderThan("2026.11.23", "2026.11.23"))
        assertFalse(YtDlpArchiveInspector.isVersionOlderThan("2026.11.24", "2026.11.23"))
        assertFalse(YtDlpArchiveInspector.isVersionOlderThan("2026.11.23.232810", "2026.11.23"))
        assertFalse(YtDlpArchiveInspector.isVersionOlderThan("2027.01.01", "2026.11.23"))
    }

    @Test
    fun `compares semver ejs versions and computes sha256 accurately`() {
        assertTrue(YtDlpArchiveInspector.isSemverOlderThan("0.3.1", "0.8.0"))
        assertTrue(YtDlpArchiveInspector.isSemverOlderThan("0.7.9", "0.8.0"))
        assertTrue(YtDlpArchiveInspector.isSemverOlderThan(null, "0.8.0"))
        assertFalse(YtDlpArchiveInspector.isSemverOlderThan("0.8.0", "0.8.0"))
        assertFalse(YtDlpArchiveInspector.isSemverOlderThan("0.8.1", "0.8.0"))
        assertFalse(YtDlpArchiveInspector.isSemverOlderThan("1.0.0", "0.8.0"))

        val digest = YtDlpArchiveInspector.computeSha256(ByteArrayInputStream("shrey".toByteArray()))
        assertEquals(64, digest?.length)
    }

    @Test
    fun `parses QuickJS version even when Android linker prints leading warnings`() {
        val standard = "QuickJS version 2025-04-26\nusage: qjs [options] [file [args]]"
        assertEquals("2025-04-26", EngineCoordinator.parseQuickJsVersion(standard))

        val withLinkerWarning = """
            WARNING: linker: Warning: unable to normalize "" (ignoring)
            QuickJS version 2025-04-26
            usage: qjs [options] [file [args]]
        """.trimIndent()
        assertEquals("2025-04-26", EngineCoordinator.parseQuickJsVersion(withLinkerWarning))

        val quickJsNg = "QuickJS-ng version 0.10.1\nusage: qjs"
        assertEquals("0.10.1", EngineCoordinator.parseQuickJsVersion(quickJsNg))

        assertNull(EngineCoordinator.parseQuickJsVersion("permission denied"))
    }

    @Test
    fun `extractUserWarnings preserves genuine runtime solver execution challenge and SABR warnings`() {
        assertTrue(YtDlpMediaExtractor.extractUserWarnings("").isEmpty())

        val missingRuntimeWarnings = YtDlpMediaExtractor.extractUserWarnings(
            "WARNING: [youtube] No supported JavaScript runtime could be found."
        )
        assertEquals(1, missingRuntimeWarnings.size)
        assertTrue(missingRuntimeWarnings.first().contains("JavaScript runtime"))

        val missingSolverWarnings = YtDlpMediaExtractor.extractUserWarnings(
            "WARNING: [youtube] [jsc:quickjs] No usable challenge solver script found (remote component ejs:github disabled)"
        )
        assertEquals(1, missingSolverWarnings.size)
        assertTrue(missingSolverWarnings.first().contains("EJS challenge solver scripts"))

        val quickJsErrorWarnings = YtDlpMediaExtractor.extractUserWarnings(
            "WARNING: [youtube] [jsc:quickjs] Error running quickjs process (returncode: 1): InternalError: stack overflow"
        )
        assertEquals(1, quickJsErrorWarnings.size)
        assertTrue(quickJsErrorWarnings.first().contains("QuickJS"))

        val challengeWarnings = YtDlpMediaExtractor.extractUserWarnings(
            "WARNING: [youtube] n challenge solving failed: Some formats may be missing.\n" +
                "WARNING: [youtube] YouTube is forcing SABR streaming for this client."
        )
        assertEquals(2, challengeWarnings.size)
        assertTrue(challengeWarnings[0].contains("JavaScript challenge could not be solved locally"))
        assertTrue(challengeWarnings[1].contains("SABR"))
    }

    @Test
    fun `handles missing archive gracefully without throwing`() {
        val info = YtDlpArchiveInspector.inspect(File("nonexistent_ytdlp_archive.zip"))
        assertNull(info.ytDlpVersion)
        assertNull(info.ejsVersion)
        assertFalse(info.hasEjsSolverScripts)
        assertFalse(info.hasCoreSolverScript)
        assertFalse(info.hasLibSolverScript)
    }

    @Test
    fun `prefix-aware stream inspector parses shebang-prefixed bundled ytdlp archive without ZipFile`() {
        val bundledFile = findBundledYtDlp()
        val zipOffset = YtDlpArchiveInspector.findZipLocalHeaderOffset(bundledFile)
        assertTrue(
            "Expected bundled raw/ytdlp to have a leading shebang prefix before PK header (offset=$zipOffset)",
            zipOffset > 0L
        )

        val streamInfo = YtDlpArchiveInspector.inspectPrefixAwareStream(bundledFile)
        assertEquals(EngineCoordinator.BUNDLED_YT_DLP_VERSION, streamInfo.ytDlpVersion)
        assertEquals(EngineCoordinator.BUNDLED_EJS_VERSION, streamInfo.ejsVersion)
        assertTrue(streamInfo.hasCoreSolverScript)
        assertTrue(streamInfo.hasLibSolverScript)
        assertTrue(streamInfo.hasEjsSolverScripts)
    }

    @Test
    fun `prefix-aware stream inspector accurately flags genuinely missing or incomplete solver scripts`() {
        val tempFile = File.createTempFile("shrey_incomplete_ejs_", ".zip")
        try {
            tempFile.outputStream().use { out ->
                out.write("#!/usr/bin/env python3\n".toByteArray(Charsets.UTF_8))
                java.util.zip.ZipOutputStream(out).use { zos ->
                    zos.putNextEntry(java.util.zip.ZipEntry(YtDlpArchiveInspector.ENTRY_YT_DLP_VERSION))
                    zos.write("__version__ = '2026.11.23'\n".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(java.util.zip.ZipEntry(YtDlpArchiveInspector.ENTRY_EJS_VERSION))
                    zos.write("__version__ = version = '0.8.0'\n".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // Include core.min.js ONLY; deliberately omit lib.min.js
                    zos.putNextEntry(java.util.zip.ZipEntry(YtDlpArchiveInspector.ENTRY_EJS_CORE_SOLVER))
                    zos.write("/* core */".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            val info = YtDlpArchiveInspector.inspectPrefixAwareStream(tempFile)
            assertEquals("2026.11.23", info.ytDlpVersion)
            assertEquals("0.8.0", info.ejsVersion)
            assertTrue(info.hasCoreSolverScript)
            assertFalse(info.hasLibSolverScript)
            assertFalse("Must never report complete EJS when lib.min.js is missing", info.hasEjsSolverScripts)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `evaluateEjsDiagnostics distinguishes installed loadable and executable states without suppressing real failures`() {
        val validArchive = YtDlpArchiveInfo(
            ytDlpVersion = "2026.11.23",
            ejsVersion = "0.8.0",
            hasEjsSolverScripts = true,
            hasCoreSolverScript = true,
            hasLibSolverScript = true
        )
        val okJs = EngineCoordinator.JsRuntimeProbeResult(
            displayName = "QuickJS 2025-04-26 (libqjs.so)",
            executableVerified = true
        )
        val okPython = EngineCoordinator.parseEjsPythonProbeOutput("SHREY_EJS_OK|0.8.0|6945|147561")
        assertNotNull(okPython)
        assertTrue(okPython!!.loadable)

        // 1. All 3 verified -> READY
        val ready = EngineCoordinator.evaluateEjsDiagnostics(
            archiveInfo = validArchive,
            pythonLoadProbe = okPython,
            jsProbe = okJs,
            pythonVersion = "Python 3.12"
        )
        assertEquals(com.shrey.downloader.domain.model.EjsSolverDiagnosticState.READY, ready.state)
        assertTrue(ready.installed && ready.loadable && ready.executable)
        assertTrue(ready.statusLabel.contains("Installed · Loadable · Executable"))

        // 2. Installed & loadable, but QuickJS execution failed -> LOADABLE_NO_RUNTIME
        val noRuntime = EngineCoordinator.evaluateEjsDiagnostics(
            archiveInfo = validArchive,
            pythonLoadProbe = okPython,
            jsProbe = EngineCoordinator.JsRuntimeProbeResult(
                displayName = "QuickJS (libqjs.so)",
                executableVerified = false,
                failureReason = "QuickJS script execution failed"
            ),
            pythonVersion = "Python 3.12"
        )
        assertEquals(com.shrey.downloader.domain.model.EjsSolverDiagnosticState.LOADABLE_NO_RUNTIME, noRuntime.state)
        assertTrue(noRuntime.installed && noRuntime.loadable)
        assertFalse(noRuntime.executable)

        // 3. Installed on disk, but Python failed to import -> INSTALLED_NOT_LOADABLE
        val loadFailed = EngineCoordinator.evaluateEjsDiagnostics(
            archiveInfo = validArchive,
            pythonLoadProbe = EngineCoordinator.EjsPythonLoadProbeResult(
                attempted = true,
                loadable = false,
                failureReason = "ModuleNotFoundError: No module named 'yt_dlp_ejs'"
            ),
            jsProbe = okJs,
            pythonVersion = "Python 3.12"
        )
        assertEquals(com.shrey.downloader.domain.model.EjsSolverDiagnosticState.INSTALLED_NOT_LOADABLE, loadFailed.state)
        assertTrue(loadFailed.installed)
        assertFalse(loadFailed.loadable)
        assertFalse(loadFailed.executable)
        assertTrue(loadFailed.runtimeNote.contains("ModuleNotFoundError"))

        // 4. Incomplete (missing lib.min.js) -> INCOMPLETE, never suppressed
        val incomplete = EngineCoordinator.evaluateEjsDiagnostics(
            archiveInfo = YtDlpArchiveInfo(
                ytDlpVersion = "2026.11.23",
                ejsVersion = "0.8.0",
                hasEjsSolverScripts = false,
                hasCoreSolverScript = true,
                hasLibSolverScript = false
            ),
            pythonLoadProbe = EngineCoordinator.EjsPythonLoadProbeResult(attempted = true, loadable = false),
            jsProbe = okJs,
            pythonVersion = "Python 3.12"
        )
        assertEquals(com.shrey.downloader.domain.model.EjsSolverDiagnosticState.INCOMPLETE, incomplete.state)
        assertTrue(incomplete.statusLabel.contains("lib.min.js"))

        // 5. Genuinely missing both scripts -> MISSING, never suppressed
        val missing = EngineCoordinator.evaluateEjsDiagnostics(
            archiveInfo = YtDlpArchiveInfo(
                ytDlpVersion = "2026.11.23",
                ejsVersion = null,
                hasEjsSolverScripts = false,
                hasCoreSolverScript = false,
                hasLibSolverScript = false
            ),
            pythonLoadProbe = EngineCoordinator.EjsPythonLoadProbeResult(attempted = true, loadable = false),
            jsProbe = okJs,
            pythonVersion = "Python 3.12"
        )
        assertEquals(com.shrey.downloader.domain.model.EjsSolverDiagnosticState.MISSING, missing.state)
        assertFalse(missing.installed)
        assertTrue(missing.runtimeNote.contains("yt-dlp-ejs solver scripts missing"))
    }
}

