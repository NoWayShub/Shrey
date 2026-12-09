package com.shrey.downloader.core.storage

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.core.validation.FilenameSanitizer
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.ShreyError
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException

data class PublishedMedia(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

enum class FileDeleteOutcome {
    SUCCESS,
    CANCELLED,
    PERMISSION_REQUIRED,
    FAILURE
}

sealed interface FileDeleteResult {
    val outcome: FileDeleteOutcome

    data class Success(val alreadyMissing: Boolean = false) : FileDeleteResult {
        override val outcome: FileDeleteOutcome = FileDeleteOutcome.SUCCESS
    }

    data class Cancelled(val message: String = "File deletion cancelled") : FileDeleteResult {
        override val outcome: FileDeleteOutcome = FileDeleteOutcome.CANCELLED
    }

    data class PermissionRequired(
        val message: String,
        val intentSender: IntentSender? = null,
        val requiresReDeleteAfterGrant: Boolean = false
    ) : FileDeleteResult {
        override val outcome: FileDeleteOutcome = FileDeleteOutcome.PERMISSION_REQUIRED
    }

    data class Failure(val message: String) : FileDeleteResult {
        override val outcome: FileDeleteOutcome = FileDeleteOutcome.FAILURE
    }
}

data class PendingSystemDeleteRequest(
    val downloadId: String,
    val intentSender: IntentSender,
    val requiresReDeleteAfterGrant: Boolean
)

class MediaStoragePublisher(private val context: Context) {

    companion object {
        private const val TAG = "MediaStoragePublisher"
        private const val OFFLINE_LYRICS_DIR_NAME = "shrey_lyrics"
        private val MEDIASTORE_AUDIO_UNFRIENDLY_EXTENSIONS = setOf("webm", "mkv", "mka", "weba")
    }

    fun availableStorageBytes(): Long {
        return try {
            val stat = StatFs(context.cacheDir.absolutePath)
            if (stat.totalBytes <= 0L) 0L else stat.availableBytes
        } catch (_: Throwable) {
            0L
        }
    }

    fun checkAvailableSpace(requiredBytes: Long): Boolean {
        return try {
            val stat = StatFs(context.cacheDir.absolutePath)
            if (stat.totalBytes <= 0L) return true
            val bufferBytes = 16L * 1024L * 1024L
            stat.availableBytes > (requiredBytes + bufferBytes)
        } catch (_: Throwable) {
            true
        }
    }

    fun publishFile(
        sourceFile: File,
        desiredTitle: String,
        extension: String,
        mode: DownloadMode,
        customTreeUriString: String?,
        relativeSubfolder: String? = null
    ): PublishedMedia {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            throw ShreyError.StorageWriteFailed("Output file is missing or empty")
        }

        val fileSize = sourceFile.length()
        if (!checkAvailableSpace(fileSize)) {
            throw ShreyError.InsufficientStorage("Not enough free storage for ${Formatters.formatBytes(fileSize)}")
        }

        val normalizedExt = FilenameSanitizer.sanitizeExtension(
            rawExtension = extension,
            defaultExtension = when (mode) {
                DownloadMode.AUDIO_ONLY -> "m4a"
                DownloadMode.THUMBNAIL_ONLY -> "jpg"
                else -> "mp4"
            }
        )
        // Audio-only MP4 uses the identical ISO BMFF container as M4A; saving as .m4a ensures
        // Android's MediaStore.Audio.Media accepts it in Music/Shrey without video/mp4 conflicts.
        val effectiveExtension = if (mode == DownloadMode.AUDIO_ONLY && normalizedExt == "mp4") {
            "m4a"
        } else {
            normalizedExt
        }

        val safeFilename = FilenameSanitizer.buildFilename(desiredTitle, effectiveExtension)
        val mimeType = Formatters.mimeTypeForExtension(effectiveExtension, mode)

        val safeSegments = FilenameSanitizer.sanitizeSubfolderSegments(relativeSubfolder)

        if (!customTreeUriString.isNullOrBlank()) {
            return publishToSafTree(
                sourceFile = sourceFile,
                treeUriString = customTreeUriString,
                safeFilename = safeFilename,
                extension = effectiveExtension,
                mimeType = mimeType,
                mode = mode,
                sizeBytes = fileSize,
                subfolderSegments = safeSegments
            )
        }

        return publishToMediaStore(
            sourceFile = sourceFile,
            safeFilename = safeFilename,
            extension = effectiveExtension,
            mimeType = mimeType,
            mode = mode,
            sizeBytes = fileSize,
            subfolderSegments = safeSegments
        )
    }

    /**
     * Publishes a sidecar subtitle file (e.g. `.srt` or `.vtt`) alongside the downloaded media.
     * - When a custom SAF folder is configured, writes directly into the same folder & subfolder.
     * - On default Android Scoped Storage, writes to `Downloads/Shrey[/subfolder]` via
     *   `MediaStore.Downloads` (or `Movies/Shrey` via `MediaStore.Files` where permitted), since
     *   Android 11+ MediaStore rejects non-video MIME types inside `MediaStore.Video`.
     */
    fun publishSidecarSubtitle(
        sourceFile: File,
        desiredTitle: String,
        languageTag: String?,
        extension: String,
        customTreeUriString: String?,
        relativeSubfolder: String? = null
    ): PublishedMedia {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            throw ShreyError.StorageWriteFailed("Subtitle file is missing or empty")
        }

        val fileSize = sourceFile.length()
        val cleanLang = languageTag?.trim()?.takeIf { it.isNotBlank() }
        val baseTitle = if (cleanLang != null) "$desiredTitle.$cleanLang" else desiredTitle
        val safeFilename = FilenameSanitizer.buildFilename(baseTitle, extension)
        val mimeType = Formatters.mimeTypeForExtension(extension)
        val safeSegments = FilenameSanitizer.sanitizeSubfolderSegments(relativeSubfolder)

        if (!customTreeUriString.isNullOrBlank()) {
            return publishToSafTree(
                sourceFile = sourceFile,
                treeUriString = customTreeUriString,
                safeFilename = safeFilename,
                extension = extension,
                mimeType = mimeType,
                mode = null,
                sizeBytes = fileSize,
                subfolderSegments = safeSegments
            )
        }

        val resolver = context.contentResolver
        val downloadsBase = "${Environment.DIRECTORY_DOWNLOADS}/Shrey"
        val relativePath = if (safeSegments.isEmpty()) {
            downloadsBase
        } else {
            "$downloadsBase/${safeSegments.joinToString("/")}"
        }

        val collectionUri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeFilename)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, values)
            ?: throw ShreyError.StorageWriteFailed("MediaStore rejected subtitle file $safeFilename")

        try {
            resolver.openOutputStream(itemUri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IOException("Could not open MediaStore subtitle output stream")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            return PublishedMedia(
                uriString = itemUri.toString(),
                displayName = safeFilename,
                mimeType = mimeType,
                sizeBytes = fileSize
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            if (t is ShreyError) throw t
            throw ShreyError.StorageWriteFailed("Subtitle write failed: ${t.message}")
        }
    }

    /**
     * Persists a durable app-owned offline lyrics/subtitle copy linked to a downloaded audio record
     * inside `filesDir/shrey_lyrics`. Storing offline lyrics here guarantees reliable read access
     * during offline playback across reboots without Scoped Storage permission expiry, while
     * [deleteOfflineAudioLyrics] removes the file cleanly when the audio record is deleted.
     */
    fun publishOfflineAudioLyrics(
        downloadId: String,
        sourceFile: File,
        languageTag: String?,
        extension: String
    ): PublishedMedia {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            throw ShreyError.StorageWriteFailed("Offline lyrics file is missing or empty")
        }

        val lyricsDir = File(context.filesDir, OFFLINE_LYRICS_DIR_NAME).apply { mkdirs() }
        val safeId = FilenameSanitizer.sanitizeBaseName(downloadId, fallback = "track").take(64)
        val cleanLang = languageTag
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { FilenameSanitizer.sanitizeBaseName(it, fallback = "").take(20) }
            ?.takeIf { it.isNotBlank() }
        val cleanExt = extension.lowercase().trim().trimStart('.').ifBlank { "vtt" }
        val baseName = if (cleanLang != null) "${safeId}.${cleanLang}" else safeId
        val targetFile = File(lyricsDir, "$baseName.$cleanExt")

        sourceFile.copyTo(targetFile, overwrite = true)

        return PublishedMedia(
            uriString = Uri.fromFile(targetFile).toString(),
            displayName = targetFile.name,
            mimeType = Formatters.mimeTypeForExtension(cleanExt),
            sizeBytes = targetFile.length()
        )
    }

    /**
     * Deletes an app-owned offline lyrics file stored under `filesDir/shrey_lyrics`.
     * Strictly verifies canonical containment so no arbitrary path can ever be deleted.
     */
    fun deleteOfflineAudioLyrics(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme != ContentResolver.SCHEME_FILE) return@runCatching false
            val path = uri.path ?: return@runCatching false
            val lyricsRoot = File(context.filesDir, OFFLINE_LYRICS_DIR_NAME).canonicalFile
            val target = File(path).canonicalFile
            val rootPrefix = lyricsRoot.path.trimEnd(File.separatorChar) + File.separatorChar
            if (!target.path.startsWith(rootPrefix)) return@runCatching false
            target.exists() && target.delete()
        }.getOrDefault(false)
    }

    private data class MediaStorePublishAttempt(
        val label: String,
        val collectionUri: Uri,
        val relativePath: String,
        val filename: String,
        val insertMimeType: String,
        val isAudioCollection: Boolean
    )

    private fun buildRelativePath(base: String, subfolderSegments: List<String>): String {
        return if (subfolderSegments.isEmpty()) {
            base
        } else {
            "$base/${subfolderSegments.joinToString("/")}"
        }
    }

    private fun buildCollisionFallbackFilename(safeFilename: String): String {
        val dotIndex = safeFilename.lastIndexOf('.')
        val stem = if (dotIndex > 0) safeFilename.substring(0, dotIndex) else safeFilename
        val ext = if (dotIndex > 0) safeFilename.substring(dotIndex) else ""
        val suffix = (System.currentTimeMillis() % 100_000L).toString().padStart(5, '0')
        return "${stem.take(96)} ($suffix)$ext"
    }

    private fun queryActualDisplayName(uri: Uri, fallback: String): String {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }.getOrNull() ?: fallback
    }

    private fun insertAndWriteMediaStore(
        attempt: MediaStorePublishAttempt,
        sourceFile: File,
        reportedMimeType: String,
        sizeBytes: Long
    ): PublishedMedia {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, attempt.filename)
            put(MediaStore.MediaColumns.MIME_TYPE, attempt.insertMimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, attempt.relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (attempt.isAudioCollection) {
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        }

        val itemUri = resolver.insert(attempt.collectionUri, values)
            ?: throw IOException(
                "MediaStore.insert returned null [${attempt.label}] mime=${attempt.insertMimeType} path=${attempt.relativePath}"
            )

        try {
            resolver.openOutputStream(itemUri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IOException("Could not open MediaStore output stream [${attempt.label}]")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            val resolvedDisplayName = queryActualDisplayName(itemUri, attempt.filename)
            return PublishedMedia(
                uriString = itemUri.toString(),
                displayName = resolvedDisplayName,
                mimeType = reportedMimeType,
                sizeBytes = sizeBytes
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    private fun publishToMediaStore(
        sourceFile: File,
        safeFilename: String,
        extension: String,
        mimeType: String,
        mode: DownloadMode,
        sizeBytes: Long,
        subfolderSegments: List<String>
    ): PublishedMedia {
        val ext = extension.lowercase()
        val dedupFilename = buildCollisionFallbackFilename(safeFilename)

        val attempts: List<MediaStorePublishAttempt> = when (mode) {
            DownloadMode.AUDIO_ONLY -> {
                val musicUri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val musicPath = buildRelativePath("${Environment.DIRECTORY_MUSIC}/Shrey", subfolderSegments)
                val downloadsUri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val downloadsPath = buildRelativePath("${Environment.DIRECTORY_DOWNLOADS}/Shrey", subfolderSegments)

                buildList {
                    if (ext !in MEDIASTORE_AUDIO_UNFRIENDLY_EXTENSIONS) {
                        val audioMimes = when (ext) {
                            "opus" -> listOf("audio/opus", "audio/ogg")
                            "m4a" -> listOf("audio/mp4", "audio/m4a")
                            else -> listOf(mimeType)
                        }.distinct()
                        audioMimes.forEachIndexed { idx, candidateMime ->
                            add(
                                MediaStorePublishAttempt(
                                    label = "MediaStore.Audio#$idx",
                                    collectionUri = musicUri,
                                    relativePath = musicPath,
                                    filename = safeFilename,
                                    insertMimeType = candidateMime,
                                    isAudioCollection = true
                                )
                            )
                        }
                        add(
                            MediaStorePublishAttempt(
                                label = "MediaStore.Audio#dedup",
                                collectionUri = musicUri,
                                relativePath = musicPath,
                                filename = dedupFilename,
                                insertMimeType = audioMimes.first(),
                                isAudioCollection = true
                            )
                        )
                    }
                    // Fallback to MediaStore.Downloads for containers whose extension Android's MimeMap
                    // maps to video/* (e.g. .webm Opus audio) or when OEM MediaStore.Audio rejects MIME.
                    add(
                        MediaStorePublishAttempt(
                            label = "MediaStore.Downloads#audio",
                            collectionUri = downloadsUri,
                            relativePath = downloadsPath,
                            filename = safeFilename,
                            insertMimeType = mimeType,
                            isAudioCollection = false
                        )
                    )
                    add(
                        MediaStorePublishAttempt(
                            label = "MediaStore.Downloads#dedup",
                            collectionUri = downloadsUri,
                            relativePath = downloadsPath,
                            filename = dedupFilename,
                            insertMimeType = mimeType,
                            isAudioCollection = false
                        )
                    )
                    if (mimeType != "application/octet-stream") {
                        add(
                            MediaStorePublishAttempt(
                                label = "MediaStore.Downloads#octet",
                                collectionUri = downloadsUri,
                                relativePath = downloadsPath,
                                filename = dedupFilename,
                                insertMimeType = "application/octet-stream",
                                isAudioCollection = false
                            )
                        )
                    }
                }
            }
            DownloadMode.VIDEO_AUDIO, DownloadMode.VIDEO_ONLY -> {
                val videoUri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val videoPath = buildRelativePath("${Environment.DIRECTORY_MOVIES}/Shrey", subfolderSegments)
                listOf(
                    MediaStorePublishAttempt(
                        label = "MediaStore.Video",
                        collectionUri = videoUri,
                        relativePath = videoPath,
                        filename = safeFilename,
                        insertMimeType = mimeType,
                        isAudioCollection = false
                    ),
                    MediaStorePublishAttempt(
                        label = "MediaStore.Video#dedup",
                        collectionUri = videoUri,
                        relativePath = videoPath,
                        filename = dedupFilename,
                        insertMimeType = mimeType,
                        isAudioCollection = false
                    )
                )
            }
            DownloadMode.THUMBNAIL_ONLY -> {
                val imageUri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val imagePath = buildRelativePath("${Environment.DIRECTORY_PICTURES}/Shrey", subfolderSegments)
                listOf(
                    MediaStorePublishAttempt(
                        label = "MediaStore.Images",
                        collectionUri = imageUri,
                        relativePath = imagePath,
                        filename = safeFilename,
                        insertMimeType = mimeType,
                        isAudioCollection = false
                    ),
                    MediaStorePublishAttempt(
                        label = "MediaStore.Images#dedup",
                        collectionUri = imageUri,
                        relativePath = imagePath,
                        filename = dedupFilename,
                        insertMimeType = mimeType,
                        isAudioCollection = false
                    )
                )
            }
        }

        var lastError: Throwable? = null
        val failureNotes = mutableListOf<String>()
        for (attempt in attempts) {
            try {
                return insertAndWriteMediaStore(
                    attempt = attempt,
                    sourceFile = sourceFile,
                    reportedMimeType = mimeType,
                    sizeBytes = sizeBytes
                )
            } catch (t: Throwable) {
                lastError = t
                val msg = t.message.orEmpty()
                val lower = msg.lowercase()
                if (lower.contains("enospc") || lower.contains("no space left")) {
                    throw ShreyError.InsufficientStorage("MediaStore write failed (ENOSPC): $msg")
                }
                val note = "${attempt.label}(${attempt.insertMimeType}) -> ${t::class.java.simpleName}: ${msg.take(180)}"
                failureNotes += note
                Log.w(TAG, "MediaStore publish attempt failed for mode=$mode ext=$ext: $note")
            }
        }

        val summary = failureNotes.joinToString(" | ")
        Log.e(TAG, "All MediaStore publish attempts failed for mode=$mode ext=$ext size=$sizeBytes: $summary", lastError)
        throw ShreyError.StorageWriteFailed("MediaStore publish failed [mode=$mode ext=$ext]: $summary")
    }

    private fun publishToSafTree(
        sourceFile: File,
        treeUriString: String,
        safeFilename: String,
        extension: String,
        mimeType: String,
        mode: DownloadMode?,
        sizeBytes: Long,
        subfolderSegments: List<String>
    ): PublishedMedia {
        val treeUri = Uri.parse(treeUriString)
        val rootDir = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDir == null || !rootDir.exists() || !rootDir.canWrite()) {
            Log.e(
                TAG,
                "SAF root unavailable/non-writable mode=$mode ext=$extension authority=${treeUri.authority}"
            )
            throw ShreyError.StorageWriteFailed("Custom destination folder permission is unavailable or revoked")
        }

        var targetDir: DocumentFile = rootDir
        for (segment in subfolderSegments) {
            val existingChild = targetDir.findFile(segment)?.takeIf { it.isDirectory }
            targetDir = existingChild ?: targetDir.createDirectory(segment)
                ?: throw ShreyError.StorageWriteFailed("Could not create folder '$segment' in selected destination")
        }

        val existingNames = targetDir.listFiles().mapNotNull { it.name }.toSet()
        val uniqueFilename = FilenameSanitizer.deduplicateFilename(safeFilename, existingNames)

        val targetDoc = runCatching { targetDir.createFile(mimeType, uniqueFilename) }
            .onFailure { err ->
                Log.w(
                    TAG,
                    "SAF createFile failed for mime=$mimeType ext=$extension (${err::class.java.simpleName}: ${err.message}); retrying with octet-stream"
                )
            }
            .getOrNull()
            ?: runCatching {
                if (mimeType != "application/octet-stream") {
                    targetDir.createFile("application/octet-stream", uniqueFilename)
                } else {
                    null
                }
            }.getOrNull()
            ?: run {
                Log.e(
                    TAG,
                    "SAF createFile returned null for mode=$mode ext=$extension mime=$mimeType authority=${treeUri.authority}"
                )
                throw ShreyError.StorageWriteFailed(
                    "SAF could not create document [mode=$mode ext=$extension mime=$mimeType]"
                )
            }

        try {
            context.contentResolver.openOutputStream(targetDoc.uri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IOException("Could not open SAF output stream")

            return PublishedMedia(
                uriString = targetDoc.uri.toString(),
                displayName = targetDoc.name ?: uniqueFilename,
                mimeType = mimeType,
                sizeBytes = sizeBytes
            )
        } catch (t: Throwable) {
            runCatching { targetDoc.delete() }
            Log.e(
                TAG,
                "SAF stream write failed for mode=$mode ext=$extension mime=$mimeType: ${t::class.java.simpleName}: ${t.message}",
                t
            )
            if (t is ShreyError) throw t
            throw ShreyError.StorageWriteFailed(
                "Custom folder write failed [mode=$mode ext=$extension] (${t::class.java.simpleName}): ${t.message}"
            )
        }
    }

    fun isUriAccessible(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    fun deletePublishedUri(uriString: String?): Boolean {
        return deletePublishedUriWithResult(uriString, allowSystemApprovalRequest = false) is FileDeleteResult.Success
    }

    /**
     * Deletes a single previously published file strictly by its stored content/document URI.
     *
     * - MediaStore URIs (`content://media/...`): never routed through `DocumentFile.canWrite()`
     *   (which always returns false for MediaStore URIs). Attempts direct `ContentResolver.delete`,
     *   handles Android 10 `RecoverableSecurityException`, and on Android 11+ builds a system
     *   approval `IntentSender` via `MediaStore.createDeleteRequest(resolver, listOf(uri))`.
     * - SAF document URIs (`DocumentsContract.isDocumentUri`): validates persisted URI permissions
     *   and deletes via `DocumentsContract.deleteDocument` (never reconstructed file paths).
     */
    fun deletePublishedUriWithResult(
        uriString: String?,
        allowSystemApprovalRequest: Boolean = true
    ): FileDeleteResult {
        if (uriString.isNullOrBlank()) return FileDeleteResult.Success(alreadyMissing = true)

        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return FileDeleteResult.Failure("Stored file URI is invalid.")

        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return FileDeleteResult.Failure("Only Android MediaStore and SAF content URIs can be deleted.")
        }

        return when {
            isMediaStoreUri(uri) -> deleteMediaStoreUri(uri, allowSystemApprovalRequest)
            isSafDocumentUri(uri) -> deleteSafDocumentUri(uri)
            else -> deleteGenericContentUri(uri)
        }
    }

    fun confirmDeletedAfterSystemApproval(
        uriString: String?,
        requiresReDeleteAfterGrant: Boolean
    ): FileDeleteResult {
        if (uriString.isNullOrBlank()) return FileDeleteResult.Success(alreadyMissing = true)
        if (requiresReDeleteAfterGrant) {
            return deletePublishedUriWithResult(uriString, allowSystemApprovalRequest = false)
        }
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return FileDeleteResult.Failure("Stored file URI is invalid.")

        val absenceState = if (isMediaStoreUri(uri)) {
            checkMediaStorePresence(uri)
        } else {
            if (isUriAccessible(uriString)) UriPresence.EXISTS else UriPresence.ABSENT
        }
        return when (absenceState) {
            UriPresence.ABSENT -> FileDeleteResult.Success(alreadyMissing = false)
            UriPresence.EXISTS -> deletePublishedUriWithResult(uriString, allowSystemApprovalRequest = false)
            UriPresence.PERMISSION_DENIED -> FileDeleteResult.PermissionRequired(
                message = "Android did not confirm deletion of this file."
            )
            UriPresence.UNKNOWN -> FileDeleteResult.Failure(
                message = "Could not verify whether Android removed this file."
            )
        }
    }

    internal fun isMediaStoreUri(uri: Uri): Boolean {
        return uri.scheme == ContentResolver.SCHEME_CONTENT &&
            uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)
    }

    internal fun isSafDocumentUri(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        if (uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)) return false
        if (runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)) {
            return true
        }
        val segments = uri.pathSegments.orEmpty()
        val hasDocumentSegment = (segments.size == 2 && segments[0] == "document") ||
            (segments.size == 4 && segments[0] == "tree" && segments[2] == "document")
        return hasDocumentSegment && uri.authority?.contains("documents", ignoreCase = true) == true
    }

    private fun deleteMediaStoreUri(
        uri: Uri,
        allowSystemApprovalRequest: Boolean
    ): FileDeleteResult {
        return try {
            val deletedRows = context.contentResolver.delete(uri, null, null)
            if (deletedRows > 0) {
                return FileDeleteResult.Success(alreadyMissing = false)
            }
            when (checkMediaStorePresence(uri)) {
                UriPresence.ABSENT -> FileDeleteResult.Success(alreadyMissing = true)
                UriPresence.EXISTS, UriPresence.PERMISSION_DENIED -> {
                    if (allowSystemApprovalRequest) {
                        buildMediaStoreDeleteRequest(uri)?.let { sender ->
                            return FileDeleteResult.PermissionRequired(
                                message = "Approve deletion in the Android system dialog to delete this file.",
                                intentSender = sender,
                                requiresReDeleteAfterGrant = false
                            )
                        }
                    }
                    FileDeleteResult.Failure(
                        "Android MediaStore did not delete this file. You can remove it from your device Files or Gallery app."
                    )
                }
                UriPresence.UNKNOWN -> FileDeleteResult.Failure(
                    "Could not confirm file deletion in Android MediaStore."
                )
            }
        } catch (rse: RecoverableSecurityException) {
            if (allowSystemApprovalRequest) {
                val createDeleteSender = buildMediaStoreDeleteRequest(uri)
                if (createDeleteSender != null) {
                    FileDeleteResult.PermissionRequired(
                        message = "Approve deletion in the Android system dialog to delete this file.",
                        intentSender = createDeleteSender,
                        requiresReDeleteAfterGrant = false
                    )
                } else {
                    FileDeleteResult.PermissionRequired(
                        message = "Approve deletion in the Android system dialog to delete this file.",
                        intentSender = rse.userAction.actionIntent.intentSender,
                        requiresReDeleteAfterGrant = true
                    )
                }
            } else {
                FileDeleteResult.PermissionRequired(
                    message = "Android MediaStore denied permission to delete this file."
                )
            }
        } catch (_: SecurityException) {
            if (allowSystemApprovalRequest) {
                val createDeleteSender = buildMediaStoreDeleteRequest(uri)
                if (createDeleteSender != null) {
                    return FileDeleteResult.PermissionRequired(
                        message = "Approve deletion in the Android system dialog to delete this file.",
                        intentSender = createDeleteSender,
                        requiresReDeleteAfterGrant = false
                    )
                }
            }
            FileDeleteResult.PermissionRequired(
                message = "Android MediaStore denied permission to delete this file directly. Delete it from your device Files or Gallery app."
            )
        } catch (_: FileNotFoundException) {
            FileDeleteResult.Success(alreadyMissing = true)
        } catch (t: Throwable) {
            if (checkMediaStorePresence(uri) == UriPresence.ABSENT) {
                FileDeleteResult.Success(alreadyMissing = true)
            } else {
                FileDeleteResult.Failure("Could not delete file: ${t.message ?: "storage error"}")
            }
        }
    }

    private fun deleteSafDocumentUri(uri: Uri): FileDeleteResult {
        val hasWriteGrant = hasPersistedWriteGrantForUri(uri)
        return try {
            val probe = probeSafDocument(uri)
            when (probe) {
                SafProbeResult.Absent -> return FileDeleteResult.Success(alreadyMissing = true)
                SafProbeResult.PermissionDenied -> {
                    return FileDeleteResult.PermissionRequired(
                        message = "Folder write permission was revoked. Re-select the folder in Settings to restore access."
                    )
                }
                is SafProbeResult.Present -> {
                    val supportsDelete = probe.flags == null ||
                        (probe.flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    if (!supportsDelete) {
                        return if (!hasWriteGrant) {
                            FileDeleteResult.PermissionRequired(
                                message = "Folder write permission is unavailable. Re-select the folder in Settings to restore write access."
                            )
                        } else {
                            FileDeleteResult.Failure(
                                "The selected storage provider does not allow deleting this document."
                            )
                        }
                    }
                }
                SafProbeResult.Unknown -> Unit
            }

            val deletedByContract = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }.getOrElse { err ->
                if (err is SecurityException || err is FileNotFoundException) throw err
                false
            }
            if (deletedByContract) {
                return FileDeleteResult.Success(alreadyMissing = false)
            }

            val deletedByDocFile = runCatching {
                DocumentFile.fromSingleUri(context, uri)?.delete() == true
            }.getOrElse { err ->
                if (err is SecurityException || err is FileNotFoundException) throw err
                false
            }
            if (deletedByDocFile) {
                return FileDeleteResult.Success(alreadyMissing = false)
            }

            when (probeSafDocument(uri)) {
                SafProbeResult.Absent -> FileDeleteResult.Success(alreadyMissing = true)
                SafProbeResult.PermissionDenied -> FileDeleteResult.PermissionRequired(
                    message = "Folder write permission was revoked. Re-select the folder in Settings or delete the file in your Files app."
                )
                else -> if (!hasWriteGrant) {
                    FileDeleteResult.PermissionRequired(
                        message = "Folder write permission is unavailable. Re-select the folder in Settings to restore write access."
                    )
                } else {
                    FileDeleteResult.Failure(
                        "The storage provider did not delete this document. You can remove it from your Files app."
                    )
                }
            }
        } catch (_: SecurityException) {
            FileDeleteResult.PermissionRequired(
                message = "Folder write permission is unavailable or revoked. Re-select the folder in Settings or delete the file in your Files app."
            )
        } catch (_: FileNotFoundException) {
            FileDeleteResult.Success(alreadyMissing = true)
        } catch (t: Throwable) {
            if (probeSafDocument(uri) == SafProbeResult.Absent) {
                FileDeleteResult.Success(alreadyMissing = true)
            } else {
                FileDeleteResult.Failure("Could not delete document: ${t.message ?: "storage error"}")
            }
        }
    }

    private fun deleteGenericContentUri(uri: Uri): FileDeleteResult {
        return try {
            val deletedRows = context.contentResolver.delete(uri, null, null)
            if (deletedRows > 0) {
                FileDeleteResult.Success(alreadyMissing = false)
            } else if (!isUriAccessible(uri.toString())) {
                FileDeleteResult.Success(alreadyMissing = true)
            } else {
                FileDeleteResult.Failure("Storage provider did not delete this file.")
            }
        } catch (_: SecurityException) {
            FileDeleteResult.PermissionRequired(
                message = "Storage permission was denied for this file."
            )
        } catch (_: FileNotFoundException) {
            FileDeleteResult.Success(alreadyMissing = true)
        } catch (t: Throwable) {
            FileDeleteResult.Failure("Could not delete file: ${t.message ?: "storage error"}")
        }
    }

    private fun buildMediaStoreDeleteRequest(uri: Uri): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender
        }.getOrNull()
    }

    private enum class UriPresence { EXISTS, ABSENT, PERMISSION_DENIED, UNKNOWN }

    private fun checkMediaStorePresence(uri: Uri): UriPresence {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) UriPresence.EXISTS else UriPresence.ABSENT
            } ?: run {
                try {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                        UriPresence.EXISTS
                    } ?: UriPresence.ABSENT
                } catch (_: FileNotFoundException) {
                    UriPresence.ABSENT
                } catch (_: SecurityException) {
                    UriPresence.PERMISSION_DENIED
                }
            }
        } catch (_: FileNotFoundException) {
            UriPresence.ABSENT
        } catch (_: SecurityException) {
            UriPresence.PERMISSION_DENIED
        } catch (_: Throwable) {
            UriPresence.UNKNOWN
        }
    }

    private sealed interface SafProbeResult {
        data class Present(val flags: Int?) : SafProbeResult
        data object Absent : SafProbeResult
        data object PermissionDenied : SafProbeResult
        data object Unknown : SafProbeResult
    }

    private fun probeSafDocument(uri: Uri): SafProbeResult {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_FLAGS
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    SafProbeResult.Absent
                } else {
                    val flagsIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    val flags = if (flagsIndex >= 0 && !cursor.isNull(flagsIndex)) {
                        cursor.getInt(flagsIndex)
                    } else {
                        null
                    }
                    SafProbeResult.Present(flags)
                }
            } ?: SafProbeResult.Unknown
        } catch (_: FileNotFoundException) {
            SafProbeResult.Absent
        } catch (_: SecurityException) {
            SafProbeResult.PermissionDenied
        } catch (_: IllegalArgumentException) {
            SafProbeResult.Absent
        } catch (_: Throwable) {
            SafProbeResult.Unknown
        }
    }

    private fun hasPersistedWriteGrantForUri(uri: Uri): Boolean {
        val directGrant = runCatching {
            context.checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (directGrant) return true

        val targetTreeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        val persisted = runCatching { context.contentResolver.persistedUriPermissions }.getOrNull().orEmpty()
        return persisted.any { perm ->
            if (!perm.isWritePermission) return@any false
            val grantedUri = perm.uri
            if (grantedUri == uri) return@any true
            if (!grantedUri.authority.equals(uri.authority, ignoreCase = true)) return@any false
            val grantedTreeId = runCatching { DocumentsContract.getTreeDocumentId(grantedUri) }.getOrNull()
            targetTreeId != null && grantedTreeId != null && grantedTreeId == targetTreeId
        }
    }

    fun buildOpenIntent(uriString: String, mimeType: String?): Intent {
        val uri = Uri.parse(uriString)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(uriString: String, mimeType: String?, title: String): Intent {
        val uri = Uri.parse(uriString)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share $title").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
