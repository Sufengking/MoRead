package com.moread.app.data.repository

import android.net.Uri
import com.moread.app.core.model.BookEntity
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.BookmarkEntity
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.ReadingProgress
import com.moread.app.data.db.BookDao
import com.moread.app.data.db.BookmarkDao
import com.moread.app.data.storage.BookFileStorage
import com.moread.app.parser.BookParseException
import com.moread.app.parser.BookParserFactory
import com.moread.app.parser.FormatMagicSniffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 书库仓库：统一管理导入、解析缓存、阅读进度持久化、书签与删除。
 */
class LibraryRepository(
    private val bookDao: BookDao,
    private val bookmarkDao: BookmarkDao,
    private val storage: BookFileStorage,
    val parserFactory: BookParserFactory
) {
    fun observeBooks(): Flow<List<BookEntity>> = bookDao.observeAll()

    fun observeBook(bookId: Long): Flow<BookEntity?> = bookDao.observeById(bookId)

    suspend fun getBook(bookId: Long): BookEntity? = withContext(Dispatchers.IO) {
        bookDao.getById(bookId)
    }

    fun observeBookmarks(bookId: Long): Flow<List<BookmarkEntity>> = bookmarkDao.observeForBook(bookId)

    /** 导入一本电子书到私有存储并写入书架数据库 */
    suspend fun importBook(uri: Uri, mimeTypeHint: String? = null): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val originalName = storage.queryDisplayName(uri)
                val localFile = storage.copyBookFromUri(uri, originalName)
                val format = FormatMagicSniffer.detectFormat(localFile, originalName)
                    ?: BookFormat.fromMimeType(mimeTypeHint)
                    ?: run {
                        localFile.delete()
                        throw BookParseException("暂不支持该文件格式：$originalName")
                    }

                val fallbackTitle = stripBookExtension(originalName)
                val parser = parserFactory.parserFor(format)
                val parsed = try {
                    parser.parseMetadata(localFile, fallbackTitle)
                } catch (e: Exception) {
                    localFile.delete()
                    throw e
                }

                val coverPath = parsed.coverBytes?.let { bytes ->
                    storage.saveCoverBytes(bytes, parsed.coverExtension)
                }

                val entity = BookEntity(
                    title = parsed.title.ifBlank { fallbackTitle },
                    author = parsed.author.ifBlank { "未知作者" },
                    description = parsed.description,
                    format = format.name,
                    filePath = localFile.absolutePath,
                    originalFileName = originalName,
                    fileSizeBytes = localFile.length(),
                    coverPath = coverPath,
                    addedAt = System.currentTimeMillis(),
                    totalUnits = maxOf(parsed.pageCount, parsed.chapters.size, 1)
                )
                val id = bookDao.insert(entity)
                entity.copy(id = id)
            }
        }

    /** 完整解析已导入书籍 */
    suspend fun loadParsedBook(book: BookEntity): Result<ParsedBook> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(book.filePath)
            if (!file.exists()) {
                throw BookParseException("本地书籍文件已丢失：${book.originalFileName}")
            }
            val parser = parserFactory.parserFor(book.bookFormat)
            parser.parse(file, book.title)
        }
    }

    /** 持久化阅读进度（退出、切后台、切章、停止滚动、改字号都会触发） */
    suspend fun saveProgress(bookId: Long, progress: ReadingProgress) = withContext(Dispatchers.IO) {
        bookDao.updateProgress(
            bookId = bookId,
            chapterIndex = progress.chapterIndex.coerceAtLeast(0),
            chapterTitle = progress.chapterTitle,
            charOffset = progress.charOffset.coerceAtLeast(0),
            scrollOffset = progress.scrollOffset.coerceAtLeast(0),
            totalUnits = progress.totalUnits.coerceAtLeast(1),
            progressPercent = progress.progressPercent.coerceIn(0f, 1f),
            ttsSentenceIndex = progress.ttsSentenceIndex.coerceAtLeast(0),
            lastReadAt = System.currentTimeMillis(),
            isFinished = progress.isFinished || progress.progressPercent >= 0.995f
        )
    }

    suspend fun saveTtsPosition(
        bookId: Long,
        chapterIndex: Int,
        sentenceIndex: Int,
        charOffset: Int
    ) = withContext(Dispatchers.IO) {
        bookDao.updateTtsPosition(
            bookId = bookId,
            chapterIndex = chapterIndex.coerceAtLeast(0),
            sentenceIndex = sentenceIndex.coerceAtLeast(0),
            charOffset = charOffset.coerceAtLeast(0),
            lastReadAt = System.currentTimeMillis()
        )
    }

    suspend fun addReadingDuration(bookId: Long, deltaSeconds: Long) = withContext(Dispatchers.IO) {
        if (deltaSeconds > 0) {
            bookDao.addReadingDuration(bookId, deltaSeconds)
        }
    }

    suspend fun addBookmark(
        bookId: Long,
        chapterIndex: Int,
        chapterTitle: String,
        charOffset: Int,
        progressPercent: Float,
        excerpt: String,
        note: String = ""
    ) = withContext(Dispatchers.IO) {
        bookmarkDao.insert(
            BookmarkEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                charOffset = charOffset,
                progressPercent = progressPercent.coerceIn(0f, 1f),
                excerpt = excerpt.take(180),
                note = note.trim()
            )
        )
    }

    suspend fun updateBookmarkNote(bookmarkId: Long, note: String) = withContext(Dispatchers.IO) {
        bookmarkDao.updateNote(bookmarkId, note.trim())
    }

    suspend fun deleteBookmark(bookmark: BookmarkEntity) = withContext(Dispatchers.IO) {
        bookmarkDao.delete(bookmark)
    }

    suspend fun updateBookMetadata(bookId: Long, title: String, author: String) = withContext(Dispatchers.IO) {
        bookDao.updateMetadata(
            bookId = bookId,
            title = title.trim().ifBlank { "未命名书籍" },
            author = author.trim().ifBlank { "未知作者" }
        )
    }

    suspend fun deleteBook(book: BookEntity, deleteLocalFile: Boolean = true) = withContext(Dispatchers.IO) {
        bookmarkDao.deleteAllForBook(book.id)
        bookDao.delete(book)
        if (deleteLocalFile) {
            storage.deleteFileQuietly(book.filePath)
            storage.deleteFileQuietly(book.coverPath)
        }
    }

    private fun stripBookExtension(name: String): String {
        val lower = name.lowercase()
        if (lower.endsWith(".fb2.zip")) return name.dropLast(8)
        return name.substringBeforeLast('.', missingDelimiterValue = name).ifBlank { name }
    }
}
