package com.smap.core.routing

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Atomic, zip-slip-safe extractor for GraphHopper `.ghz` graph archives.
 */
object GhzArchiveExtractor {
    private const val BUFFER_SIZE = 8192
    private const val PROPERTIES_FILE = "properties"
    private const val TEMP_SUFFIX = ".tmp"
    const val GHZ_EXTENSION: String = ".ghz"
    const val EXTRACTED_DIR_SUFFIX: String = "_graph"

    fun defaultExtractDirFor(archiveFile: File): File {
        val parent = archiveFile.parentFile ?: File(".")
        return File(parent, archiveFile.nameWithoutExtension + EXTRACTED_DIR_SUFFIX)
    }

    fun isExtractedGraphDirectory(dir: File): Boolean = dir.isDirectory && File(dir, PROPERTIES_FILE).isFile

    /**
     * Extracts [archiveFile] into [targetDir] atomically, skipping if [targetDir] already contains
     * an extracted GraphHopper graph and [overwrite] is false.
     */
    fun extractIfNeeded(archiveFile: File, targetDir: File, overwrite: Boolean = false): File {
        require(archiveFile.isFile) { "GraphHopper archive not found: ${archiveFile.absolutePath}" }
        if (!overwrite && isExtractedGraphDirectory(targetDir)) {
            return targetDir
        }

        val tempDir = File(targetDir.parentFile ?: File("."), targetDir.name + TEMP_SUFFIX)
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        var succeeded = false
        try {
            unzipWithSlipGuard(archiveFile, tempDir)
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!tempDir.renameTo(targetDir)) {
                tempDir.copyRecursively(targetDir, overwrite = true)
                tempDir.deleteRecursively()
            }
            succeeded = true
            return targetDir
        } finally {
            if (!succeeded) {
                tempDir.deleteRecursively()
            }
        }
    }

    private fun unzipWithSlipGuard(archiveFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath + File.separator
        val buffer = ByteArray(BUFFER_SIZE)
        ZipInputStream(FileInputStream(archiveFile)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                extractEntry(zis, entry, destDir, canonicalDest, buffer)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun extractEntry(
        zis: ZipInputStream,
        entry: ZipEntry,
        destDir: File,
        canonicalDest: String,
        buffer: ByteArray
    ) {
        val outFile = File(destDir, entry.name)
        val canonicalOut = outFile.canonicalPath
        if (!canonicalOut.startsWith(canonicalDest) && canonicalOut != destDir.canonicalPath) {
            throw SecurityException("Blocked zip-slip entry: ${entry.name}")
        }
        if (entry.isDirectory) {
            outFile.mkdirs()
        } else {
            outFile.parentFile?.mkdirs()
            writeStreamToFile(zis, outFile, buffer)
        }
    }

    private fun writeStreamToFile(zis: ZipInputStream, outFile: File, buffer: ByteArray) {
        FileOutputStream(outFile).use { fos ->
            var read = zis.read(buffer)
            while (read > 0) {
                fos.write(buffer, 0, read)
                read = zis.read(buffer)
            }
        }
    }
}
