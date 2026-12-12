package com.shrey.downloader.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.shrey.downloader.core.database.ShreyDatabase
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadProgress
import com.shrey.downloader.domain.model.DownloadRequest
import com.shrey.downloader.domain.model.DownloadStage
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadRepositoryRobolectricTest {

    private lateinit var database: ShreyDatabase
    private lateinit var repository: RoomDownloadRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ShreyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomDownloadRepository(database.downloadDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun sampleRequest(id: String) = DownloadRequest(
        downloadId = id,
        sourceUrl = "https://example.org/watch?v=$id",
        mediaTitle = "Test Media $id",
        creator = "Creator",
        thumbnailUrl = null,
        mode = DownloadMode.VIDEO_AUDIO,
        selectedFormatId = "va_18",
        formatSelector = "18",
        outputExtension = "mp4",
        qualityLabel = "Video · 360p"
    )

    @Test
    fun `enqueue progress completion and history removal work deterministically`() = runTest {
        val id = repository.enqueue(sampleRequest("job-1"))
        val queued = repository.getDownload(id)
        assertNotNull(queued)
        assertEquals(DownloadStage.QUEUED, queued?.stage)

        repository.updateProgress(
            DownloadProgress(
                downloadId = id,
                stage = DownloadStage.DOWNLOADING,
                downloadedBytes = 5_000_000L,
                totalBytes = 10_000_000L,
                progressPercent = 50f,
                speedText = "2.5MiB/s",
                etaSeconds = 2L,
                message = "Downloading · 2.5MiB/s"
            )
        )
        val inProgress = repository.getDownload(id)
        assertEquals(DownloadStage.DOWNLOADING, inProgress?.stage)
        assertEquals(50f, inProgress?.progressPercent)

        repository.markCompleted(
            downloadId = id,
            destinationUri = "content://media/external/video/media/42",
            displayName = "Test Media job-1.mp4",
            mimeType = "video/mp4",
            fileSizeBytes = 10_000_000L
        )
        val completed = repository.getDownload(id)
        assertEquals(DownloadStage.COMPLETED, completed?.stage)
        assertEquals(100f, completed?.progressPercent)
        assertEquals("content://media/external/video/media/42", completed?.destinationUri)

        val observed = repository.observeDownloads().first()
        assertEquals(1, observed.size)

        repository.removeFromHistory(id)
        assertNull(repository.getDownload(id))
    }

    @Test
    fun `failure retry cancel and process death reconciliation transition cleanly`() = runTest {
        repository.enqueue(sampleRequest("job-fail"))
        repository.markFailed("job-fail", "Network lost", "UnknownHostException")
        assertEquals(DownloadStage.FAILED, repository.getDownload("job-fail")?.stage)

        val retryReq = repository.prepareRetry("job-fail")
        assertNotNull(retryReq)
        val retried = repository.getDownload("job-fail")
        assertEquals(DownloadStage.QUEUED, retried?.stage)
        assertEquals(1, retried?.retryCount)

        repository.markCancelled("job-fail")
        assertEquals(DownloadStage.CANCELLED, repository.getDownload("job-fail")?.stage)

        // Simulate in-flight job interrupted by process death
        repository.enqueue(sampleRequest("job-inflight"))
        repository.updateProgress(
            DownloadProgress(downloadId = "job-inflight", stage = DownloadStage.DOWNLOADING, progressPercent = 34f)
        )
        val recoveredCount = repository.reconcileInterruptedJobs()
        assertEquals(1, recoveredCount)
        assertEquals(DownloadStage.INTERRUPTED, repository.getDownload("job-inflight")?.stage)
    }

    @Test
    fun `hiding or clearing downloads history preserves library items and library hide supports unhide recovery`() = runTest {
        repository.enqueue(sampleRequest("saved-1"))
        repository.markCompleted(
            downloadId = "saved-1",
            destinationUri = "content://media/external/video/media/101",
            displayName = "Saved Clip 1.mp4",
            mimeType = "video/mp4",
            fileSizeBytes = 12_000_000L
        )
        repository.enqueue(sampleRequest("saved-2"))
        repository.markCompleted(
            downloadId = "saved-2",
            destinationUri = "content://media/external/video/media/102",
            displayName = "Saved Clip 2.mp4",
            mimeType = "video/mp4",
            fileSizeBytes = 24_000_000L
        )
        repository.enqueue(sampleRequest("failed-1"))
        repository.markFailed("failed-1", "Network timeout", null)

        // Removing a single item from Downloads history hides only from Downloads, NOT Library
        repository.setHiddenFromDownloadsHistory("saved-1", hidden = true)
        val afterSingleHide = repository.getDownload("saved-1")
        assertNotNull(afterSingleHide)
        assertTrue(afterSingleHide!!.hiddenFromDownloadsHistory)
        assertFalse(afterSingleHide.hiddenFromLibrary)

        // Clearing Downloads history hides remaining completed items from Downloads, deletes failed history,
        // and leaves ALL completed items intact and visible in Library
        val cleared = repository.clearDownloadsHistory()
        assertEquals(2, cleared) // saved-2 hidden + failed-1 deleted
        assertNull(repository.getDownload("failed-1"))
        val saved2AfterClear = repository.getDownload("saved-2")
        assertNotNull(saved2AfterClear)
        assertTrue(saved2AfterClear!!.hiddenFromDownloadsHistory)
        assertFalse(saved2AfterClear.hiddenFromLibrary)

        // Hiding an item in Library keeps its DB record intact and allows per-item or bulk Unhide recovery
        repository.setHiddenFromLibrary("saved-1", hidden = true)
        repository.setHiddenFromLibrary("saved-2", hidden = true)
        assertTrue(repository.getDownload("saved-1")!!.hiddenFromLibrary)
        assertTrue(repository.getDownload("saved-2")!!.hiddenFromLibrary)

        repository.setHiddenFromLibrary("saved-1", hidden = false)
        assertFalse(repository.getDownload("saved-1")!!.hiddenFromLibrary)
        assertTrue(repository.getDownload("saved-2")!!.hiddenFromLibrary)

        val restored = repository.unhideAllFromLibrary()
        assertEquals(1, restored)
        assertFalse(repository.getDownload("saved-2")!!.hiddenFromLibrary)
    }

    @Test
    fun `migration 3 to 4 preserves existing rows with visible defaults for downloads and library`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shrey_migration_3_4_test.db"
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `downloads` (
                            `id` TEXT NOT NULL, `sourceUrl` TEXT NOT NULL, `title` TEXT NOT NULL,
                            `creator` TEXT, `thumbnailUrl` TEXT, `selectedFormatId` TEXT NOT NULL,
                            `formatSelector` TEXT NOT NULL, `qualityLabel` TEXT NOT NULL,
                            `requestedMode` TEXT NOT NULL, `outputContainer` TEXT NOT NULL,
                            `audioOutputFormat` TEXT NOT NULL, `thumbnailOutputFormat` TEXT NOT NULL,
                            `requiresMerge` INTEGER NOT NULL, `status` TEXT NOT NULL,
                            `progress` REAL NOT NULL, `downloadedBytes` INTEGER, `totalBytes` INTEGER,
                            `speedText` TEXT, `etaSeconds` INTEGER, `statusMessage` TEXT,
                            `destinationTreeUri` TEXT, `destinationUri` TEXT, `outputDisplayName` TEXT,
                            `mimeType` TEXT, `createdAt` INTEGER NOT NULL, `startedAt` INTEGER,
                            `completedAt` INTEGER, `lastError` TEXT, `technicalError` TEXT,
                            `retryCount` INTEGER NOT NULL, `batchId` TEXT, `mediaId` TEXT,
                            `relativeSubfolder` TEXT, PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `download_batches` (
                            `batchId` TEXT NOT NULL, `sourceUrl` TEXT NOT NULL, `canonicalId` TEXT NOT NULL,
                            `sourceType` TEXT NOT NULL, `displayName` TEXT NOT NULL, `creator` TEXT,
                            `thumbnailUrl` TEXT, `status` TEXT NOT NULL, `qualityPreset` TEXT NOT NULL,
                            `downloadMode` TEXT NOT NULL, `audioOutputFormat` TEXT NOT NULL,
                            `wifiOnly` INTEGER NOT NULL, `discoveredCount` INTEGER NOT NULL,
                            `selectedCount` INTEGER NOT NULL, `completedCount` INTEGER NOT NULL,
                            `failedCount` INTEGER NOT NULL, `skippedCount` INTEGER NOT NULL,
                            `activeCount` INTEGER NOT NULL, `totalBytesDownloaded` INTEGER NOT NULL,
                            `checkpointNextIndex` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                            `updatedAt` INTEGER NOT NULL, `lastError` TEXT,
                            `discoveryStatus` TEXT NOT NULL DEFAULT 'COMPLETED',
                            `targetLimit` INTEGER, `knownTotalCount` INTEGER,
                            `discoveryError` TEXT, `selectedTabsCsv` TEXT NOT NULL DEFAULT '',
                            PRIMARY KEY(`batchId`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `batch_items` (
                            `itemId` TEXT NOT NULL, `batchId` TEXT NOT NULL, `downloadId` TEXT,
                            `mediaId` TEXT NOT NULL, `position` INTEGER NOT NULL, `title` TEXT NOT NULL,
                            `sourceUrl` TEXT NOT NULL, `thumbnailUrl` TEXT, `durationSeconds` INTEGER,
                            `tab` TEXT, `status` TEXT NOT NULL, `progressPercent` REAL NOT NULL,
                            `downloadedBytes` INTEGER, `totalBytes` INTEGER, `speedText` TEXT,
                            `etaSeconds` INTEGER, `destinationUri` TEXT, `outputDisplayName` TEXT,
                            `mimeType` TEXT, `errorMessage` TEXT, `technicalError` TEXT,
                            `retryCount` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                            PRIMARY KEY(`itemId`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_items_batchId` ON `batch_items` (`batchId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_items_downloadId` ON `batch_items` (`downloadId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_items_mediaId` ON `batch_items` (`mediaId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_items_batchId_status_position` ON `batch_items` (`batchId`, `status`, `position`)")
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `channel_discovery_checkpoints` (
                            `batchId` TEXT NOT NULL, `tab` TEXT NOT NULL, `nextStartIndex` INTEGER NOT NULL,
                            `discoveredCount` INTEGER NOT NULL, `isExhausted` INTEGER NOT NULL,
                            `lastError` TEXT, `updatedAt` INTEGER NOT NULL,
                            PRIMARY KEY(`batchId`, `tab`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_channel_discovery_checkpoints_batchId` ON `channel_discovery_checkpoints` (`batchId`)")
                    db.execSQL(
                        """
                        INSERT INTO `downloads` VALUES (
                            'v3_row', 'https://youtube.com/watch?v=v3', 'Existing v3 Video', 'Creator', NULL,
                            '18', '18', '360p', 'VIDEO_AUDIO', 'mp4', 'ORIGINAL', 'ORIGINAL',
                            0, 'COMPLETED', 100.0, 1000, 1000, NULL, NULL, 'Saved', NULL,
                            'content://media/external/video/media/9', 'Existing v3 Video.mp4', 'video/mp4',
                            1700000000, 1700000001, 1700000005, NULL, NULL, 0, NULL, 'v3', NULL
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, ShreyDatabase::class.java, dbName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addMigrations(
                ShreyDatabase.MIGRATION_1_2,
                ShreyDatabase.MIGRATION_2_3,
                ShreyDatabase.MIGRATION_3_4,
                ShreyDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRepo = RoomDownloadRepository(migrated.downloadDao())
            val item = migratedRepo.getDownload("v3_row")
            assertNotNull(item)
            assertEquals("Existing v3 Video", item?.title)
            assertFalse(item!!.hiddenFromDownloadsHistory)
            assertFalse(item.hiddenFromLibrary)
            assertEquals(null, item.subtitleUri)
            assertFalse(item.subtitleIsAutoGenerated)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()
        }
    }
}
