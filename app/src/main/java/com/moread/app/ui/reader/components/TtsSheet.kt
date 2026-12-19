package com.moread.app.ui.reader.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.model.SleepTimerOption
import com.moread.app.tts.TtsPlaybackState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsControlSheet(
    ttsState: TtsPlaybackState,
    onDismiss: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onStop: () -> Unit,
    onSelectVoice: (String?) -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepTimerSelect: (SleepTimerOption) -> Unit,
    onPreviewVoice: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("语音读书（离线 TTS）", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (ttsState.isActive) {
                            "第 ${ttsState.sentenceIndex + 1}/${ttsState.totalSentences} 句 · 后台息屏可持续听书"
                        } else {
                            "选择系统语音包，无需联网/登录"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenSystemTtsSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "系统语音设置")
                }
            }

            ttsState.statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                }
            }

            if (ttsState.currentSentenceText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = ttsState.currentSentenceText,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // 播放控制
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevSentence) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一句")
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onPlayPause)
                ) {
                    Icon(
                        if (ttsState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (ttsState.isPlaying) "暂停" else "开始朗读",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
                IconButton(onClick = onNextSentence) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "下一句")
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Rounded.Stop, contentDescription = "停止")
                }
            }

            // 语速与音调
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("语速", fontWeight = FontWeight.Medium)
                    Text(String.format(Locale.getDefault(), "%.2fx", ttsState.rate), fontSize = 13.sp)
                }
                Slider(
                    value = ttsState.rate,
                    onValueChange = onRateChange,
                    valueRange = ReaderSettings.MIN_TTS_RATE..ReaderSettings.MAX_TTS_RATE
                )
            }
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("音调", fontWeight = FontWeight.Medium)
                    Text(String.format(Locale.getDefault(), "%.2f", ttsState.pitch), fontSize = 13.sp)
                }
                Slider(
                    value = ttsState.pitch,
                    onValueChange = onPitchChange,
                    valueRange = ReaderSettings.MIN_TTS_PITCH..ReaderSettings.MAX_TTS_PITCH
                )
            }

            // 定时关闭
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val remain = ttsState.sleepRemainingSeconds
                Text(
                    text = if (remain != null) "定时关闭（剩余 ${remain / 60}分${remain % 60}秒）"
                    else "定时关闭：${ttsState.sleepTimerLabel}",
                    fontWeight = FontWeight.Medium
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SleepTimerOption.entries) { opt ->
                        FilterChip(
                            selected = ttsState.sleepTimerLabel == opt.label,
                            onClick = { onSleepTimerSelect(opt) },
                            label = { Text(opt.label, fontSize = 12.sp) }
                        )
                    }
                }
            }

            HorizontalDivider()

            // 音色选择
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("选择语音音色 (${ttsState.availableVoices.size})", fontWeight = FontWeight.Medium)
                Row {
                    TextButton(onClick = onPreviewVoice) { Text("试听") }
                    TextButton(onClick = onOpenSystemTtsSettings) { Text("下载语音包") }
                }
            }

            if (ttsState.availableVoices.isEmpty()) {
                OutlinedButton(
                    onClick = onOpenSystemTtsSettings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("前往系统设置安装中文离线 TTS 语音")
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(ttsState.availableVoices, key = { it.name }) { voice ->
                        val selected = ttsState.selectedVoiceName == voice.name
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectVoice(voice.name) }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = voice.displayName,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "${voice.localeTag} · ${if (voice.isOffline) "离线可用" else "需联网语音"}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (selected) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "已选中",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
