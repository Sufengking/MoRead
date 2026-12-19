package com.moread.app.ui.reader.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.util.Formatters
import com.moread.app.ui.theme.ReaderColors

@Composable
fun ReaderTopBar(
    title: String,
    chapterTitle: String,
    colors: ReaderColors,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onAddBookmark: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface.copy(alpha = 0.96f),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = colors.text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = chapterTitle,
                    fontSize = 11.sp,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onSearch) {
                Icon(Icons.Rounded.Search, contentDescription = "书内搜索", tint = colors.text)
            }
            IconButton(onClick = onAddBookmark) {
                Icon(Icons.Rounded.BookmarkAdd, contentDescription = "添加书签", tint = colors.text)
            }
        }
    }
}

@Composable
fun ReaderBottomBar(
    chapterIndex: Int,
    totalUnits: Int,
    progressPercent: Float,
    supportsTts: Boolean,
    colors: ReaderColors,
    prevLabel: String = "上一章",
    nextLabel: String = "下一章",
    typographyLabel: String = "字体/主题",
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekPercent: (Float) -> Unit,
    onOpenToc: () -> Unit,
    onOpenTypography: () -> Unit,
    onToggleAutoTurn: () -> Unit,
    onOpenTts: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draggingValue by remember(progressPercent) { mutableFloatStateOf(progressPercent.coerceIn(0f, 1f)) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface.copy(alpha = 0.96f),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onPrevChapter, enabled = chapterIndex > 0) {
                    Text(prevLabel, fontSize = 12.sp, color = if (chapterIndex > 0) colors.text else colors.secondaryText.copy(alpha = 0.4f))
                }
                Slider(
                    value = draggingValue,
                    onValueChange = { draggingValue = it },
                    onValueChangeFinished = { onSeekPercent(draggingValue) },
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.secondaryText.copy(alpha = 0.25f)
                    )
                )
                TextButton(onClick = onNextChapter, enabled = chapterIndex < totalUnits - 1) {
                    Text(nextLabel, fontSize = 12.sp, color = if (chapterIndex < totalUnits - 1) colors.text else colors.secondaryText.copy(alpha = 0.4f))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${chapterIndex + 1} / $totalUnits · ${Formatters.formatPercent(draggingValue)}",
                    fontSize = 11.sp,
                    color = colors.secondaryText
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface.copy(alpha = 0.01f)),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ReaderActionItem(Icons.AutoMirrored.Rounded.FormatListBulleted, "目录/书签", colors, onOpenToc)
                ReaderActionItem(Icons.Rounded.TextFields, typographyLabel, colors, onOpenTypography)
                ReaderActionItem(Icons.Rounded.AutoMode, "自动翻页", colors, onToggleAutoTurn)
                ReaderActionItem(
                    icon = Icons.Rounded.Headphones,
                    label = if (supportsTts) "语音朗读" else "不支持朗读",
                    colors = colors,
                    enabled = supportsTts,
                    onClick = onOpenTts
                )
            }
        }
    }
}

@Composable
private fun ReaderActionItem(
    icon: ImageVector,
    label: String,
    colors: ReaderColors,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val tint = if (enabled) colors.text else colors.secondaryText.copy(alpha = 0.4f)
    Column(
        modifier = Modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
            Icon(icon, contentDescription = label, tint = tint)
        }
        Text(text = label, fontSize = 11.sp, color = tint)
        Spacer(Modifier.height(2.dp))
    }
}
