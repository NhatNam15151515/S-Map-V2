package com.smap.core.data.download

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class DownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class ChecksumMismatchException(
    val expected: String,
    val actual: String
) : IOException("SHA-256 mismatch: expected=$expected actual=$actual")

interface FileDownloader {
    suspend fun download(
        url: String,
        destination: File,
        expectedSha256: String? = null,
        onProgress: (DownloadProgress) -> Unit = {}
    ): File
}

/**
 * OkHttp resumable downloader supporting HTTP Range (206 Partial Content),
 * SHA-256 verification, and atomic `.part` -> final rename.
 */
class OkHttpResumableDownloader(
    private val client: OkHttpClient = OkHttpClient()
) : FileDownloader {
    override suspend fun download(
        url: String,
        destination: File,
        expectedSha256: String?,
        onProgress: (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val partFile = File(destination.parentFile, "${destination.name}$PART_SUFFIX")
        val existingBytes = if (partFile.exists()) partFile.length() else 0L

        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            reqBuilder.header(HEADER_RANGE, "bytes=$existingBytes-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val isPartial = resp.code == HTTP_PARTIAL_CONTENT
            if (!resp.isSuccessful && !isPartial) {
                throw IOException("Download failed with HTTP ${resp.code} for $url")
            }
            val body = resp.body ?: throw IOException("Empty response body for $url")
            val append = isPartial && existingBytes > 0L
            val startOffset = if (append) existingBytes else 0L
            val totalBytes = if (body.contentLength() > 0L) startOffset + body.contentLength() else -1L

            streamToFile(body.byteStream(), partFile, startOffset, totalBytes, onProgress)
        }

        verifyAndCommit(partFile, destination, expectedSha256)
        destination
    }

    private suspend fun streamToFile(
        input: java.io.InputStream,
        partFile: File,
        startOffset: Long,
        totalBytes: Long,
        onProgress: (DownloadProgress) -> Unit
    ) {
        var downloaded = startOffset
        FileOutputStream(partFile, startOffset > 0L).use { out ->
            val buf = ByteArray(BUFFER_SIZE_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
                downloaded += read
                onProgress(DownloadProgress(downloaded, totalBytes))
            }
            out.flush()
        }
    }

    private fun verifyAndCommit(partFile: File, destination: File, expectedSha256: String?) {
        if (!expectedSha256.isNullOrBlank()) {
            val actual = computeSha256Hex(partFile)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                partFile.delete()
                throw ChecksumMismatchException(expectedSha256, actual)
            }
        }
        if (destination.exists()) {
            destination.delete()
        }
        if (!partFile.renameTo(destination)) {
            throw IOException("Failed to atomically move ${partFile.name} to ${destination.name}")
        }
    }

    companion object {
        private const val PART_SUFFIX: String = ".part"
        private const val HEADER_RANGE: String = "Range"
        private const val HTTP_PARTIAL_CONTENT: Int = 206
        private const val BUFFER_SIZE_BYTES: Int = 64 * 1024

        fun computeSha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(BUFFER_SIZE_BYTES)
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

object AtomicZipExtractor {
    private const val TMP_SUFFIX: String = ".extract_tmp"
    private const val BUFFER_SIZE_BYTES: Int = 64 * 1024

    fun extract(zipFile: File, targetDir: File, requiredFiles: Set<String> = emptySet()) {
        val tmpDir = File(targetDir.parentFile, "${targetDir.name}$TMP_SUFFIX")
        if (tmpDir.exists()) tmpDir.deleteRecursively()
        tmpDir.mkdirs()

        try {
            unpack(zipFile, tmpDir)
            if (requiredFiles.any { !File(tmpDir, it).isFile || File(tmpDir, it).length() == 0L }) {
                throw IOException("Incomplete map archive")
            }
            replaceDirectory(tmpDir, targetDir)
        } finally {
            if (tmpDir.exists()) tmpDir.deleteRecursively()
        }
    }

    private fun unpack(zipFile: File, tmpDir: File) {
        val canonicalTmp = tmpDir.canonicalFile
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(tmpDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTmp.path + File.separator)) {
                    throw IOException("Blocked zip slip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    copyEntryToFile(zis, outFile)
                }
                zis.closeEntry()
            }
        }
    }

    private fun replaceDirectory(tmpDir: File, targetDir: File) {
        val backup = File(targetDir.parentFile, "${targetDir.name}.backup")
        if (targetDir.exists()) {
            if (backup.exists()) backup.deleteRecursively()
            if (!targetDir.renameTo(backup)) throw IOException("Failed to back up existing map")
        }
        if (!tmpDir.renameTo(targetDir)) {
            if (backup.exists()) backup.renameTo(targetDir)
            throw IOException("Failed to commit extracted directory ${targetDir.name}")
        }
        if (backup.exists()) backup.deleteRecursively()
    }

    private fun copyEntryToFile(zis: ZipInputStream, outFile: File) {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            val buf = ByteArray(BUFFER_SIZE_BYTES)
            while (true) {
                val n = zis.read(buf)
                if (n <= 0) break
                fos.write(buf, 0, n)
            }
        }
    }
}
