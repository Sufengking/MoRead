package com.moread.app.ui.reader.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.ComicDirection
import com.moread.app.core.model.PdfOrientation
import com.moread.app.core.model.PdfViewMode
import com.moread.app.core.model.ReaderFontFamily
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.model.ReaderThemePreset
import com.moread.app.core.model.ReadingMode
import com.moread.app.core.model.RenderKind
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TypographySheet(
    settings: ReaderSettings,
    renderKind: RenderKind,
    onDismiss: () -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onStepFontSize: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onParagraphSpacingChange: (Float) -> Unit,
    onMarginChange: (Float) -> Unit,
    onFirstLineIndentChange: (Boolean) -> Unit,
    onThemeChange: (ReaderThemePreset) -> Unit,
    onFontFamilyChange: (ReaderFontFamily) -> Unit,
    onImportCustomFont: () -> Unit,
    onReadingModeChange: (ReadingMode) -> Unit,
    onComicDirectionChange: (ComicDirection) -> Unit,
    onPdfViewModeChange: (PdfViewMode) -> Unit,
    onPdfAutoCropChange: (Boolean) -> Unit,
    onPdfMatchThemeBgChange: (Boolean) -> Unit,
    onPdfOrientationChange: (PdfOrientation) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onBrightnessChange: (Boolean, Float) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("阅读排版与主题", fontSize = 18.sp, fontWeight = FontWeight.Bold)

            // 亮度
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("屏幕亮度", fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("跟随系统", fontSize = 12.sp)
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = settings.useSystemBrightness,
                            onCheckedChange = { onBrightnessChange(it, settings.screenBrightness) }
                        )
                    }
                }
                if (!settings.useSystemBrightness) {
                    Slider(
                        value = settings.screenBrightness,
                        onValueChange = { onBrightnessChange(false, it) },
                        valueRange = 0.05f..1.0f
                    )
                }
            }

            // 主题色
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("背景主题", fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ReaderThemePreset.entries.forEach { preset ->
                        val selected = preset == settings.themePreset
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.backgroundHex))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) Color(preset.accentHex) else Color.Gray.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { onThemeChange(preset) }
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = preset.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            if (renderKind == RenderKind.PDF) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PDF 显示模式", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfViewMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.pdfViewMode == mode,
                                onClick = { onPdfViewModeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        text = "连续滚动模式保持原始横纵比例并铺满全屏，配合裁白边可显著放大教材/公式文字。",
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("智能自动裁白边", fontWeight = FontWeight.Medium)
                        Text("去除页面四周空白边距，保持横纵比例不变形", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(checked = settings.pdfAutoCrop, onCheckedChange = onPdfAutoCropChange)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("背景融合 / 夜间反色", fontWeight = FontWeight.Medium)
                        Text("浅色主题融合纸色，深色主题自动柔和反色", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(checked = settings.pdfMatchThemeBg, onCheckedChange = onPdfMatchThemeBgChange)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("屏幕方向", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfOrientation.entries.forEach { opt ->
                            FilterChip(
                                selected = settings.pdfOrientation == opt,
                                onClick = { onPdfOrientationChange(opt) },
                                label = { Text(opt.label) }
                            )
                        }
                    }
                }
            }

            if (renderKind == RenderKind.COMIC) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("漫画阅读方向", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComicDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = settings.comicDirection == dir,
                                onClick = { onComicDirectionChange(dir) },
                                label = { Text(dir.label) }
                            )
                        }
                    }
                }
            }

            if (renderKind == RenderKind.TEXT || renderKind == RenderKind.DJVU) {
                // 翻页方式
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("翻页方式", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReadingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.readingMode == mode,
                                onClick = { onReadingModeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }

                // 字体大小（核心要求：快捷 A-/A+ + 平滑滑块）
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("字号大小", fontWeight = FontWeight.Medium)
                        Text("${settings.fontSizeSp.toInt()} sp", fontSize = 13.sp)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { onStepFontSize(-1f) }) { Text("A-") }
                        Slider(
                            value = settings.fontSizeSp,
                            onValueChange = onFontSizeChange,
                            valueRange = ReaderSettings.MIN_FONT_SIZE..ReaderSettings.MAX_FONT_SIZE,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        )
                        OutlinedButton(onClick = { onStepFontSize(1f) }) { Text("A+") }
                    }
                }

                // 字体选择 + 导入自定义 TTF/OTF
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("字体", fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            ReaderFontFamily.SYSTEM,
                            ReaderFontFamily.SERIF,
                            ReaderFontFamily.SANS_SERIF,
                            ReaderFontFamily.MONOSPACE
                        ).forEach { family ->
                            FilterChip(
                                selected = settings.fontFamily == family,
                                onClick = { onFontFamilyChange(family) },
                                label = { Text(family.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onImportCustomFont,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            if (settings.customFontPath != null) "更换自定义字体 (.ttf/.otf)"
                            else "导入自定义字体 (.ttf/.otf)"
                        )
                    }
                }

                // 行高 / 段间距 / 页边距
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("行间距", fontWeight = FontWeight.Medium)
                        Text(String.format(Locale.getDefault(), "%.2f 倍", settings.lineHeightMultiplier), fontSize = 13.sp)
                    }
                    Slider(
                        value = settings.lineHeightMultiplier,
                        onValueChange = onLineHeightChange,
                        valueRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT
                    )
                }

                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("段间距", fontWeight = FontWeight.Medium)
                        Text("${settings.paragraphSpacingDp.toInt()} dp", fontSize = 13.sp)
                    }
                    Slider(
                        value = settings.paragraphSpacingDp,
                        onValueChange = onParagraphSpacingChange,
                        valueRange = 0f..28f
                    )
                }

                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("左右页边距", fontWeight = FontWeight.Medium)
                        Text("${settings.horizontalMarginDp.toInt()} dp", fontSize = 13.sp)
                    }
                    Slider(
                        value = settings.horizontalMarginDp,
                        onValueChange = onMarginChange,
                        valueRange = 10f..44f
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("段首缩进两个字符", fontWeight = FontWeight.Medium)
                    Switch(checked = settings.firstLineIndent, onCheckedChange = onFirstLineIndentChange)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("阅读时保持屏幕常亮", fontWeight = FontWeight.Medium)
                Switch(checked = settings.keepScreenOn, onCheckedChange = onKeepScreenOnChange)
            }
        }
    }
}
