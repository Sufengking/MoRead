package com.moread.app.core.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * 书架书籍实体，包含完整的阅读进度记忆字段。
 * 中途退出时通过多点持久化写入 lastChapterIndex / lastCharOffset / lastScrollOffset /
 * lastProgressPercent / lastTtsSentenceIndex / lastReadAt，下次打开精确恢复。
 */
@Serializable
@Entity(
    tableName = "books",
    indices = [Index(value = ["filePath"], unique = true), Index(value = ["lastReadAt"])]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val author: String = "未知作者",
    val description: String = "",
    val format: String, // BookFormat.name
    val filePath: String,
    val originalFileName: String,
    val fileSizeBytes: Long = 0L,
    val coverPath: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    // ---- 阅读进度记忆核心字段 ----
    val lastChapterIndex: Int = 0,
    val lastChapterTitle: String = "",
    /** 文本模式下当前章节内的字符偏移（切换字号/横竖屏后仍能精准回到上次那句话） */
    val lastCharOffset: Int = 0,
    /** 滚动模式或版式页内的像素/子位置微调偏移 */
    val lastScrollOffset: Int = 0,
    /** 章节总数或 PDF/漫画总页数 */
    val totalUnits: Int = 1,
    /** 全书综合进度 0.0f..1.0f */
    val lastProgressPercent: Float = 0f,
    /** 上次语音朗读停在的句子索引 */
    val lastTtsSentenceIndex: Int = 0,
    /** 累计阅读时长（秒） */
    val totalReadingSeconds: Long = 0L,
    val isFinished: Boolean = false
) {
    val bookFormat: BookFormat
        get() = runCatching { BookFormat.valueOf(format) }.getOrDefault(BookFormat.TXT)
}

/** 书签实体 */
@Serializable
@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["bookId"])]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int = 0,
    val progressPercent: Float = 0f,
    val excerpt: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** 目录项 */
data class TocItem(
    val title: String,
    val chapterIndex: Int,
    val level: Int = 0,
    val charOffset: Int = 0
)

/** 结构化正文块 */
sealed interface ContentBlock {
    val charStart: Int

    data class Heading(
        val text: String,
        val level: Int,
        override val charStart: Int
    ) : ContentBlock

    data class Paragraph(
        val text: String,
        override val charStart: Int,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isQuote: Boolean = false,
        val isCode: Boolean = false,
        val isCentered: Boolean = false
    ) : ContentBlock

    data class Divider(override val charStart: Int) : ContentBlock
}

/** 单个章节（或 PDF/DjVu 的单页文本层） */
data class BookChapter(
    val index: Int,
    val title: String,
    val blocks: List<ContentBlock>,
    val plainText: String
) {
    val charCount: Int get() = plainText.length
}

/** 解析完成的书籍统一模型 */
data class ParsedBook(
    val title: String,
    val author: String = "未知作者",
    val description: String = "",
    val coverBytes: ByteArray? = null,
    val coverExtension: String = "jpg",
    val chapters: List<BookChapter> = emptyList(),
    val toc: List<TocItem> = emptyList(),
    val pageCount: Int = 0,
    val comicEntries: List<String> = emptyList(),
    val noticeMessage: String? = null,
    val djVuImageOnly: Boolean = false
) {
    val totalChars: Long
        get() = chapters.sumOf { it.charCount.toLong() }
}

/** 书内全文搜索结果 */
data class SearchMatch(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String
)

/** 阅读进度快照 */
data class ReadingProgress(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val scrollOffset: Int,
    val totalUnits: Int,
    val progressPercent: Float,
    val ttsSentenceIndex: Int = 0,
    val isFinished: Boolean = false
)

/** 书架排序方式 */
enum class BookshelfSort(val label: String) {
    LAST_READ("最近阅读"),
    RECENTLY_ADDED("最近导入"),
    TITLE("书名排序"),
    PROGRESS("阅读进度")
}

/** 本地 JSON 备份结构 */
@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long,
    val books: List<BackupBookProgress>
)

@Serializable
data class BackupBookProgress(
    val originalFileName: String,
    val title: String,
    val format: String,
    val lastChapterIndex: Int,
    val lastChapterTitle: String,
    val lastCharOffset: Int,
    val lastScrollOffset: Int,
    val totalUnits: Int,
    val lastProgressPercent: Float,
    val lastTtsSentenceIndex: Int,
    val lastReadAt: Long,
    val totalReadingSeconds: Long,
    val isFinished: Boolean,
    val bookmarks: List<BackupBookmark>
)

@Serializable
data class BackupBookmark(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val progressPercent: Float,
    val excerpt: String,
    val note: String,
    val createdAt: Long
)
