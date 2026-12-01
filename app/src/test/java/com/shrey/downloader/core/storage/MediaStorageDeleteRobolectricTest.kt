package com.shrey.downloader.core.storage

import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.app.RemoteAction
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shrey.downloader.core.database.ShreyDatabase
import com.shrey.downloader.core.notifications.DownloadNotificationManager
import com.shrey.downloader.core.service.DownloadQueueManager
import com.shrey.downloader.data.local.SettingsDataStore
import com.shrey.downloader.data.repository.RoomDownloadRepository
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadProgress
import com.shrey.downloader.domain.model.DownloadRequest
import com.shrey.downloader.domain.model.DownloadResult
import com.shrey.downloader.domain.repository.DownloadEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaStorageDeleteRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: ShreyDatabase
    private lateinit var repository: RoomDownloadRepository
    private lateinit var publisher: MediaStoragePublisher
    private lateinit var queueManager: DownloadQueueManager

    private val noOpEngine = object : DownloadEngine {
        override suspend fun download(
            request: DownloadRequest,
            onProgress: (DownloadProgress) -> Unit
        ): DownloadResult = DownloadResult.Cancelled

        override suspend fun cancel(downloadId: String) = Unit
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ShreyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomDownloadRepository(database.downloadDao())
        publisher = MediaStoragePublisher(context)
        queueManager = DownloadQueueManager(
            context = context,
            repository = repository,
            downloadEngine = noOpEngine,
            storagePublisher = publisher,
            settingsDataStore = SettingsDataStore(context),
            notificationManager = DownloadNotificationManager(context)
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertCompleted(id: String, uri: String) {
        repository.enqueue(
            DownloadRequest(
                downloadId = id,
                sourceUrl = "https://example.org/watch?v=$id",
                mediaTitle = "Video $id",
                creator = "Creator",
                thumbnailUrl = null,
                mode = DownloadMode.VIDEO_AUDIO,
                selectedFormatId = "18",
                formatSelector = "18",
                outputExtension = "mp4",
                qualityLabel = "Video · 360p"
            )
        )
        repository.markCompleted(
            downloadId = id,
            destinationUri = uri,
            displayName = "Video $id.mp4",
            mimeType = "video/mp4",
            fileSizeBytes = 2048L
        )
    }

    @Test
    fun `classifies MediaStore URIs separately from SAF document URIs and rejects file paths`() {
        val mediaUri = Uri.parse("content://media/external_primary/video/media/42")
        assertTrue(publisher.isMediaStoreUri(mediaUri))
        assertFalse(publisher.isSafDocumentUri(mediaUri))

        val safUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Shrey/video.mp4"
        )
        assertTrue(publisher.isSafDocumentUri(safUri))
        assertFalse(publisher.isMediaStoreUri(safUri))

        val rawPathResult = publisher.deletePublishedUriWithResult("file:///sdcard/Movies/Shrey/test.mp4")
        assertTrue(rawPathResult is FileDeleteResult.Failure)
        assertEquals(FileDeleteOutcome.FAILURE, rawPathResult.outcome)
    }

    @Test
    fun `MediaStore direct deletion removes physical URI and cleans up Room record`() = runTest {
        val fakeMedia = FakeMediaStoreProvider(mode = FakeMediaStoreProvider.Mode.DIRECT_DELETE)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, fakeMedia)

        val uri = "content://media/external_primary/video/media/101"
        insertCompleted("ms-direct", uri)

        val result = queueManager.deleteDownloadedFileAndRecord("ms-direct")
        assertTrue(result is FileDeleteResult.Success)
        assertFalse((result as FileDeleteResult.Success).alreadyMissing)
        assertEquals(1, fakeMedia.deleteCalls)
        assertNull(repository.getDownload("ms-direct"))
    }

    @Test
    fun `MediaStore RecoverableSecurityException preserves DB row until approved and cancels cleanly`() = runTest {
        val fakeMedia = FakeMediaStoreProvider(
            mode = FakeMediaStoreProvider.Mode.RECOVERABLE_THEN_DIRECT,
            appContext = context
        )
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, fakeMedia)

        val uri = "content://media/external_primary/video/media/202"
        insertCompleted("ms-recoverable", uri)

        val initial = queueManager.deleteDownloadedFileAndRecord("ms-recoverable")
        assertTrue(initial is FileDeleteResult.PermissionRequired)
        val perm = initial as FileDeleteResult.PermissionRequired
        assertEquals(FileDeleteOutcome.PERMISSION_REQUIRED, perm.outcome)
        assertNotNull("Expected system approval IntentSender", perm.intentSender)
        // DB record MUST remain intact while awaiting user approval
        assertNotNull(repository.getDownload("ms-recoverable"))

        // User cancels the system dialog -> CANCELLED result and DB record still preserved
        val cancelled = queueManager.completeApprovedFileDeletion(
            downloadId = "ms-recoverable",
            approved = false,
            requiresReDeleteAfterGrant = perm.requiresReDeleteAfterGrant
        )
        assertTrue(cancelled is FileDeleteResult.Cancelled)
        assertEquals(FileDeleteOutcome.CANCELLED, cancelled.outcome)
        assertNotNull(repository.getDownload("ms-recoverable"))

        // User approves the system dialog -> re-delete succeeds and DB record is removed
        val approved = queueManager.completeApprovedFileDeletion(
            downloadId = "ms-recoverable",
            approved = true,
            requiresReDeleteAfterGrant = true
        )
        assertTrue(approved is FileDeleteResult.Success)
        assertNull(repository.getDownload("ms-recoverable"))
    }

    private fun registerSafProvider(authority: String, provider: FakeSafDocumentsProvider) {
        val providerInfo = ProviderInfo().apply {
            this.authority = authority
            exported = true
            grantUriPermissions = true
        }
        provider.attachInfo(context, providerInfo)
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    @Test
    fun `SAF document deletion uses DocumentsContract and keeps DB record when write permission is revoked`() = runTest {
        val authority = "com.shrey.test.documents"
        val safUri = DocumentsContract.buildDocumentUri(authority, "primary:Shrey/clip.mp4")

        // Case 1: Revoked permission throws SecurityException -> PermissionRequired and DB preserved
        val deniedProvider = FakeSafDocumentsProvider(allowDelete = false, throwSecurityOnQuery = true)
        registerSafProvider(authority, deniedProvider)
        insertCompleted("saf-denied", safUri.toString())

        val deniedResult = queueManager.deleteDownloadedFileAndRecord("saf-denied")
        assertTrue(deniedResult is FileDeleteResult.PermissionRequired)
        assertEquals(FileDeleteOutcome.PERMISSION_REQUIRED, deniedResult.outcome)
        assertNotNull("DB record must stay intact when SAF permission is revoked", repository.getDownload("saf-denied"))

        // Case 2: Valid persisted grant deletes via DocumentsContract.deleteDocument -> Success & DB removed
        val allowedProvider = FakeSafDocumentsProvider(allowDelete = true, throwSecurityOnQuery = false)
        registerSafProvider(authority, allowedProvider)
        context.contentResolver.takePersistableUriPermission(
            safUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        insertCompleted("saf-ok", safUri.toString())

        val okResult = queueManager.deleteDownloadedFileAndRecord("saf-ok")
        assertTrue(okResult is FileDeleteResult.Success)
        assertEquals(1, allowedProvider.deleteDocumentCalls)
        assertNull(repository.getDownload("saf-ok"))
    }

    private class FakeMediaStoreProvider(
        private val mode: Mode,
        private val appContext: Context? = null
    ) : ContentProvider() {
        enum class Mode { DIRECT_DELETE, RECOVERABLE_THEN_DIRECT }

        var deleteCalls = 0
        private var exists = true

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cursor = MatrixCursor(arrayOf(MediaStore.MediaColumns._ID))
            if (exists) {
                cursor.addRow(arrayOf(1L))
            }
            return cursor
        }

        override fun getType(uri: Uri): String = "video/mp4"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCalls++
            if (mode == Mode.RECOVERABLE_THEN_DIRECT && deleteCalls == 1) {
                val ctx = requireNotNull(appContext)
                val pi = PendingIntent.getActivity(
                    ctx,
                    0,
                    Intent(Intent.ACTION_VIEW),
                    PendingIntent.FLAG_IMMUTABLE
                )
                val action = RemoteAction(
                    Icon.createWithContentUri("content://media/external/images/media/1"),
                    "Allow",
                    "Allow delete",
                    pi
                )
                throw RecoverableSecurityException(SecurityException("Needs user consent"), "Allow Shrey to delete?", action)
            }
            exists = false
            return 1
        }
    }

    private class FakeSafDocumentsProvider(
        private val allowDelete: Boolean,
        private val throwSecurityOnQuery: Boolean
    ) : ContentProvider() {
        var deleteDocumentCalls = 0
        private var exists = true

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            if (throwSecurityOnQuery) throw SecurityException("SAF grant revoked")
            val cursor = MatrixCursor(
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_FLAGS
                )
            )
            if (exists) {
                val flags = if (allowDelete) DocumentsContract.Document.FLAG_SUPPORTS_DELETE else 0
                cursor.addRow(arrayOf<Any>("primary:Shrey/clip.mp4", flags))
            }
            return cursor
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method == "android:deleteDocument") {
                deleteDocumentCalls++
                if (!allowDelete) throw SecurityException("SAF delete denied")
                exists = false
                return Bundle()
            }
            return super.call(method, arg, extras)
        }

        override fun getType(uri: Uri): String = "video/mp4"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
