package com.moread.app.data.storage

import android.content.Context
import android.net.Uri
import com.moread.app.core.model.BackupBookProgress
import com.moread.app.core.model.BackupBookmark
import com.moread.app.core.model.BackupPayload
import com.moread.app.core.model.BookmarkEntity
import com.moread.app.data.db.BookDao
import com.moread.app.data.db.BookmarkDao
import kotlinx.serialization.json.Json

/**
 * 纯离线本地 JSON 备份与恢复阅读进度/书签。
 * 无需账号、无需云端服务器，换手机时可手动导出并导入。
 */
class BackupManager(
    private val context: Context,
    private val bookDao: BookDao,
    private val bookmarkDao: BookmarkDao
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    suspend fun exportToUri(targetUri: Uri): Int {
        val books = bookDao.getAllOnce()
        val entries = books.map { book ->
            val bookmarks = bookmarkDao.getForBookOnce(book.id).map {
                BackupBookmark(
                    chapterIndex = it.chapterIndex,
                    chapterTitle = it.chapterTitle,
                    charOffset = it.charOffset,
                    progressPercent = it.progressPercent,
                    excerpt = it.excerpt,
                    note = it.note,
                    createdAt = it.createdAt
                )
            }
            BackupBookProgress(
                originalFileName = book.originalFileName,
                title = book.title,
                format = book.format,
                lastChapterIndex = book.lastChapterIndex,
                lastChapterTitle = book.lastChapterTitle,
                lastCharOffset = book.lastCharOffset,
                lastScrollOffset = book.lastScrollOffset,
                totalUnits = book.totalUnits,
                lastProgressPercent = book.lastProgressPercent,
                lastTtsSentenceIndex = book.lastTtsSentenceIndex,
                lastReadAt = book.lastReadAt,
                totalReadingSeconds = book.totalReadingSeconds,
                isFinished = book.isFinished,
                bookmarks = bookmarks
            )
        }
        val payload = BackupPayload(
            exportedAt = System.currentTimeMillis(),
            books = entries
        )
        val encoded = json.encodeToString(BackupPayload.serializer(), payload)
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            out.write(encoded.toByteArray(Charsets.UTF_8))
        } ?: error("无法写入目标备份文件")
        return entries.size
    }

    suspend fun importFromUri(sourceUri: Uri): Int {
        val raw = context.contentResolver.openInputStream(sourceUri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: error("无法读取所选备份文件")
        val payload = json.decodeFromString(BackupPayload.serializer(), raw)
        var restored = 0
        for (item in payload.books) {
            val local = bookDao.getByFileNameAndFormat(item.originalFileName, item.format) ?: continue
            bookDao.updateProgress(
                bookId = local.id,
                chapterIndex = item.lastChapterIndex,
                chapterTitle = item.lastChapterTitle,
                charOffset = item.lastCharOffset,
                scrollOffset = item.lastScrollOffset,
                totalUnits = item.totalUnits.coerceAtLeast(1),
                progressPercent = item.lastProgressPercent.coerceIn(0f, 1f),
                ttsSentenceIndex = item.lastTtsSentenceIndex,
                lastReadAt = maxOf(local.lastReadAt, item.lastReadAt),
                isFinished = item.isFinished
            )
            val existingMarks = bookmarkDao.getForBookOnce(local.id)
                .map { "${it.chapterIndex}:${it.charOffset}:${it.excerpt}" }
                .toSet()
            item.bookmarks.forEach { bm ->
                val key = "${bm.chapterIndex}:${bm.charOffset}:${bm.excerpt}"
                if (key !in existingMarks) {
                    bookmarkDao.insert(
                        BookmarkEntity(
                            bookId = local.id,
                            chapterIndex = bm.chapterIndex,
                            chapterTitle = bm.chapterTitle,
                            charOffset = bm.charOffset,
                            progressPercent = bm.progressPercent,
                            excerpt = bm.excerpt,
                            note = bm.note,
                            createdAt = bm.createdAt
                        )
                    )
                }
            }
            restored++
        }
        return restored
    }
}
