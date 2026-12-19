package com.moread.app.ui.bookshelf

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moread.app.core.model.BookEntity
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.BookshelfSort
import com.moread.app.core.model.ReaderSettings
import com.moread.app.data.prefs.ReaderPreferencesRepository
import com.moread.app.data.repository.LibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BookshelfUiState(
    val allBooks: List<BookEntity> = emptyList(),
    val visibleBooks: List<BookEntity> = emptyList(),
    val lastReadBook: BookEntity? = null,
    val searchQuery: String = "",
    val selectedFormat: BookFormat? = null,
    val availableFormats: List<BookFormat> = emptyList(),
    val sort: BookshelfSort = BookshelfSort.LAST_READ,
    val isGridMode: Boolean = true,
    val isImporting: Boolean = false,
    val importStatusText: String? = null,
    val message: String? = null
)

class BookshelfViewModel(
    private val repository: LibraryRepository,
    private val preferences: ReaderPreferencesRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFormat = MutableStateFlow<BookFormat?>(null)
    private val importState = MutableStateFlow(false to (null as String?))
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<BookshelfUiState> = combine(
        repository.observeBooks(),
        preferences.settingsFlow,
        searchQuery,
        selectedFormat,
        importState
    ) { books, settings: ReaderSettings, query, formatFilter, importing ->
        val trimmed = query.trim().lowercase()
        val filtered = books.filter { book ->
            val matchFormat = formatFilter == null || book.bookFormat == formatFilter
            val matchQuery = trimmed.isEmpty() ||
                book.title.lowercase().contains(trimmed) ||
                book.author.lowercase().contains(trimmed) ||
                book.originalFileName.lowercase().contains(trimmed)
            matchFormat && matchQuery
        }
        val sorted = when (settings.bookshelfSort) {
            BookshelfSort.LAST_READ -> filtered.sortedWith(
                compareByDescending<BookEntity> { it.lastReadAt > 0 }
                    .thenByDescending { it.lastReadAt }
                    .thenByDescending { it.addedAt }
            )
            BookshelfSort.RECENTLY_ADDED -> filtered.sortedByDescending { it.addedAt }
            BookshelfSort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            BookshelfSort.PROGRESS -> filtered.sortedByDescending { it.lastProgressPercent }
        }
        val lastRead = books.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt }
        val formats = books.map { it.bookFormat }.distinct().sortedBy { it.displayName }

        BookshelfUiState(
            allBooks = books,
            visibleBooks = sorted,
            lastReadBook = lastRead,
            searchQuery = query,
            selectedFormat = formatFilter,
            availableFormats = formats,
            sort = settings.bookshelfSort,
            isGridMode = settings.bookshelfGridMode,
            isImporting = importing.first,
            importStatusText = importing.second,
            message = message.value
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BookshelfUiState()
    )

    fun onSearchQueryChange(value: String) {
        searchQuery.value = value
    }

    fun onSelectFormat(format: BookFormat?) {
        selectedFormat.value = if (selectedFormat.value == format) null else format
    }

    fun toggleGridMode() {
        viewModelScope.launch {
            preferences.updateBookshelfGrid(!uiState.value.isGridMode)
        }
    }

    fun setSort(sort: BookshelfSort) {
        viewModelScope.launch {
            preferences.updateBookshelfSort(sort)
        }
    }

    fun importBooks(uris: List<Uri>, mimeTypeResolver: (Uri) -> String?) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            val errors = mutableListOf<String>()
            uris.forEachIndexed { idx, uri ->
                importState.value = true to "正在导入 ${idx + 1}/${uris.size}…"
                val result = repository.importBook(uri, mimeTypeResolver(uri))
                result.onSuccess {
                    successCount++
                }.onFailure { err ->
                    errors += err.message ?: "未知错误"
                }
            }
            importState.value = false to null
            message.value = when {
                errors.isEmpty() -> "成功导入 $successCount 本书籍"
                successCount == 0 -> "导入失败：${errors.first()}"
                else -> "已导入 $successCount 本，${errors.size} 本失败：${errors.first()}"
            }
        }
    }

    fun renameBook(bookId: Long, title: String, author: String) {
        viewModelScope.launch {
            repository.updateBookMetadata(bookId, title, author)
            message.value = "已更新书籍信息"
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            repository.deleteBook(book, deleteLocalFile = true)
            message.value = "已从书架移除《${book.title}》"
        }
    }

    fun consumeMessage() {
        message.update { null }
    }
}
