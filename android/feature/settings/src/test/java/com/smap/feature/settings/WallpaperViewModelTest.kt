@file:Suppress("MagicNumber")

package com.smap.feature.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.smap.core.data.wallpaper.AppWallpaperRepository
import com.smap.core.data.wallpaper.LocalWallpaper
import com.smap.core.database.datastore.UserPreferencesDataStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WallpaperViewModelTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun formatWallpaperDateLabelHandlesTodayYesterdayAndOlderDates() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val nowMs = LocalDate.of(2026, 12, 24).atStartOfDay(zone).toInstant().toEpochMilli()
        val yesterdayMs = LocalDate.of(2026, 12, 23).atStartOfDay(zone).toInstant().toEpochMilli()
        val olderMs = LocalDate.of(2026, 12, 20).atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(
            WallpaperDateBadge.Today,
            formatWallpaperDateLabel(nowMs, nowMs, Locale.forLanguageTag("vi"), zone)
        )
        assertEquals(
            WallpaperDateBadge.Yesterday,
            formatWallpaperDateLabel(yesterdayMs, nowMs, Locale.forLanguageTag("vi"), zone)
        )
        val formatted = formatWallpaperDateLabel(olderMs, nowMs, Locale.forLanguageTag("vi"), zone)
        assertTrue(formatted is WallpaperDateBadge.FormattedDate)
        assertTrue((formatted as WallpaperDateBadge.FormattedDate).text.contains("20"))
    }

    @Test
    fun selectAndDeleteActiveWallpaperResetsSelectionToDefault() = runTest {
        val dir = tempFolder.newFolder("wp_vm")
        val first = File(dir, "wp_1.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val second = File(dir, "wp_2.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val repo = FakeWallpaperRepository(
            mutableListOf(
                LocalWallpaper("wp_1.png", first, 1000L, 3L),
                LocalWallpaper("wp_2.png", second, 2000L, 3L)
            )
        )
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "prefs_${System.nanoTime()}.preferences_pb") }
        )
        val prefs = UserPreferencesDataStore(dataStore)
        val vm = WallpaperViewModel(repo, prefs)

        vm.selectWallpaper("wp_1.png")
        assertEquals(
            "wp_1.png",
            prefs.preferencesFlow.first { it.selectedWallpaperFileName == "wp_1.png" }.selectedWallpaperFileName
        )
        vm.uiState.first { it.selectedFileName == "wp_1.png" }

        vm.deleteWallpaper("wp_2.png")
        assertEquals("wp_1.png", prefs.preferencesFlow.first().selectedWallpaperFileName)
        assertEquals(listOf("wp_1.png"), vm.uiState.value.items.map { it.fileName })

        vm.deleteWallpaper("wp_1.png")
        assertNull(prefs.preferencesFlow.first { it.selectedWallpaperFileName == null }.selectedWallpaperFileName)
        assertTrue(vm.uiState.value.items.isEmpty())
    }

    @Test
    fun importFailureSetsErrorState() = runTest {
        val repo = FakeWallpaperRepository(mutableListOf(), shouldFailImport = true)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "prefs_err_${System.nanoTime()}.preferences_pb") }
        )
        val vm = WallpaperViewModel(repo, UserPreferencesDataStore(dataStore))
        val resolver: ContentResolver = ApplicationProvider.getApplicationContext<android.content.Context>()
            .contentResolver

        vm.importUri(resolver, Uri.parse("content://invalid/wallpaper"))
        assertTrue(vm.uiState.value.importError)
    }

    private class FakeWallpaperRepository(
        private val store: MutableList<LocalWallpaper>,
        private val shouldFailImport: Boolean = false
    ) : AppWallpaperRepository {
        override suspend fun listWallpapers(): List<LocalWallpaper> = store.toList()

        override suspend fun importFromStream(
            openStream: () -> InputStream?,
            mimeType: String?
        ): Result<LocalWallpaper> = if (shouldFailImport) {
            Result.failure(IllegalArgumentException("bad image"))
        } else {
            val file = File.createTempFile("wp_fake", ".png")
            openStream()?.use { input -> input.copyTo(file.outputStream()) }
                ?: ByteArrayInputStream(ByteArray(0))
            val item = LocalWallpaper(file.name, file, 3000L, file.length())
            store.add(0, item)
            Result.success(item)
        }

        override suspend fun deleteWallpaper(fileName: String): Boolean = store.removeAll { it.fileName == fileName }

        override fun resolveWallpaperFile(fileName: String?): File? = store
            .firstOrNull { it.fileName == fileName }?.file
    }
}
