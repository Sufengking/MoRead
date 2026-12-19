package com.moread.app.data.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 书籍本地私有存储管理。
 * 通过 SAF 导入时将文件拷贝至应用私有目录，避免原文件移动或权限过期导致无法续读。
 */
class BookFileStorage(private val context: Context) {

    val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    val coversDir: File
        get() = File(context.filesDir, "covers").apply { if (!exists()) mkdirs() }

    val fontsDir: File
        get() = File(context.filesDir, "fonts").apply { if (!exists()) mkdirs() }

    val backupsDir: File
        get() = File(context.filesDir, "backups").apply { if (!exists()) mkdirs() }

    fun queryDisplayName(uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                        }
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "imported_${System.currentTimeMillis()}"
    }

    fun copyBookFromUri(uri: Uri, originalFileName: String): File {
        val safeName = sanitizeFileName(originalFileName)
        val uniqueName = "${UUID.randomUUID().toString().take(8)}_$safeName"
        val dest = File(booksDir, uniqueName)
        val input = context.contentResolver.openInputStream(uri)
            ?: error("无法读取所选文件，请确认文件管理器已授予读取权限")
        input.use { src ->
            FileOutputStream(dest).use { out ->
                src.copyTo(out, bufferSize = 64 * 1024)
            }
        }
        return dest
    }

    fun saveCoverBytes(bytes: ByteArray, extension: String = "jpg"): String? {
        if (bytes.isEmpty()) return null
        val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "jpg" }
        val file = File(coversDir, "${UUID.randomUUID()}.$safeExt")
        return runCatching {
            file.writeBytes(bytes)
            file.absolutePath
        }.getOrNull()
    }

    fun copyCustomFont(uri: Uri): File {
        val displayName = sanitizeFileName(queryDisplayName(uri))
        val dest = File(fontsDir, displayName)
        val input = context.contentResolver.openInputStream(uri)
            ?: error("无法读取字体文件")
        input.use { src ->
            FileOutputStream(dest).use { out ->
                src.copyTo(out)
            }
        }
        return dest
    }

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val f = File(path)
            if (f.exists()) f.delete()
        }
    }

    fun getCacheSizeBytes(): Long = directorySize(context.cacheDir)

    fun getLibrarySizeBytes(): Long = directorySize(booksDir) + directorySize(coversDir)

    fun clearCache(): Long {
        val before = getCacheSizeBytes()
        context.cacheDir.listFiles()?.forEach { deleteRecursive(it) }
        return before
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    private fun deleteRecursive(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursive(it) }
        }
        runCatching { file.delete() }
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
        return cleaned.ifBlank { "book_${System.currentTimeMillis()}" }
    }
}
