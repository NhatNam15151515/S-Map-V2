@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.wallpaper.FileAppWallpaperRepository
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppWallpaperStorageTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun importsSupportedImageFormatsLosslesslyByteForByte() = runTest {
        var now = 1_700_000_000_000L
        val dir = tempFolder.newFolder("wallpapers")
        val repo = FileAppWallpaperRepository(dir, clockMs = { now })

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val jpgBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 5, 6, 7, 8)
        val webpBytes = "RIFF\u0010\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(9, 10)
        val heicBytes = byteArrayOf(0, 0, 0, 0x18) + "ftypheic".toByteArray(Charsets.US_ASCII) + byteArrayOf(11, 12)

        val png = repo.importFromStream({ ByteArrayInputStream(pngBytes) }, "image/png").getOrThrow()
        now += 1_000L
        val jpg = repo.importFromStream({ ByteArrayInputStream(jpgBytes) }, "image/jpeg").getOrThrow()
        now += 1_000L
        val webp = repo.importFromStream({ ByteArrayInputStream(webpBytes) }, "image/webp").getOrThrow()
        now += 1_000L
        val heic = repo.importFromStream({ ByteArrayInputStream(heicBytes) }, "image/heic").getOrThrow()

        assertTrue(png.fileName.endsWith(".png"))
        assertTrue(jpg.fileName.endsWith(".jpg"))
        assertTrue(webp.fileName.endsWith(".webp"))
        assertTrue(heic.fileName.endsWith(".heic"))
        assertArrayEquals(pngBytes, png.file.readBytes())
        assertArrayEquals(jpgBytes, jpg.file.readBytes())
        assertArrayEquals(webpBytes, webp.file.readBytes())
        assertArrayEquals(heicBytes, heic.file.readBytes())

        val listed = repo.listWallpapers()
        assertEquals(listOf(heic.fileName, webp.fileName, jpg.fileName, png.fileName), listed.map { it.fileName })
    }

    @Test
    fun rejectsNonImageAndEmptyStreamsWithoutLeavingTempFiles() = runTest {
        val dir = tempFolder.newFolder("wallpapers_invalid")
        val repo = FileAppWallpaperRepository(dir)

        val invalid = repo.importFromStream({ ByteArrayInputStream("not an image".toByteArray()) }, "image/png")
        val empty = repo.importFromStream({ ByteArrayInputStream(ByteArray(0)) }, "image/jpeg")
        val missing = repo.importFromStream({ null }, "image/jpeg")

        assertTrue(invalid.isFailure)
        assertTrue(empty.isFailure)
        assertTrue(missing.isFailure)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun resolveAndDeleteGuardAgainstPathTraversal() = runTest {
        val dir = tempFolder.newFolder("wallpapers_delete")
        val repo = FileAppWallpaperRepository(dir)
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val imported = repo.importFromStream({ ByteArrayInputStream(pngBytes) }, "image/png").getOrThrow()

        assertNotNull(repo.resolveWallpaperFile(imported.fileName))
        assertNull(repo.resolveWallpaperFile("../secret.png"))
        assertNull(repo.resolveWallpaperFile("sub/secret.png"))
        assertNull(repo.resolveWallpaperFile("a\\b.png"))
        assertFalse(repo.deleteWallpaper("../secret.png"))

        assertTrue(repo.deleteWallpaper(imported.fileName))
        assertNull(repo.resolveWallpaperFile(imported.fileName))
        assertTrue(repo.listWallpapers().isEmpty())
    }
}
