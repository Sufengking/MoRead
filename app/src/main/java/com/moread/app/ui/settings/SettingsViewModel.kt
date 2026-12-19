package com.moread.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.model.ReaderThemePreset
import com.moread.app.core.model.ReadingMode
import com.moread.app.data.prefs.ReaderPreferencesRepository
import com.moread.app.data.storage.BackupManager
import com.moread.app.data.storage.BookFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsInfoState(
    val cacheSizeBytes: Long = 0L,
    val librarySizeBytes: Long = 0L,
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val preferences: ReaderPreferencesRepository,
    private val storage: BookFileStorage,
    private val backupManager: BackupManager
) : ViewModel() {

    val settings: StateFlow<ReaderSettings> = preferences.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ReaderSettings()
    )

    private val _info = MutableStateFlow(SettingsInfoState())
    val info: StateFlow<SettingsInfoState> = _info.asStateFlow()

    init {
        refreshStorageInfo()
    }

    fun refreshStorageInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val cache = storage.getCacheSizeBytes()
            val lib = storage.getLibrarySizeBytes()
            _info.update { it.copy(cacheSizeBytes = cache, librarySizeBytes = lib) }
        }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = storage.clearCache()
            val lib = storage.getLibrarySizeBytes()
            _info.update {
                it.copy(
                    cacheSizeBytes = 0L,
                    librarySizeBytes = lib,
                    statusMessage = "已清理缓存 ${com.moread.app.core.util.Formatters.formatFileSize(freed)}"
                )
            }
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { backupManager.exportToUri(uri) }
            }.onSuccess { count ->
                _info.update { it.copy(statusMessage = "已离线导出 $count 本书籍的阅读进度与书签") }
            }.onFailure { err ->
                _info.update { it.copy(statusMessage = "导出失败：${err.message ?: "未知错误"}") }
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { backupManager.importFromUri(uri) }
            }.onSuccess { count ->
                _info.update { it.copy(statusMessage = "已恢复 $count 本书籍的阅读进度与书签") }
            }.onFailure { err ->
                _info.update { it.copy(statusMessage = "恢复失败：${err.message ?: "文件格式无效"}") }
            }
        }
    }

    fun setTheme(preset: ReaderThemePreset) = viewModelScope.launch { preferences.updateTheme(preset) }
    fun setReadingMode(mode: ReadingMode) = viewModelScope.launch { preferences.updateReadingMode(mode) }
    fun setFontSize(size: Float) = viewModelScope.launch { preferences.updateFontSize(size) }
    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { preferences.updateKeepScreenOn(enabled) }
    fun setVolumeKeyPageTurn(enabled: Boolean) = viewModelScope.launch { preferences.updateVolumeKeyPageTurn(enabled) }

    fun consumeMessage() {
        _info.update { it.copy(statusMessage = null) }
    }
}
