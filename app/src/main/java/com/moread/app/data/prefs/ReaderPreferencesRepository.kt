package com.moread.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.moread.app.core.model.AutoTurnMode
import com.moread.app.core.model.BookshelfSort
import com.moread.app.core.model.ComicDirection
import com.moread.app.core.model.PdfOrientation
import com.moread.app.core.model.PdfViewMode
import com.moread.app.core.model.ReaderFontFamily
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.model.ReaderThemePreset
import com.moread.app.core.model.ReadingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(name = "moread_prefs")

class ReaderPreferencesRepository(private val context: Context) {

    private object Keys {
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_mult")
        val PARAGRAPH_SPACING = floatPreferencesKey("paragraph_spacing_dp")
        val H_MARGIN = floatPreferencesKey("h_margin_dp")
        val V_MARGIN = floatPreferencesKey("v_margin_dp")
        val FIRST_LINE_INDENT = booleanPreferencesKey("first_line_indent")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val CUSTOM_FONT_PATH = stringPreferencesKey("custom_font_path")
        val READING_MODE = stringPreferencesKey("reading_mode")
        val COMIC_DIRECTION = stringPreferencesKey("comic_direction")
        val PDF_VIEW_MODE = stringPreferencesKey("pdf_view_mode")
        val PDF_AUTO_CROP = booleanPreferencesKey("pdf_auto_crop")
        val PDF_MATCH_THEME_BG = booleanPreferencesKey("pdf_match_theme_bg")
        val PDF_ORIENTATION = stringPreferencesKey("pdf_orientation")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val VOLUME_KEY_PAGE_TURN = booleanPreferencesKey("volume_key_page_turn")
        val USE_SYSTEM_BRIGHTNESS = booleanPreferencesKey("use_system_brightness")
        val SCREEN_BRIGHTNESS = floatPreferencesKey("screen_brightness")
        val AUTO_TURN_MODE = stringPreferencesKey("auto_turn_mode")
        val AUTO_TURN_INTERVAL = intPreferencesKey("auto_turn_interval_sec")
        val AUTO_SCROLL_SPEED = floatPreferencesKey("auto_scroll_speed")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val BOOKSHELF_GRID = booleanPreferencesKey("bookshelf_grid")
        val BOOKSHELF_SORT = stringPreferencesKey("bookshelf_sort")
    }

    val settingsFlow: Flow<ReaderSettings> = context.readerDataStore.data.map { prefs ->
        ReaderSettings(
            fontSizeSp = (prefs[Keys.FONT_SIZE] ?: 19f)
                .coerceIn(ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE),
            lineHeightMultiplier = (prefs[Keys.LINE_HEIGHT] ?: 1.65f)
                .coerceIn(ReaderSettings.MIN_LINE_HEIGHT, ReaderSettings.MAX_LINE_HEIGHT),
            paragraphSpacingDp = (prefs[Keys.PARAGRAPH_SPACING] ?: 12f).coerceIn(0f, 32f),
            horizontalMarginDp = (prefs[Keys.H_MARGIN] ?: 20f).coerceIn(8f, 48f),
            verticalMarginDp = (prefs[Keys.V_MARGIN] ?: 28f).coerceIn(12f, 64f),
            firstLineIndent = prefs[Keys.FIRST_LINE_INDENT] ?: true,
            themePreset = enumOrDefault(prefs[Keys.THEME_PRESET], ReaderThemePreset.PAPER),
            fontFamily = enumOrDefault(prefs[Keys.FONT_FAMILY], ReaderFontFamily.SYSTEM),
            customFontPath = prefs[Keys.CUSTOM_FONT_PATH]?.takeIf { it.isNotBlank() },
            readingMode = enumOrDefault(prefs[Keys.READING_MODE], ReadingMode.PAGED),
            comicDirection = enumOrDefault(prefs[Keys.COMIC_DIRECTION], ComicDirection.LEFT_TO_RIGHT),
            pdfViewMode = enumOrDefault(prefs[Keys.PDF_VIEW_MODE], PdfViewMode.CONTINUOUS_SCROLL),
            pdfAutoCrop = prefs[Keys.PDF_AUTO_CROP] ?: true,
            pdfMatchThemeBg = prefs[Keys.PDF_MATCH_THEME_BG] ?: true,
            pdfOrientation = enumOrDefault(prefs[Keys.PDF_ORIENTATION], PdfOrientation.AUTO),
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            volumeKeyPageTurn = prefs[Keys.VOLUME_KEY_PAGE_TURN] ?: true,
            useSystemBrightness = prefs[Keys.USE_SYSTEM_BRIGHTNESS] ?: true,
            screenBrightness = (prefs[Keys.SCREEN_BRIGHTNESS] ?: 0.5f).coerceIn(0.05f, 1.0f),
            autoTurnMode = enumOrDefault(prefs[Keys.AUTO_TURN_MODE], AutoTurnMode.TIMED_PAGE),
            autoTurnIntervalSec = (prefs[Keys.AUTO_TURN_INTERVAL] ?: 10)
                .coerceIn(ReaderSettings.MIN_AUTO_TURN_SEC, ReaderSettings.MAX_AUTO_TURN_SEC),
            autoScrollSpeedPxPerSec = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 55f)
                .coerceIn(ReaderSettings.MIN_SCROLL_SPEED, ReaderSettings.MAX_SCROLL_SPEED),
            ttsVoiceName = prefs[Keys.TTS_VOICE_NAME]?.takeIf { it.isNotBlank() },
            ttsRate = (prefs[Keys.TTS_RATE] ?: 1.0f)
                .coerceIn(ReaderSettings.MIN_TTS_RATE, ReaderSettings.MAX_TTS_RATE),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f)
                .coerceIn(ReaderSettings.MIN_TTS_PITCH, ReaderSettings.MAX_TTS_PITCH),
            bookshelfGridMode = prefs[Keys.BOOKSHELF_GRID] ?: true,
            bookshelfSort = enumOrDefault(prefs[Keys.BOOKSHELF_SORT], BookshelfSort.LAST_READ)
        )
    }

    suspend fun updateFontSize(value: Float) {
        context.readerDataStore.edit {
            it[Keys.FONT_SIZE] = value.coerceIn(ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE)
        }
    }

    suspend fun updateLineHeight(value: Float) {
        context.readerDataStore.edit {
            it[Keys.LINE_HEIGHT] = value.coerceIn(ReaderSettings.MIN_LINE_HEIGHT, ReaderSettings.MAX_LINE_HEIGHT)
        }
    }

    suspend fun updateParagraphSpacing(value: Float) {
        context.readerDataStore.edit { it[Keys.PARAGRAPH_SPACING] = value.coerceIn(0f, 32f) }
    }

    suspend fun updateHorizontalMargin(value: Float) {
        context.readerDataStore.edit { it[Keys.H_MARGIN] = value.coerceIn(8f, 48f) }
    }

    suspend fun updateFirstLineIndent(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.FIRST_LINE_INDENT] = enabled }
    }

    suspend fun updateTheme(preset: ReaderThemePreset) {
        context.readerDataStore.edit { it[Keys.THEME_PRESET] = preset.name }
    }

    suspend fun updateFontFamily(family: ReaderFontFamily, customPath: String? = null) {
        context.readerDataStore.edit {
            it[Keys.FONT_FAMILY] = family.name
            if (customPath != null) it[Keys.CUSTOM_FONT_PATH] = customPath
        }
    }

    suspend fun updateReadingMode(mode: ReadingMode) {
        context.readerDataStore.edit { it[Keys.READING_MODE] = mode.name }
    }

    suspend fun updateComicDirection(direction: ComicDirection) {
        context.readerDataStore.edit { it[Keys.COMIC_DIRECTION] = direction.name }
    }

    suspend fun updatePdfViewMode(mode: PdfViewMode) {
        context.readerDataStore.edit { it[Keys.PDF_VIEW_MODE] = mode.name }
    }

    suspend fun updatePdfAutoCrop(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.PDF_AUTO_CROP] = enabled }
    }

    suspend fun updatePdfMatchThemeBg(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.PDF_MATCH_THEME_BG] = enabled }
    }

    suspend fun updatePdfOrientation(orientation: PdfOrientation) {
        context.readerDataStore.edit { it[Keys.PDF_ORIENTATION] = orientation.name }
    }

    suspend fun updateKeepScreenOn(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun updateVolumeKeyPageTurn(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.VOLUME_KEY_PAGE_TURN] = enabled }
    }

    suspend fun updateBrightness(useSystem: Boolean, brightness: Float) {
        context.readerDataStore.edit {
            it[Keys.USE_SYSTEM_BRIGHTNESS] = useSystem
            it[Keys.SCREEN_BRIGHTNESS] = brightness.coerceIn(0.05f, 1.0f)
        }
    }

    suspend fun updateAutoTurnConfig(mode: AutoTurnMode, intervalSec: Int, scrollSpeed: Float) {
        context.readerDataStore.edit {
            it[Keys.AUTO_TURN_MODE] = mode.name
            it[Keys.AUTO_TURN_INTERVAL] = intervalSec.coerceIn(
                ReaderSettings.MIN_AUTO_TURN_SEC,
                ReaderSettings.MAX_AUTO_TURN_SEC
            )
            it[Keys.AUTO_SCROLL_SPEED] = scrollSpeed.coerceIn(
                ReaderSettings.MIN_SCROLL_SPEED,
                ReaderSettings.MAX_SCROLL_SPEED
            )
        }
    }

    suspend fun updateTtsVoice(voiceName: String?) {
        context.readerDataStore.edit {
            if (voiceName.isNullOrBlank()) it.remove(Keys.TTS_VOICE_NAME)
            else it[Keys.TTS_VOICE_NAME] = voiceName
        }
    }

    suspend fun updateTtsRate(rate: Float) {
        context.readerDataStore.edit {
            it[Keys.TTS_RATE] = rate.coerceIn(ReaderSettings.MIN_TTS_RATE, ReaderSettings.MAX_TTS_RATE)
        }
    }

    suspend fun updateTtsPitch(pitch: Float) {
        context.readerDataStore.edit {
            it[Keys.TTS_PITCH] = pitch.coerceIn(ReaderSettings.MIN_TTS_PITCH, ReaderSettings.MAX_TTS_PITCH)
        }
    }

    suspend fun updateBookshelfGrid(isGrid: Boolean) {
        context.readerDataStore.edit { it[Keys.BOOKSHELF_GRID] = isGrid }
    }

    suspend fun updateBookshelfSort(sort: BookshelfSort) {
        context.readerDataStore.edit { it[Keys.BOOKSHELF_SORT] = sort.name }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}
