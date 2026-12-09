package com.shrey.downloader.core.engine

import android.content.Context
import com.shrey.downloader.domain.model.EjsSolverDiagnosticState
import com.shrey.downloader.domain.model.EngineDiagnostics
import com.shrey.downloader.domain.model.EngineState
import com.shrey.downloader.domain.model.ShreyError
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class EngineCoordinator(private val appContext: Context) {

    private val initMutex = Mutex()
    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    fun getYtDlpCacheDir(): File {
        val dir = File(appContext.cacheDir, YT_DLP_CACHE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    suspend fun ensureInitialized(forceProbe: Boolean = false): Result<EngineDiagnostics> = initMutex.withLock {
        val current = _state.value
        if (!forceProbe && current is EngineState.Ready) {
            return@withLock Result.success(current.diagnostics)
        }

        _state.value = EngineState.Initializing

        return@withLock withContext(Dispatchers.IO) {
            try {
                // Ensure cacheDir (TMPDIR for QuickJS temp scripts) and yt-dlp cache dir exist.
                appContext.cacheDir.mkdirs()
                getYtDlpCacheDir()

                // Recover cleanly if a previous transactional engine activation was interrupted.
                val activeBinary = getExtractedYtDlpFile(appContext)
                com.shrey.downloader.core.update.SafeEngineUpdater(
                    activeEngineFile = activeBinary,
                    stagingDir = File(appContext.noBackupFilesDir, "shrey-engine-staging"),
                    backupDir = File(appContext.noBackupFilesDir, "shrey-engine-backup"),
                    isDownloadActive = { false },
                    downloadPayload = { _, _ -> },
                    initializationProbe = { true }
                ).recoverInterruptedUpdateIfNeeded()

                // Fast path on unchanged cold starts: when the APK, extracted yt-dlp archive,
                // embedded Python, and QuickJS binaries match the exact fingerprint of a previously
                // verified READY probe, skip redundant 6–9 MB SHA-256 hashing and 3 native
                // subprocess spawns while still initializing YoutubeDL and FFmpeg in-process.
                val preInitFingerprint = if (!forceProbe) {
                    buildRuntimeFingerprint(appContext, activeBinary)
                } else {
                    null
                }
                val cachedDiagnostics = preInitFingerprint?.let {
                    readCachedReadyDiagnostics(appContext, it)
                }
                if (cachedDiagnostics != null) {
                    YoutubeDL.getInstance().init(appContext)
                    var ffmpegReady = false
                    try {
                        FFmpeg.getInstance().init(appContext)
                        ffmpegReady = true
                    } catch (_: Throwable) {
                        ffmpegReady = false
                    }
                    if (ffmpegReady) {
                        _state.value = EngineState.Ready(cachedDiagnostics)
                        return@withContext Result.success(cachedDiagnostics)
                    }
                    clearCachedReadyDiagnostics(appContext)
                }

                // youtubedl-android's init_ytdlp() only extracts R.raw.ytdlp when the destination file
                // does not already exist. Remove stale or unpatched extracted binaries (including older
                // 2026.10.26 installs or mismatched hashes) before init() so the bundled archive is
                // unpacked cleanly, while preserving any newer verified engine update.
                val refreshResult = refreshBundledYtDlpIfStale(appContext)

                YoutubeDL.getInstance().init(appContext)
                var ffmpegReady = false
                try {
                    FFmpeg.getInstance().init(appContext)
                    ffmpegReady = true
                } catch (_: Throwable) {
                    ffmpegReady = false
                }

                val extractedBinary = getExtractedYtDlpFile(appContext)
                val archiveInfo = if (!refreshResult.wasDeleted && refreshResult.inspectedInfo != null) {
                    refreshResult.inspectedInfo
                } else {
                    YtDlpArchiveInspector.inspect(extractedBinary)
                }
                val sitePackagesInfo = if (!archiveInfo.hasEjsSolverScripts) {
                    YtDlpArchiveInspector.inspectUnpackedSitePackages(getEmbeddedPythonLibDir(appContext))
                } else {
                    null
                }
                val effectiveArchiveInfo = mergeArchiveAndSitePackagesInfo(archiveInfo, sitePackagesInfo)
                val fullArchiveSha256 = if (!refreshResult.wasDeleted && !refreshResult.extractedHash.isNullOrBlank()) {
                    refreshResult.extractedHash
                } else {
                    YtDlpArchiveInspector.computeSha256(extractedBinary)
                }
                val archiveSha256Short = fullArchiveSha256?.take(12)
                val resolvedVersion = effectiveArchiveInfo.ytDlpVersion
                    ?: runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()
                    ?: BUNDLED_YT_DLP_VERSION

                val pythonVersion = detectEmbeddedPythonVersion(appContext)
                val ejsLoadProbe = probeEjsPythonLoadability(appContext, extractedBinary)
                val jsProbe = probeJsRuntime(appContext)

                val ejsReport = evaluateEjsDiagnostics(
                    archiveInfo = effectiveArchiveInfo,
                    pythonLoadProbe = ejsLoadProbe,
                    jsProbe = jsProbe,
                    pythonVersion = pythonVersion
                )

                val displayVersion = buildString {
                    append(resolvedVersion)
                    ejsReport.ejsVersion?.let { append(" · EJS $it") }
                }

                val diagnostics = EngineDiagnostics(
                    ytDlpVersion = displayVersion,
                    ffmpegAvailable = ffmpegReady,
                    jsRuntimeName = jsProbe.displayName,
                    jsRuntimeNote = ejsReport.runtimeNote,
                    pythonVersion = pythonVersion,
                    ejsVersion = ejsReport.ejsVersion,
                    ffmpegVersion = BUNDLED_FFMPEG_VERSION,
                    ytDlpArchiveSha256Short = archiveSha256Short,
                    ejsInstalled = ejsReport.installed,
                    ejsLoadable = ejsReport.loadable,
                    ejsExecutable = ejsReport.executable,
                    ejsState = ejsReport.state,
                    ejsStatusLabel = ejsReport.statusLabel
                )
                val postInitFingerprint = buildRuntimeFingerprint(appContext, extractedBinary)
                if (ffmpegReady &&
                    ejsReport.state == EjsSolverDiagnosticState.READY &&
                    postInitFingerprint != null
                ) {
                    writeCachedReadyDiagnostics(appContext, postInitFingerprint, diagnostics)
                } else {
                    clearCachedReadyDiagnostics(appContext)
                }
                _state.value = EngineState.Ready(diagnostics)
                Result.success(diagnostics)
            } catch (t: Throwable) {
                clearCachedReadyDiagnostics(appContext)
                val err = ShreyError.EngineInitializationFailed(
                    details = t.message ?: t::class.java.simpleName
                )
                _state.value = EngineState.Failed(err)
                Result.failure(err)
            }
        }
    }

    suspend fun retryInitialization(): Result<EngineDiagnostics> {
        initMutex.withLock {
            clearCachedReadyDiagnostics(appContext)
            if (_state.value is EngineState.Failed) {
                _state.value = EngineState.Idle
            }
        }
        return ensureInitialized(forceProbe = true)
    }

    private data class RefreshArchiveResult(
        val inspectedInfo: YtDlpArchiveInfo? = null,
        val extractedHash: String? = null,
        val wasDeleted: Boolean = false
    )

    private fun refreshBundledYtDlpIfStale(context: Context): RefreshArchiveResult {
        val extractedFile = getExtractedYtDlpFile(context)
        if (!extractedFile.exists()) return RefreshArchiveResult()

        val existingInfo = YtDlpArchiveInspector.inspect(extractedFile)
        val needsHashComparison = existingInfo.ytDlpVersion == BUNDLED_YT_DLP_VERSION
        val bundledHash = if (needsHashComparison) {
            runCatching {
                context.resources
                    .openRawResource(com.yausername.youtubedl_android.R.raw.ytdlp)
                    .use { YtDlpArchiveInspector.computeSha256(it) }
            }.getOrNull()
        } else {
            null
        }
        val extractedHash = if (needsHashComparison) {
            YtDlpArchiveInspector.computeSha256(extractedFile)
        } else {
            null
        }

        if (shouldRefreshExtractedEngine(
                existingInfo = existingInfo,
                extractedHash = extractedHash,
                bundledHash = bundledHash
            )
        ) {
            extractedFile.delete()
            return RefreshArchiveResult(wasDeleted = true)
        }
        return RefreshArchiveResult(
            inspectedInfo = existingInfo,
            extractedHash = extractedHash,
            wasDeleted = false
        )
    }

    private fun buildRuntimeFingerprint(context: Context, extractedBinary: File): String? {
        if (!extractedBinary.exists() || extractedBinary.length() <= 0L) return null
        val appInfo = context.applicationInfo ?: return null
        val nativeLibDir = appInfo.nativeLibraryDir?.let { File(it) } ?: return null
        val pythonBin = File(nativeLibDir, "libpython.so")
        val pythonHome = getEmbeddedPythonHomeDir(context)
        if (!pythonBin.exists() || !pythonBin.canExecute() || !pythonHome.exists()) return null

        val quickJsFile = File(nativeLibDir, "libqjs.so").takeIf { it.exists() }
            ?: File(nativeLibDir, "libquickjs.so").takeIf { it.exists() }
            ?: return null
        if (!quickJsFile.canExecute()) return null

        val apkFile = appInfo.sourceDir?.let { File(it) }?.takeIf { it.exists() } ?: return null
        return buildString {
            append(PROBE_CACHE_SCHEMA_VERSION).append('|')
            append(BUNDLED_YT_DLP_VERSION).append('|')
            append(BUNDLED_EJS_VERSION).append('|')
            append(BUNDLED_FFMPEG_VERSION).append('|')
            append(apkFile.length()).append(':').append(apkFile.lastModified()).append('|')
            append(extractedBinary.length()).append(':').append(extractedBinary.lastModified()).append('|')
            append(pythonBin.length()).append(':').append(pythonBin.lastModified()).append('|')
            append(quickJsFile.name).append(':').append(quickJsFile.length()).append(':').append(quickJsFile.lastModified())
        }
    }

    private fun readCachedReadyDiagnostics(
        context: Context,
        expectedFingerprint: String
    ): EngineDiagnostics? {
        return runCatching {
            val prefs = context.getSharedPreferences(PROBE_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            val storedFingerprint = prefs.getString(KEY_CACHE_FINGERPRINT, null)
            if (storedFingerprint != expectedFingerprint) return@runCatching null

            val ytDlpVersion = prefs.getString(KEY_YT_DLP_VERSION, null)?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            val jsRuntimeNote = prefs.getString(KEY_JS_RUNTIME_NOTE, null)?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            val ejsStatusLabel = prefs.getString(KEY_EJS_STATUS_LABEL, null)?.takeIf { it.isNotBlank() }
                ?: return@runCatching null

            EngineDiagnostics(
                ytDlpVersion = ytDlpVersion,
                ffmpegAvailable = true,
                jsRuntimeName = prefs.getString(KEY_JS_RUNTIME_NAME, null),
                jsRuntimeNote = jsRuntimeNote,
                pythonVersion = prefs.getString(KEY_PYTHON_VERSION, null),
                ejsVersion = prefs.getString(KEY_EJS_VERSION, null),
                ffmpegVersion = prefs.getString(KEY_FFMPEG_VERSION, BUNDLED_FFMPEG_VERSION) ?: BUNDLED_FFMPEG_VERSION,
                ytDlpArchiveSha256Short = prefs.getString(KEY_ARCHIVE_SHA256_SHORT, null),
                ejsInstalled = true,
                ejsLoadable = true,
                ejsExecutable = true,
                ejsState = EjsSolverDiagnosticState.READY,
                ejsStatusLabel = ejsStatusLabel
            )
        }.getOrNull()
    }

    private fun writeCachedReadyDiagnostics(
        context: Context,
        fingerprint: String,
        diagnostics: EngineDiagnostics
    ) {
        runCatching {
            context.getSharedPreferences(PROBE_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHE_FINGERPRINT, fingerprint)
                .putString(KEY_YT_DLP_VERSION, diagnostics.ytDlpVersion)
                .putString(KEY_JS_RUNTIME_NAME, diagnostics.jsRuntimeName)
                .putString(KEY_JS_RUNTIME_NOTE, diagnostics.jsRuntimeNote)
                .putString(KEY_PYTHON_VERSION, diagnostics.pythonVersion)
                .putString(KEY_EJS_VERSION, diagnostics.ejsVersion)
                .putString(KEY_FFMPEG_VERSION, diagnostics.ffmpegVersion)
                .putString(KEY_ARCHIVE_SHA256_SHORT, diagnostics.ytDlpArchiveSha256Short)
                .putString(KEY_EJS_STATUS_LABEL, diagnostics.ejsStatusLabel)
                .apply()
        }
    }

    private fun clearCachedReadyDiagnostics(context: Context) {
        runCatching {
            context.getSharedPreferences(PROBE_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        }
    }

    private fun getExtractedYtDlpFile(context: Context): File {
        return File(context.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
    }

    private fun getEmbeddedPythonHomeDir(context: Context): File {
        return File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr")
    }

    private fun getEmbeddedPythonLibDir(context: Context): File {
        return File(getEmbeddedPythonHomeDir(context), "lib")
    }

    private fun detectEmbeddedPythonVersion(context: Context): String? {
        val libDir = getEmbeddedPythonLibDir(context)
        val pyDir = libDir.listFiles()
            ?.firstOrNull { it.isDirectory && it.name.startsWith("python3.") }
            ?.name
        return when {
            pyDir != null -> "Python ${pyDir.removePrefix("python")}"
            File(context.applicationInfo?.nativeLibraryDir.orEmpty(), "libpython.so").exists() -> "Python 3.12"
            else -> null
        }
    }

    /**
     * Verifies that the actual embedded Python interpreter used by youtubedl-android can import
     * `yt_dlp_ejs` from the extracted `yt-dlp` archive and read non-empty `core.min.js` and
     * `lib.min.js` solver bundles via `yt_dlp_ejs.yt.solver.core()` / `.lib()`.
     */
    private fun probeEjsPythonLoadability(
        context: Context,
        extractedYtDlp: File
    ): EjsPythonLoadProbeResult {
        val nativeLibDir = context.applicationInfo?.nativeLibraryDir?.let { File(it) }
        val pythonBin = nativeLibDir?.let { File(it, "libpython.so") }
        val pythonHome = getEmbeddedPythonHomeDir(context)
        val pythonLib = getEmbeddedPythonLibDir(context)

        if (pythonBin == null || !pythonBin.exists() || !pythonBin.canExecute() ||
            !pythonHome.exists() || !extractedYtDlp.exists()
        ) {
            return EjsPythonLoadProbeResult(
                attempted = false,
                loadable = false
            )
        }

        val probeScript = """
            import sys
            sys.path.insert(0, sys.argv[1])
            import yt_dlp_ejs, yt_dlp_ejs.yt.solver
            core = yt_dlp_ejs.yt.solver.core()
            lib = yt_dlp_ejs.yt.solver.lib()
            if not core or not lib:
                raise RuntimeError('empty solver bundle')
            print(f'SHREY_EJS_OK|{yt_dlp_ejs.version}|{len(core)}|{len(lib)}')
        """.trimIndent()

        return runCatching {
            val pb = ProcessBuilder(
                pythonBin.absolutePath,
                "-c",
                probeScript,
                extractedYtDlp.absolutePath
            ).apply {
                redirectErrorStream(true)
                val env = environment()
                env["PYTHONHOME"] = pythonHome.absolutePath
                env["LD_LIBRARY_PATH"] = "${pythonLib.absolutePath}:${nativeLibDir.absolutePath}"
                env["HOME"] = File(context.noBackupFilesDir, "youtubedl-android").absolutePath
                env["TMPDIR"] = context.cacheDir.absolutePath
                env["PYTHONDONTWRITEBYTECODE"] = "1"
            }
            val process = pb.start()
            val finished = process.waitFor(PYTHON_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@runCatching EjsPythonLoadProbeResult(
                    attempted = true,
                    loadable = false,
                    failureReason = "Python EJS load probe timed out"
                )
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val parsed = parseEjsPythonProbeOutput(output)
            if (process.exitValue() == 0 && parsed != null) {
                parsed
            } else {
                val summary = output.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { it.isNotBlank() }
                    ?.take(140)
                    ?: "exit code ${process.exitValue()}"
                EjsPythonLoadProbeResult(
                    attempted = true,
                    loadable = false,
                    failureReason = summary
                )
            }
        }.getOrElse { err ->
            EjsPythonLoadProbeResult(
                attempted = true,
                loadable = false,
                failureReason = err.message ?: err::class.java.simpleName
            )
        }
    }

    private fun probeJsRuntime(context: Context): JsRuntimeProbeResult {
        val nativeLibDir = context.applicationInfo?.nativeLibraryDir?.let { File(it) }
        if (nativeLibDir == null || !nativeLibDir.exists()) {
            return JsRuntimeProbeResult(
                displayName = null,
                executableVerified = false,
                failureReason = "nativeLibraryDir is unavailable"
            )
        }

        val quickJsFile = File(nativeLibDir, "libqjs.so")
            .takeIf { it.exists() }
            ?: File(nativeLibDir, "libquickjs.so").takeIf { it.exists() }

        if (quickJsFile != null) {
            if (!quickJsFile.canExecute()) {
                return JsRuntimeProbeResult(
                    displayName = "QuickJS (${quickJsFile.name} · not executable)",
                    executableVerified = false,
                    failureReason = "${quickJsFile.name} is present but lacks execute permission"
                )
            }
            val probeOutput = runQuickJsVersionProbe(quickJsFile)
            val parsedVersion = probeOutput?.let { parseQuickJsVersion(it) }
            if (parsedVersion == null) {
                return JsRuntimeProbeResult(
                    displayName = "QuickJS (${quickJsFile.name})",
                    executableVerified = false,
                    failureReason = "QuickJS version probe did not return an expected banner"
                )
            }
            val isQuickJsNg = probeOutput.contains("QuickJS-ng", ignoreCase = true)
            val execFailure = runQuickJsExecutionProbe(
                binary = quickJsFile,
                cacheDir = context.cacheDir,
                passStackSize = !isQuickJsNg
            )
            return if (execFailure == null) {
                JsRuntimeProbeResult(
                    displayName = "QuickJS $parsedVersion (${quickJsFile.name})",
                    executableVerified = true
                )
            } else {
                JsRuntimeProbeResult(
                    displayName = "QuickJS $parsedVersion (${quickJsFile.name})",
                    executableVerified = false,
                    failureReason = execFailure
                )
            }
        }

        val fallbackCandidates = listOf(
            "libdeno.so" to "Deno",
            "libnode.so" to "Node.js"
        )
        for ((filename, name) in fallbackCandidates) {
            val file = File(nativeLibDir, filename)
            if (file.exists()) {
                return JsRuntimeProbeResult(
                    displayName = name,
                    executableVerified = file.canExecute()
                )
            }
        }

        return JsRuntimeProbeResult(
            displayName = null,
            executableVerified = false,
            failureReason = "No JS runtime binary found in nativeLibraryDir"
        )
    }

    private fun runQuickJsVersionProbe(binary: File): String? {
        return runCatching {
            val pb = ProcessBuilder(binary.absolutePath, "--help").apply {
                redirectErrorStream(true)
                // Strip LD_LIBRARY_PATH so Android linker64 does not warn or load Python/FFmpeg libs.
                environment().remove("LD_LIBRARY_PATH")
            }
            val process = pb.start()
            val finished = process.waitFor(QUICKJS_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@runCatching null
            }
            process.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    /**
     * Runs a minimal QuickJS script smoke test using the same `--stack-size` and `--script` flags
     * and sanitized environment used by yt-dlp's `QuickJSJCP` provider. Returns `null` on success,
     * or a concise failure reason if execution fails.
     */
    private fun runQuickJsExecutionProbe(
        binary: File,
        cacheDir: File,
        passStackSize: Boolean
    ): String? {
        var tempScript: File? = null
        return try {
            cacheDir.mkdirs()
            tempScript = File.createTempFile("shrey_qjs_probe_", ".js", cacheDir)
            tempScript.writeText(
                "if (typeof print === 'function') { print('SHREY_QJS_OK:' + (6 * 7)); } " +
                    "else { console.log('SHREY_QJS_OK:' + (6 * 7)); }\n",
                Charsets.UTF_8
            )
            val command = buildList {
                add(binary.absolutePath)
                if (passStackSize) {
                    add("--stack-size")
                    add("4194304")
                }
                add("--script")
                add(tempScript.absolutePath)
            }
            val pb = ProcessBuilder(command).apply {
                redirectErrorStream(true)
                environment().remove("LD_LIBRARY_PATH")
            }
            val process = pb.start()
            val finished = process.waitFor(QUICKJS_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "QuickJS execution probe timed out"
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (process.exitValue() == 0 && output.contains("SHREY_QJS_OK:42")) {
                null
            } else {
                val tail = output.lineSequence().map { it.trim() }.lastOrNull { it.isNotBlank() }?.take(120)
                "QuickJS script execution failed (${tail ?: "exit ${process.exitValue()}"})"
            }
        } catch (t: Throwable) {
            "QuickJS script execution failed (${t.message ?: t::class.java.simpleName})"
        } finally {
            runCatching { tempScript?.delete() }
        }
    }

    internal data class JsRuntimeProbeResult(
        val displayName: String?,
        val executableVerified: Boolean,
        val failureReason: String? = null
    )

    internal data class EjsPythonLoadProbeResult(
        val attempted: Boolean,
        val loadable: Boolean,
        val loadedVersion: String? = null,
        val coreLength: Int = 0,
        val libLength: Int = 0,
        val failureReason: String? = null
    )

    internal data class EjsDiagnosticReport(
        val ejsVersion: String?,
        val installed: Boolean,
        val loadable: Boolean,
        val executable: Boolean,
        val state: EjsSolverDiagnosticState,
        val statusLabel: String,
        val runtimeNote: String
    )

    companion object {
        const val BUNDLED_YT_DLP_VERSION = "2026.12.06"
        const val BUNDLED_EJS_VERSION = "0.9.0"
        const val BUNDLED_FFMPEG_VERSION = "7.1.1"
        private const val YT_DLP_CACHE_DIR_NAME = "yt-dlp-cache"
        private const val PROBE_CACHE_PREFS_NAME = "shrey_engine_probe_cache"
        private const val PROBE_CACHE_SCHEMA_VERSION = "v1"
        private const val KEY_CACHE_FINGERPRINT = "fingerprint"
        private const val KEY_YT_DLP_VERSION = "yt_dlp_version"
        private const val KEY_JS_RUNTIME_NAME = "js_runtime_name"
        private const val KEY_JS_RUNTIME_NOTE = "js_runtime_note"
        private const val KEY_PYTHON_VERSION = "python_version"
        private const val KEY_EJS_VERSION = "ejs_version"
        private const val KEY_FFMPEG_VERSION = "ffmpeg_version"
        private const val KEY_ARCHIVE_SHA256_SHORT = "archive_sha256_short"
        private const val KEY_EJS_STATUS_LABEL = "ejs_status_label"
        private const val QUICKJS_PROBE_TIMEOUT_SECONDS = 3L
        private const val PYTHON_PROBE_TIMEOUT_SECONDS = 4L
        private val QUICKJS_VERSION_REGEX = Regex("""(?m)^QuickJS(?:-ng)?\s+version\s+(\S+)""")
        private val EJS_PROBE_REGEX = Regex("""(?m)^SHREY_EJS_OK\|([^|\r\n]+)\|(\d+)\|(\d+)\s*$""")

        internal fun parseQuickJsVersion(helpOutput: String): String? {
            return QUICKJS_VERSION_REGEX.find(helpOutput)?.groupValues?.getOrNull(1)?.trim()
        }

        internal fun parseEjsPythonProbeOutput(output: String): EjsPythonLoadProbeResult? {
            val match = EJS_PROBE_REGEX.find(output) ?: return null
            val version = match.groupValues[1].trim().takeIf { it.isNotBlank() }
            val coreLen = match.groupValues[2].toIntOrNull() ?: 0
            val libLen = match.groupValues[3].toIntOrNull() ?: 0
            if (coreLen <= 0 || libLen <= 0) {
                return EjsPythonLoadProbeResult(
                    attempted = true,
                    loadable = false,
                    loadedVersion = version,
                    coreLength = coreLen,
                    libLength = libLen,
                    failureReason = "Solver script bundle was empty (core=$coreLen, lib=$libLen)"
                )
            }
            return EjsPythonLoadProbeResult(
                attempted = true,
                loadable = true,
                loadedVersion = version,
                coreLength = coreLen,
                libLength = libLen
            )
        }

        internal fun mergeArchiveAndSitePackagesInfo(
            archiveInfo: YtDlpArchiveInfo,
            sitePackagesInfo: YtDlpArchiveInfo?
        ): YtDlpArchiveInfo {
            if (sitePackagesInfo == null) return archiveInfo
            val hasCore = archiveInfo.hasCoreSolverScript || sitePackagesInfo.hasCoreSolverScript
            val hasLib = archiveInfo.hasLibSolverScript || sitePackagesInfo.hasLibSolverScript
            return YtDlpArchiveInfo(
                ytDlpVersion = archiveInfo.ytDlpVersion,
                ejsVersion = archiveInfo.ejsVersion ?: sitePackagesInfo.ejsVersion,
                hasEjsSolverScripts = hasCore && hasLib,
                hasCoreSolverScript = hasCore,
                hasLibSolverScript = hasLib
            )
        }

        /**
         * Evaluates the distinct Installed, Loadable, and Executable states for yt-dlp-ejs and the
         * local JavaScript runtime. Never suppresses genuine missing, incomplete, unloadable, or
         * non-executable conditions.
         */
        internal fun evaluateEjsDiagnostics(
            archiveInfo: YtDlpArchiveInfo,
            pythonLoadProbe: EjsPythonLoadProbeResult,
            jsProbe: JsRuntimeProbeResult,
            pythonVersion: String?
        ): EjsDiagnosticReport {
            val pyPart = pythonVersion ?: "Embedded Python"
            val resolvedEjsVersion = pythonLoadProbe.loadedVersion ?: archiveInfo.ejsVersion
            val hasCore = archiveInfo.hasCoreSolverScript || (pythonLoadProbe.loadable && pythonLoadProbe.coreLength > 0)
            val hasLib = archiveInfo.hasLibSolverScript || (pythonLoadProbe.loadable && pythonLoadProbe.libLength > 0)
            val installed = hasCore && hasLib
            val loadable = pythonLoadProbe.loadable
            val executable = installed && loadable && jsProbe.executableVerified

            val missingFiles = buildList {
                if (!hasCore) add("core.min.js")
                if (!hasLib) add("lib.min.js")
            }

            val state = when {
                !hasCore && !hasLib -> EjsSolverDiagnosticState.MISSING
                !installed -> EjsSolverDiagnosticState.INCOMPLETE
                pythonLoadProbe.attempted && !loadable -> EjsSolverDiagnosticState.INSTALLED_NOT_LOADABLE
                !pythonLoadProbe.attempted -> EjsSolverDiagnosticState.INSTALLED_LOAD_UNVERIFIED
                !jsProbe.executableVerified -> EjsSolverDiagnosticState.LOADABLE_NO_RUNTIME
                else -> EjsSolverDiagnosticState.READY
            }

            val verPrefix = resolvedEjsVersion?.let { "$it · " }.orEmpty()
            val statusLabel = when (state) {
                EjsSolverDiagnosticState.MISSING -> "Missing (core.min.js & lib.min.js not found)"
                EjsSolverDiagnosticState.INCOMPLETE -> "${verPrefix}Incomplete (missing ${missingFiles.joinToString(", ")})"
                EjsSolverDiagnosticState.INSTALLED_NOT_LOADABLE -> "${verPrefix}Installed · Python load failed"
                EjsSolverDiagnosticState.INSTALLED_LOAD_UNVERIFIED -> "${verPrefix}Installed · Load not verified"
                EjsSolverDiagnosticState.LOADABLE_NO_RUNTIME -> "${verPrefix}Installed & Loadable · JS runtime error"
                EjsSolverDiagnosticState.READY -> "${verPrefix}Installed · Loadable · Executable"
            }

            val runtimeNote = when (state) {
                EjsSolverDiagnosticState.READY -> {
                    "Running locally on $pyPart with verified ${jsProbe.displayName} and yt-dlp-ejs $resolvedEjsVersion (core & lib solvers installed, loadable, and executable)."
                }
                EjsSolverDiagnosticState.LOADABLE_NO_RUNTIME -> {
                    val reason = jsProbe.failureReason?.let { " ($it)" }.orEmpty()
                    val runtimePart = jsProbe.displayName ?: "no executable JS runtime"
                    "Running locally on $pyPart with yt-dlp-ejs ${resolvedEjsVersion ?: ""} installed and loadable, but $runtimePart could not execute$reason."
                        .replace("  ", " ")
                }
                EjsSolverDiagnosticState.INSTALLED_NOT_LOADABLE -> {
                    val reason = pythonLoadProbe.failureReason?.let { " ($it)" }.orEmpty()
                    val runtimePart = jsProbe.displayName ?: "no JS runtime"
                    "Running locally on $pyPart with $runtimePart; yt-dlp-ejs ${resolvedEjsVersion ?: ""} files are installed but Python could not load them$reason."
                        .replace("  ", " ")
                }
                EjsSolverDiagnosticState.INSTALLED_LOAD_UNVERIFIED -> {
                    val runtimePart = jsProbe.displayName ?: "no JS runtime"
                    "Running locally on $pyPart with $runtimePart; yt-dlp-ejs ${resolvedEjsVersion ?: ""} solver scripts are installed (runtime Python load probe unavailable)."
                        .replace("  ", " ")
                }
                EjsSolverDiagnosticState.INCOMPLETE -> {
                    val runtimePart = jsProbe.displayName ?: "no JS runtime"
                    "Running locally on $pyPart with $runtimePart (yt-dlp-ejs ${resolvedEjsVersion ?: ""} solver scripts incomplete: missing ${missingFiles.joinToString(", ")})."
                        .replace("  ", " ")
                }
                EjsSolverDiagnosticState.MISSING -> {
                    if (jsProbe.displayName != null) {
                        val reason = jsProbe.failureReason?.let { " ($it)" }.orEmpty()
                        "Running locally on $pyPart with ${jsProbe.displayName} (yt-dlp-ejs solver scripts missing)$reason."
                    } else {
                        "Running locally on $pyPart. No external JS runtime detected in nativeLibraryDir and yt-dlp-ejs solver scripts are missing."
                    }
                }
            }

            return EjsDiagnosticReport(
                ejsVersion = resolvedEjsVersion,
                installed = installed,
                loadable = loadable,
                executable = executable,
                state = state,
                statusLabel = statusLabel,
                runtimeNote = runtimeNote
            )
        }

        /**
         * Determines whether an already-extracted yt-dlp archive on disk should be replaced by
         * the APK's bundled `R.raw.ytdlp`:
         * - Replaces older versions (< [bundledYtDlpVersion]) or unparseable archives.
         * - Replaces archives missing EJS solver scripts or with older EJS (< [bundledEjsVersion]).
         * - Replaces same-version archives whose SHA-256 differs from the bundled patched archive.
         * - Preserves genuinely newer verified engines (> [bundledYtDlpVersion]) with valid EJS.
         */
        internal fun shouldRefreshExtractedEngine(
            existingInfo: YtDlpArchiveInfo,
            extractedHash: String?,
            bundledHash: String?,
            bundledYtDlpVersion: String = BUNDLED_YT_DLP_VERSION,
            bundledEjsVersion: String = BUNDLED_EJS_VERSION
        ): Boolean {
            if (YtDlpArchiveInspector.isVersionOlderThan(existingInfo.ytDlpVersion, bundledYtDlpVersion)) {
                return true
            }
            val isEjsIncomplete = !existingInfo.hasEjsSolverScripts ||
                YtDlpArchiveInspector.isSemverOlderThan(existingInfo.ejsVersion, bundledEjsVersion)
            if (isEjsIncomplete) {
                return true
            }
            val isSameAsBundledVersion = existingInfo.ytDlpVersion == bundledYtDlpVersion
            if (isSameAsBundledVersion &&
                !bundledHash.isNullOrBlank() &&
                !extractedHash.isNullOrBlank() &&
                !bundledHash.equals(extractedHash, ignoreCase = true)
            ) {
                return true
            }
            return false
        }
    }
}
