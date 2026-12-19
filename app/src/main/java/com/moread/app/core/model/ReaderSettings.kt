package com.moread.app.core.model

/** 阅读主题预设 */
enum class ReaderThemePreset(
    val label: String,
    val backgroundHex: Long,
    val surfaceHex: Long,
    val textHex: Long,
    val secondaryTextHex: Long,
    val accentHex: Long,
    val isDark: Boolean
) {
    PAPER(
        label = "宣纸",
        backgroundHex = 0xFFF5EFE0,
        surfaceHex = 0xFFECE3CF,
        textHex = 0xFF2B2620,
        secondaryTextHex = 0xFF6B6256,
        accentHex = 0xFF9C5230,
        isDark = false
    ),
    DAY(
        label = "素白",
        backgroundHex = 0xFFFCFCFA,
        surfaceHex = 0xFFF1F1EE,
        textHex = 0xFF1F2328,
        secondaryTextHex = 0xFF5D6670,
        accentHex = 0xFF1F5F5B,
        isDark = false
    ),
    EYE_GREEN(
        label = "豆绿",
        backgroundHex = 0xFFDCE8D5,
        surfaceHex = 0xFFCDDCC4,
        textHex = 0xFF1E2D1D,
        secondaryTextHex = 0xFF4F624D,
        accentHex = 0xFF2D6A4F,
        isDark = false
    ),
    DIM(
        label = "柔灰",
        backgroundHex = 0xFF2B2D30,
        surfaceHex = 0xFF35383D,
        textHex = 0xFFD6D8DC,
        secondaryTextHex = 0xFF9AA0A8,
        accentHex = 0xFFE09165,
        isDark = true
    ),
    NIGHT(
        label = "暗夜",
        backgroundHex = 0xFF0E1012,
        surfaceHex = 0xFF191C20,
        textHex = 0xFFCBCED4,
        secondaryTextHex = 0xFF838993,
        accentHex = 0xFF7FB3A8,
        isDark = true
    )
}

/** 翻页与浏览模式 */
enum class ReadingMode(val label: String) {
    PAGED("左右翻页"),
    SCROLL("上下滚动")
}

/** PDF 排版展示模式 */
enum class PdfViewMode(val label: String) {
    CONTINUOUS_SCROLL("连续滚动铺满"),
    SINGLE_PAGE("单页翻页")
}

/** PDF 阅读方向 */
enum class PdfOrientation(val label: String) {
    AUTO("跟随系统"),
    PORTRAIT("竖屏"),
    LANDSCAPE("横屏")
}

/** 漫画阅读方向 */
enum class ComicDirection(val label: String) {
    LEFT_TO_RIGHT("从左到右"),
    RIGHT_TO_LEFT("从右到左"),
    VERTICAL("条漫滚动")
}

/** 自动翻页模式 */
enum class AutoTurnMode(val label: String) {
    TIMED_PAGE("定时翻页"),
    SMOOTH_SCROLL("平滑滚屏")
}

/** 字体族选择 */
enum class ReaderFontFamily(val label: String) {
    SYSTEM("系统默认"),
    SERIF("宋体/衬线"),
    SANS_SERIF("无衬线"),
    MONOSPACE("等宽"),
    CUSTOM("自定义字体")
}

/** 语音朗读定时关闭 */
enum class SleepTimerOption(val label: String, val minutes: Int?) {
    OFF("不开启", null),
    MIN_15("15 分钟", 15),
    MIN_30("30 分钟", 30),
    MIN_45("45 分钟", 45),
    MIN_60("60 分钟", 60),
    END_OF_CHAPTER("本章结束", -1)
}

/** 全局阅读设置（持久化于 DataStore，无网络、无账号） */
data class ReaderSettings(
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.65f,
    val paragraphSpacingDp: Float = 12f,
    val horizontalMarginDp: Float = 20f,
    val verticalMarginDp: Float = 28f,
    val firstLineIndent: Boolean = true,
    val themePreset: ReaderThemePreset = ReaderThemePreset.PAPER,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.SYSTEM,
    val customFontPath: String? = null,
    val readingMode: ReadingMode = ReadingMode.PAGED,
    val comicDirection: ComicDirection = ComicDirection.LEFT_TO_RIGHT,
    // PDF 专属增强设置（默认连续滚动铺满 + 自动裁白边 + 主题纸色融合）
    val pdfViewMode: PdfViewMode = PdfViewMode.CONTINUOUS_SCROLL,
    val pdfAutoCrop: Boolean = true,
    val pdfMatchThemeBg: Boolean = true,
    val pdfOrientation: PdfOrientation = PdfOrientation.AUTO,
    val keepScreenOn: Boolean = true,
    val volumeKeyPageTurn: Boolean = true,
    val useSystemBrightness: Boolean = true,
    val screenBrightness: Float = 0.5f,
    // 自动翻页配置
    val autoTurnMode: AutoTurnMode = AutoTurnMode.TIMED_PAGE,
    val autoTurnIntervalSec: Int = 10,
    val autoScrollSpeedPxPerSec: Float = 55f,
    // 语音朗读配置
    val ttsVoiceName: String? = null,
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    // 书架展示偏好
    val bookshelfGridMode: Boolean = true,
    val bookshelfSort: BookshelfSort = BookshelfSort.LAST_READ
) {
    companion object {
        const val MIN_FONT_SIZE = 12f
        const val MAX_FONT_SIZE = 36f
        const val MIN_LINE_HEIGHT = 1.2f
        const val MAX_LINE_HEIGHT = 2.4f
        const val MIN_AUTO_TURN_SEC = 2
        const val MAX_AUTO_TURN_SEC = 60
        const val MIN_SCROLL_SPEED = 15f
        const val MAX_SCROLL_SPEED = 220f
        const val MIN_TTS_RATE = 0.5f
        const val MAX_TTS_RATE = 3.0f
        const val MIN_TTS_PITCH = 0.5f
        const val MAX_TTS_PITCH = 2.0f
    }
}
