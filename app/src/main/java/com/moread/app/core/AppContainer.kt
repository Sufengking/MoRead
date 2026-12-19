package com.moread.app.core

import android.content.Context
import com.moread.app.data.db.MoReadDatabase
import com.moread.app.data.prefs.ReaderPreferencesRepository
import com.moread.app.data.repository.LibraryRepository
import com.moread.app.data.storage.BackupManager
import com.moread.app.data.storage.BookFileStorage
import com.moread.app.parser.BookParserFactory
import com.moread.app.tts.TtsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 轻量手工依赖注入容器（零注解生成开销、启动快、结构透明）。
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MoReadDatabase = MoReadDatabase.getInstance(appContext)
    val storage: BookFileStorage = BookFileStorage(appContext)
    val parserFactory: BookParserFactory = BookParserFactory()
    val preferences: ReaderPreferencesRepository = ReaderPreferencesRepository(appContext)
    val libraryRepository: LibraryRepository = LibraryRepository(
        bookDao = database.bookDao(),
        bookmarkDao = database.bookmarkDao(),
        storage = storage,
        parserFactory = parserFactory
    )
    val backupManager: BackupManager = BackupManager(
        context = appContext,
        bookDao = database.bookDao(),
        bookmarkDao = database.bookmarkDao()
    )
    val ttsController: TtsController = TtsController(appContext).apply {
        // 全局持久化后台朗读进度，确保切后台或关闭界面后下次仍可续听
        onProgressCallback = { bookId, chapterIdx, sentenceIdx, charOffset ->
            appScope.launch {
                libraryRepository.saveTtsPosition(bookId, chapterIdx, sentenceIdx, charOffset)
            }
        }
        // 启动时同步用户已保存的音色、语速和音调
        appScope.launch {
            val prefs = preferences.settingsFlow.first()
            selectVoice(prefs.ttsVoiceName)
            setRate(prefs.ttsRate)
            setPitch(prefs.ttsPitch)
        }
    }
}
