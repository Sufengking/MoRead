package com.moread.app.ui.reader.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.AutoTurnMode
import com.moread.app.core.model.ReaderSettings
import com.moread.app.ui.theme.ReaderColors

@Composable
fun AutoTurnTopIndicator(
    ratio: Float,
    colors: ReaderColors,
    modifier: Modifier = Modifier
) {
    LinearProgressIndicator(
        progress = { ratio.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth(),
        color = colors.accent,
        trackColor = colors.secondaryText.copy(alpha = 0.15f)
    )
}

@Composable
fun AutoTurnControlBar(
    isRunning: Boolean,
    settings: ReaderSettings,
    colors: ReaderColors,
    onToggleRunning: () -> Unit,
    onClose: () -> Unit,
    onConfigChange: (AutoTurnMode, Int, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface.copy(alpha = 0.96f),
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isRunning) "自动翻页运行中" else "自动翻页（已暂停）",
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleRunning) {
                        Icon(
                            if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isRunning) "暂停" else "开始",
                            tint = colors.accent
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.text)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AutoTurnMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.autoTurnMode == mode,
                        onClick = {
                            onConfigChange(mode, settings.autoTurnIntervalSec, settings.autoScrollSpeedPxPerSec)
                        },
                        label = { Text(mode.label, fontSize = 12.sp) }
                    )
                }
            }

            if (settings.autoTurnMode == AutoTurnMode.TIMED_PAGE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("翻页间隔", fontSize = 12.sp, color = colors.secondaryText)
                    Text("${settings.autoTurnIntervalSec} 秒/页", fontSize = 12.sp, color = colors.text)
                }
                Slider(
                    value = settings.autoTurnIntervalSec.toFloat(),
                    onValueChange = {
                        onConfigChange(settings.autoTurnMode, it.toInt(), settings.autoScrollSpeedPxPerSec)
                    },
                    valueRange = ReaderSettings.MIN_AUTO_TURN_SEC.toFloat()..ReaderSettings.MAX_AUTO_TURN_SEC.toFloat()
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("滚动速度", fontSize = 12.sp, color = colors.secondaryText)
                    Text("${settings.autoScrollSpeedPxPerSec.toInt()} px/s", fontSize = 12.sp, color = colors.text)
                }
                Slider(
                    value = settings.autoScrollSpeedPxPerSec,
                    onValueChange = {
                        onConfigChange(settings.autoTurnMode, settings.autoTurnIntervalSec, it)
                    },
                    valueRange = ReaderSettings.MIN_SCROLL_SPEED..ReaderSettings.MAX_SCROLL_SPEED
                )
            }
        }
    }
}
