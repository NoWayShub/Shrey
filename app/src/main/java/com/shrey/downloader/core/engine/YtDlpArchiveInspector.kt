package com.shrey.downloader.core.engine

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class YtDlpArchiveInfo(
    val ytDlpVersion: String?,
    val ejsVersion: String?,
    val hasEjsSolverScripts: Boolean = false,
    val hasCoreSolverScript: Boolean = hasEjsSolverScripts,
    val hasLibSolverScript: Boolean = hasEjsSolverScripts
)

/**
 * Inspects a yt-dlp zipimport archive on disk (the format used by both upstream yt-dlp releases
 * and youtubedl-android's R.raw.ytdlp) without spawning a Python process.
 *
 * Important Android compatibility detail:
 * Upstream yt-dlp zipimport archives begin with a `#!/usr/bin/env python3\n` shebang prefix before
 * the ZIP local file header (`PK\x03\x04`). Android 14+ ART's hardened `java.util.zip.ZipFile`
 * rejects non-ZIP leading bytes with `ZipException`, which previously caused false-negative
 * diagnostics reporting yt-dlp-ejs solver scripts as missing. When `ZipFile` fails or yields empty
 * metadata, [inspect] falls back to [inspectPrefixAwareStream], locating `PK\x03\x04` and reading
 * entries via `ZipInputStream`.
 */
object YtDlpArchiveInspector {

    internal const val ENTRY_YT_DLP_VERSION = "yt_dlp/version.py"
    internal const val ENTRY_EJS_VERSION = "yt_dlp_ejs/_version.py"
    internal const val ENTRY_EJS_CORE_SOLVER = "yt_dlp_ejs/yt/solver/core.min.js"
    internal const val ENTRY_EJS_LIB_SOLVER = "yt_dlp_ejs/yt/solver/lib.min.js"

    private const val MAX_PREFIX_SCAN_BYTES = 4096
    private val ytDlpVersionRegex = Regex("""__version__\s*=\s*['"]([^'"]+)['"]""")
    private val ejsVersionRegex = Regex("""__version__\s*=\s*(?:version\s*=\s*)?['"]([^'"]+)['"]""")

    fun inspect(archiveFile: File): YtDlpArchiveInfo {
        if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() <= 0L) {
            return YtDlpArchiveInfo(
                ytDlpVersion = null,
                ejsVersion = null,
                hasEjsSolverScripts = false,
                hasCoreSolverScript = false,
                hasLibSolverScript = false
            )
        }

        val zipFileResult = inspectWithZipFile(archiveFile)
        if (zipFileResult != null &&
            (zipFileResult.ytDlpVersion != null || zipFileResult.ejsVersion != null || zipFileResult.hasEjsSolverScripts)
        ) {
            return zipFileResult
        }

        return inspectPrefixAwareStream(archiveFile)
    }

    private fun inspectWithZipFile(archiveFile: File): YtDlpArchiveInfo? {
        return runCatching {
            ZipFile(archiveFile).use { zip ->
                val ytDlpVersion = zip.getEntry(ENTRY_YT_DLP_VERSION)?.let { entry ->
                    val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    ytDlpVersionRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                }
                val ejsVersion = zip.getEntry(ENTRY_EJS_VERSION)?.let { entry ->
                    val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    ejsVersionRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                }
                val hasCore = zip.getEntry(ENTRY_EJS_CORE_SOLVER)?.let { entry ->
                    entry.size > 0L || zip.getInputStream(entry).use { it.read() != -1 }
                } == true
                val hasLib = zip.getEntry(ENTRY_EJS_LIB_SOLVER)?.let { entry ->
                    entry.size > 0L || zip.getInputStream(entry).use { it.read() != -1 }
                } == true
                YtDlpArchiveInfo(
                    ytDlpVersion = ytDlpVersion,
                    ejsVersion = ejsVersion,
                    hasEjsSolverScripts = hasCore && hasLib,
                    hasCoreSolverScript = hasCore,
                    hasLibSolverScript = hasLib
                )
            }
        }.getOrNull()
    }

    /**
     * Parses a standard ZIP or shebang-prefixed Python zipimport archive by seeking directly to
     * the first `PK\x03\x04` local file header and streaming entries via [ZipInputStream].
     */
    internal fun inspectPrefixAwareStream(archiveFile: File): YtDlpArchiveInfo {
        val empty = YtDlpArchiveInfo(
            ytDlpVersion = null,
            ejsVersion = null,
            hasEjsSolverScripts = false,
            hasCoreSolverScript = false,
            hasLibSolverScript = false
        )
        if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() <= 0L) {
            return empty
        }
        val zipOffset = findZipLocalHeaderOffset(archiveFile)
        if (zipOffset < 0L) return empty

        return runCatching {
            FileInputStream(archiveFile).use { raw ->
                if (!skipExactBytes(raw, zipOffset)) return@runCatching empty
                ZipInputStream(BufferedInputStream(raw, 32 * 1024)).use { zis ->
                    var ytDlpVersion: String? = null
                    var ejsVersion: String? = null
                    var hasCore = false
                    var hasLib = false

                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val name = entry.name.trimStart('/')
                        when (name) {
                            ENTRY_YT_DLP_VERSION -> {
                                val text = zis.readBytes().toString(Charsets.UTF_8)
                                ytDlpVersion = ytDlpVersionRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                            }
                            ENTRY_EJS_VERSION -> {
                                val text = zis.readBytes().toString(Charsets.UTF_8)
                                ejsVersion = ejsVersionRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                            }
                            ENTRY_EJS_CORE_SOLVER -> {
                                hasCore = hasNonEmptyEntryData(zis)
                            }
                            ENTRY_EJS_LIB_SOLVER -> {
                                hasLib = hasNonEmptyEntryData(zis)
                            }
                        }
                        zis.closeEntry()
                        if (ytDlpVersion != null && ejsVersion != null && hasCore && hasLib) {
                            break
                        }
                    }

                    YtDlpArchiveInfo(
                        ytDlpVersion = ytDlpVersion,
                        ejsVersion = ejsVersion,
                        hasEjsSolverScripts = hasCore && hasLib,
                        hasCoreSolverScript = hasCore,
                        hasLibSolverScript = hasLib
                    )
                }
            }
        }.getOrDefault(empty)
    }

    /**
     * Checks whether `yt_dlp_ejs` was installed unpacked inside embedded Python's `site-packages`
     * directory (secondary discovery location alongside the yt-dlp zipimport archive).
     */
    fun inspectUnpackedSitePackages(pythonLibDir: File): YtDlpArchiveInfo? {
        if (!pythonLibDir.exists() || !pythonLibDir.isDirectory) return null
        val pythonDirs = pythonLibDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("python3.") }
            .orEmpty()
        for (pyDir in pythonDirs) {
            val ejsRoot = File(pyDir, "site-packages/yt_dlp_ejs")
            if (!ejsRoot.isDirectory) continue
            val versionFile = File(ejsRoot, "_version.py")
            val ejsVersion = if (versionFile.isFile) {
                runCatching {
                    val text = versionFile.readText(Charsets.UTF_8)
                    ejsVersionRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                }.getOrNull()
            } else {
                null
            }
            val coreFile = File(ejsRoot, "yt/solver/core.min.js")
            val libFile = File(ejsRoot, "yt/solver/lib.min.js")
            val hasCore = coreFile.isFile && coreFile.length() > 0L
            val hasLib = libFile.isFile && libFile.length() > 0L
            if (ejsVersion != null || hasCore || hasLib) {
                return YtDlpArchiveInfo(
                    ytDlpVersion = null,
                    ejsVersion = ejsVersion,
                    hasEjsSolverScripts = hasCore && hasLib,
                    hasCoreSolverScript = hasCore,
                    hasLibSolverScript = hasLib
                )
            }
        }
        return null
    }

    internal fun findZipLocalHeaderOffset(archiveFile: File): Long {
        return runCatching {
            FileInputStream(archiveFile).use { input ->
                val header = ByteArray(MAX_PREFIX_SCAN_BYTES)
                val read = input.read(header)
                if (read < 4) return@runCatching -1L
                for (i in 0..(read - 4)) {
                    if (header[i] == 0x50.toByte() &&
                        header[i + 1] == 0x4B.toByte() &&
                        header[i + 2] == 0x03.toByte() &&
                        header[i + 3] == 0x04.toByte()
                    ) {
                        return@runCatching i.toLong()
                    }
                }
                -1L
            }
        }.getOrDefault(-1L)
    }

    private fun skipExactBytes(input: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val discard = ByteArray(256)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = input.read(discard, 0, minOf(remaining, discard.size.toLong()).toInt())
                if (read <= 0) return false
                remaining -= read
            }
        }
        return true
    }

    private fun hasNonEmptyEntryData(input: InputStream): Boolean {
        val buf = ByteArray(1024)
        while (true) {
            val read = input.read(buf)
            if (read > 0) return true
            if (read == -1) return false
        }
    }

    /**
     * Compares date-based yt-dlp version strings (e.g., "2025.11.12" vs "2026.10.26" or
     * "2026.11.20.232810"). Returns true if [current] is missing, unparseable, or older than [minimum].
     */
    fun isVersionOlderThan(current: String?, minimum: String): Boolean {
        val currentParts = parseVersionParts(current, minComponents = 3) ?: return true
        val minParts = parseVersionParts(minimum, minComponents = 3) ?: return false

        val maxLen = maxOf(currentParts.size, minParts.size)
        for (i in 0 until maxLen) {
            val c = currentParts.getOrElse(i) { 0 }
            val m = minParts.getOrElse(i) { 0 }
            if (c != m) return c < m
        }
        return false
    }

    /**
     * Compares dot-separated semver strings (e.g. EJS "0.3.1" vs "0.8.0").
     * Returns true if [current] is missing, unparseable, or older than [minimum].
     */
    fun isSemverOlderThan(current: String?, minimum: String): Boolean {
        val currentParts = parseVersionParts(current, minComponents = 2) ?: return true
        val minParts = parseVersionParts(minimum, minComponents = 2) ?: return false

        val maxLen = maxOf(currentParts.size, minParts.size)
        for (i in 0 until maxLen) {
            val c = currentParts.getOrElse(i) { 0 }
            val m = minParts.getOrElse(i) { 0 }
            if (c != m) return c < m
        }
        return false
    }

    fun computeSha256(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            file.inputStream().use { computeSha256(it) }
        }.getOrNull()
    }

    fun computeSha256(input: InputStream): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun parseVersionParts(version: String?, minComponents: Int): List<Int>? {
        if (version.isNullOrBlank()) return null
        val cleaned = version.trim().substringBefore('-').substringBefore('+')
        val parts = cleaned.split('.').mapNotNull { it.toIntOrNull() }
        return if (parts.size >= minComponents) parts else null
    }
}
