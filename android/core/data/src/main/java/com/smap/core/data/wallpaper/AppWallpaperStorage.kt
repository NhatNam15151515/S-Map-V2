package com.smap.core.data.wallpaper

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalWallpaper(
    val fileName: String,
    val file: File,
    val addedAtMs: Long,
    val sizeBytes: Long
)

interface AppWallpaperRepository {
    suspend fun listWallpapers(): List<LocalWallpaper>

    suspend fun importFromStream(
        openStream: () -> InputStream?,
        mimeType: String? = null
    ): Result<LocalWallpaper>

    suspend fun deleteWallpaper(fileName: String): Boolean

    fun resolveWallpaperFile(fileName: String?): File?
}

/**
 * Lossless local wallpaper storage: copies raw image bytes verbatim without re-encoding,
 * validating magic bytes so corrupt or non-image inputs are rejected cleanly.
 */
class FileAppWallpaperRepository(
    private val wallpapersDir: File,
    private val clockMs: () -> Long = System::currentTimeMillis
) : AppWallpaperRepository {
    override suspend fun listWallpapers(): List<LocalWallpaper> = withContext(Dispatchers.IO) {
        val entries = wallpapersDir.listFiles().orEmpty()
        entries.filter { file ->
            file.isFile &&
                !file.name.endsWith(TEMP_SUFFIX) &&
                file.extension.lowercase() in SUPPORTED_EXTENSIONS
        }.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .map { file ->
                LocalWallpaper(
                    fileName = file.name,
                    file = file,
                    addedAtMs = file.lastModified(),
                    sizeBytes = file.length()
                )
            }
    }

    override suspend fun importFromStream(
        openStream: () -> InputStream?,
        mimeType: String?
    ): Result<LocalWallpaper> = withContext(Dispatchers.IO) {
        runCatching {
            check(wallpapersDir.exists() || wallpapersDir.mkdirs()) {
                "Failed to create wallpapers directory"
            }
            val now = clockMs()
            val token = UUID.randomUUID().toString().replace("-", "").take(UUID_PREFIX_LENGTH)
            val tempFile = File(wallpapersDir, "wp_${now}_$token$TEMP_SUFFIX")
            try {
                val (byteCount, header) = copyAndCaptureHeader(openStream, tempFile)
                val ext = detectExtension(header, mimeType)
                    ?: throw IOException("Unsupported or invalid image header")
                val targetFile = File(wallpapersDir, "wp_${now}_$token.$ext")
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                targetFile.setLastModified(now)
                LocalWallpaper(
                    fileName = targetFile.name,
                    file = targetFile,
                    addedAtMs = now,
                    sizeBytes = byteCount
                )
            } catch (error: IOException) {
                tempFile.delete()
                throw error
            } catch (error: IllegalArgumentException) {
                tempFile.delete()
                throw error
            } catch (error: IllegalStateException) {
                tempFile.delete()
                throw error
            }
        }
    }

    override suspend fun deleteWallpaper(fileName: String): Boolean = withContext(Dispatchers.IO) {
        val file = resolveWallpaperFile(fileName) ?: return@withContext false
        file.delete()
    }

    override fun resolveWallpaperFile(fileName: String?): File? {
        val clean = fileName?.takeIf { it.isNotBlank() && isSafeFileName(it) } ?: return null
        return File(wallpapersDir, clean).takeIf { it.isFile }
    }

    companion object {
        const val WALLPAPERS_DIR_NAME: String = "wallpapers"
        const val MAX_WALLPAPER_BYTES: Long = 50L * 1024L * 1024L
        private const val TEMP_SUFFIX: String = ".tmp"
        private const val UUID_PREFIX_LENGTH: Int = 8
        private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "avif", "gif", "bmp")

        private fun isSafeFileName(name: String): Boolean = '/' !in name && '\\' !in name && ".." !in name
    }
}

private const val COPY_BUF_SIZE = 16 * 1024
private const val HEADER_SIZE = 16
private const val FTYP_OFFSET = 4
private const val BRAND_OFFSET = 8
private const val BRAND_END = 12
private const val WEBP_TAG_OFFSET = 8
private const val BYTE_PNG_0 = 0x89.toByte()
private const val BYTE_PNG_1 = 0x50.toByte()
private const val BYTE_PNG_2 = 0x4E.toByte()
private const val BYTE_PNG_3 = 0x47.toByte()
private const val BYTE_JPG_0 = 0xFF.toByte()
private const val BYTE_JPG_1 = 0xD8.toByte()
private const val BYTE_JPG_2 = 0xFF.toByte()
private const val BYTE_GIF_0 = 0x47.toByte()
private const val BYTE_GIF_1 = 0x49.toByte()
private const val BYTE_GIF_2 = 0x46.toByte()
private const val BYTE_BMP_0 = 0x42.toByte()
private const val BYTE_BMP_1 = 0x4D.toByte()
private const val BYTE_RIFF_0 = 0x52.toByte()
private const val BYTE_RIFF_1 = 0x49.toByte()
private const val BYTE_RIFF_2 = 0x46.toByte()
private const val BYTE_RIFF_3 = 0x46.toByte()
private const val BYTE_W = 0x57.toByte()
private const val BYTE_E = 0x45.toByte()
private const val BYTE_B = 0x42.toByte()
private const val BYTE_P = 0x50.toByte()
private const val BYTE_F = 0x66.toByte()
private const val BYTE_T = 0x74.toByte()
private const val BYTE_Y = 0x79.toByte()
private const val BYTE_P_LOWER = 0x70.toByte()
private const val IDX_2 = 2
private const val IDX_3 = 3
private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1")
private val AVIF_BRANDS = setOf("avif", "avis")

private fun copyAndCaptureHeader(openStream: () -> InputStream?, tempFile: File): Pair<Long, ByteArray> {
    val input = openStream() ?: throw IOException("Unable to open image stream")
    return input.use { stream ->
        tempFile.outputStream().use { out -> copyStreamWithHeader(stream, out) }
    }
}

private fun copyStreamWithHeader(stream: InputStream, out: java.io.OutputStream): Pair<Long, ByteArray> {
    val header = ByteArray(HEADER_SIZE)
    var headerLen = 0
    var totalBytes = 0L
    val buffer = ByteArray(COPY_BUF_SIZE)
    while (true) {
        val read = stream.read(buffer)
        if (read < 0) break
        totalBytes += read
        require(totalBytes <= FileAppWallpaperRepository.MAX_WALLPAPER_BYTES) {
            "Wallpaper exceeds maximum allowed size"
        }
        if (headerLen < HEADER_SIZE) {
            val toCopy = minOf(read, HEADER_SIZE - headerLen)
            System.arraycopy(buffer, 0, header, headerLen, toCopy)
            headerLen += toCopy
        }
        out.write(buffer, 0, read)
    }
    require(totalBytes > 0L && headerLen >= IDX_3) { "Image stream is empty" }
    return totalBytes to header.copyOf(headerLen)
}

private fun detectExtension(header: ByteArray, mimeType: String?): String? = when {
    isPng(header) -> "png"
    isJpeg(header) -> "jpg"
    isWebp(header) -> "webp"
    isGif(header) -> "gif"
    isBmp(header) -> "bmp"
    else -> detectIsoBmffOrMime(header, mimeType)
}

private fun isPng(h: ByteArray): Boolean = h.size >= FTYP_OFFSET &&
    h[0] == BYTE_PNG_0 &&
    h[1] == BYTE_PNG_1 &&
    h[IDX_2] == BYTE_PNG_2 &&
    h[IDX_3] == BYTE_PNG_3

private fun isJpeg(h: ByteArray): Boolean = h.size >= IDX_3 &&
    h[0] == BYTE_JPG_0 &&
    h[1] == BYTE_JPG_1 &&
    h[IDX_2] == BYTE_JPG_2

private fun isGif(h: ByteArray): Boolean = h.size >= IDX_3 &&
    h[0] == BYTE_GIF_0 &&
    h[1] == BYTE_GIF_1 &&
    h[IDX_2] == BYTE_GIF_2

private fun isBmp(h: ByteArray): Boolean = h.size >= IDX_2 &&
    h[0] == BYTE_BMP_0 &&
    h[1] == BYTE_BMP_1

private fun isWebp(h: ByteArray): Boolean = h.size >= BRAND_END &&
    h[0] == BYTE_RIFF_0 &&
    h[1] == BYTE_RIFF_1 &&
    h[IDX_2] == BYTE_RIFF_2 &&
    h[IDX_3] == BYTE_RIFF_3 &&
    h[WEBP_TAG_OFFSET] == BYTE_W &&
    h[WEBP_TAG_OFFSET + 1] == BYTE_E &&
    h[WEBP_TAG_OFFSET + IDX_2] == BYTE_B &&
    h[WEBP_TAG_OFFSET + IDX_3] == BYTE_P

private fun detectIsoBmffOrMime(h: ByteArray, mimeType: String?): String? {
    val isFtyp = h.size >= BRAND_END &&
        h[FTYP_OFFSET] == BYTE_F &&
        h[FTYP_OFFSET + 1] == BYTE_T &&
        h[FTYP_OFFSET + IDX_2] == BYTE_Y &&
        h[FTYP_OFFSET + IDX_3] == BYTE_P_LOWER
    if (!isFtyp) return null
    val brand = h.copyOfRange(BRAND_OFFSET, BRAND_END).toString(Charsets.US_ASCII).lowercase()
    return when {
        brand in AVIF_BRANDS || mimeType.equals("image/avif", ignoreCase = true) -> "avif"
        brand in HEIF_BRANDS || mimeType.equals("image/heic", ignoreCase = true) -> "heic"
        mimeType.equals("image/heif", ignoreCase = true) -> "heic"
        else -> null
    }
}
