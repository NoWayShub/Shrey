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

        val safeFilename = FilenameSanitizer.buildFilename(desiredTitle, extension)
        val mimeType = Formatters.mimeTypeForExtension(extension)

        val safeSegments = FilenameSanitizer.sanitizeSubfolderSegments(relativeSubfolder)

        if (!customTreeUriString.isNullOrBlank()) {
            return publishToSafTree(
                sourceFile = sourceFile,
                treeUriString = customTreeUriString,
                safeFilename = safeFilename,
                mimeType = mimeType,
                sizeBytes = fileSize,
                subfolderSegments = safeSegments
            )
        }

        return publishToMediaStore(
            sourceFile = sourceFile,
            safeFilename = safeFilename,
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
                mimeType = mimeType,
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

    private fun publishToMediaStore(
        sourceFile: File,
        safeFilename: String,
        mimeType: String,
        mode: DownloadMode,
        sizeBytes: Long,
        subfolderSegments: List<String>
    ): PublishedMedia {
        val resolver = context.contentResolver
        val (collectionUri, baseRelativePath) = when (mode) {
            DownloadMode.VIDEO_AUDIO, DownloadMode.VIDEO_ONLY -> {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MOVIES}/Shrey"
            }
            DownloadMode.AUDIO_ONLY -> {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MUSIC}/Shrey"
            }
            DownloadMode.THUMBNAIL_ONLY -> {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_PICTURES}/Shrey"
            }
        }

        val relativePath = if (subfolderSegments.isEmpty()) {
            baseRelativePath
        } else {
            "$baseRelativePath/${subfolderSegments.joinToString("/")}"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeFilename)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, values)
            ?: throw ShreyError.StorageWriteFailed("MediaStore rejected creation of $safeFilename")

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
            } ?: throw IOException("Could not open MediaStore output stream")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            return PublishedMedia(
                uriString = itemUri.toString(),
                displayName = safeFilename,
                mimeType = mimeType,
                sizeBytes = sizeBytes
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            if (t is ShreyError) throw t
            throw ShreyError.StorageWriteFailed("MediaStore write failed: ${t.message}")
        }
    }

    private fun publishToSafTree(
        sourceFile: File,
        treeUriString: String,
        safeFilename: String,
        mimeType: String,
        sizeBytes: Long,
        subfolderSegments: List<String>
    ): PublishedMedia {
        val treeUri = Uri.parse(treeUriString)
        val rootDir = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDir == null || !rootDir.exists() || !rootDir.canWrite()) {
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

        val targetDoc = targetDir.createFile(mimeType, uniqueFilename)
            ?: throw ShreyError.StorageWriteFailed("Could not create document in selected folder")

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
            if (t is ShreyError) throw t
            throw ShreyError.StorageWriteFailed("Custom folder write failed: ${t.message}")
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
