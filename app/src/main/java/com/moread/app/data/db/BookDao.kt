package com.moread.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.moread.app.core.model.BookEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY CASE WHEN lastReadAt > 0 THEN 0 ELSE 1 END, lastReadAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllOnce(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE filePath = :filePath LIMIT 1")
    suspend fun getByPath(filePath: String): BookEntity?

    @Query("SELECT * FROM books WHERE originalFileName = :fileName AND format = :format LIMIT 1")
    suspend fun getByFileNameAndFormat(fileName: String, format: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Delete
    suspend fun delete(book: BookEntity)

    /** 原子更新阅读进度记忆（避免并发覆盖标题/封面等字段） */
    @Query(
        """
        UPDATE books SET
            lastChapterIndex = :chapterIndex,
            lastChapterTitle = :chapterTitle,
            lastCharOffset = :charOffset,
            lastScrollOffset = :scrollOffset,
            totalUnits = :totalUnits,
            lastProgressPercent = :progressPercent,
            lastTtsSentenceIndex = :ttsSentenceIndex,
            lastReadAt = :lastReadAt,
            isFinished = :isFinished
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: Long,
        chapterIndex: Int,
        chapterTitle: String,
        charOffset: Int,
        scrollOffset: Int,
        totalUnits: Int,
        progressPercent: Float,
        ttsSentenceIndex: Int,
        lastReadAt: Long,
        isFinished: Boolean
    )

    @Query("UPDATE books SET totalReadingSeconds = totalReadingSeconds + :deltaSeconds WHERE id = :bookId")
    suspend fun addReadingDuration(bookId: Long, deltaSeconds: Long)

    @Query("UPDATE books SET lastTtsSentenceIndex = :sentenceIndex, lastChapterIndex = :chapterIndex, lastCharOffset = :charOffset, lastReadAt = :lastReadAt WHERE id = :bookId")
    suspend fun updateTtsPosition(
        bookId: Long,
        chapterIndex: Int,
        sentenceIndex: Int,
        charOffset: Int,
        lastReadAt: Long
    )

    @Query("UPDATE books SET title = :title, author = :author WHERE id = :bookId")
    suspend fun updateMetadata(bookId: Long, title: String, author: String)
}
