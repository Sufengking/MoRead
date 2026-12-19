package com.moread.app.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    fun formatFileSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun formatPercent(progress: Float): String {
        val pct = (progress.coerceIn(0f, 1f) * 100f)
        return if (pct >= 10f || pct == 0f) {
            String.format(Locale.getDefault(), "%.0f%%", pct)
        } else {
            String.format(Locale.getDefault(), "%.1f%%", pct)
        }
    }

    fun formatDuration(seconds: Long): String {
        val total = seconds.coerceAtLeast(0L)
        val hours = total / 3600L
        val mins = (total % 3600L) / 60L
        return when {
            hours > 0 -> "${hours}小时${mins}分钟"
            mins > 0 -> "${mins}分钟"
            else -> "${total}秒"
        }
    }

    fun formatDateTime(timestamp: Long): String {
        if (timestamp <= 0L) return "尚未阅读"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return fmt.format(Date(timestamp))
    }

    fun formatRelativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        if (timestamp <= 0L) return "未读"
        val diffSec = ((now - timestamp) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "刚刚"
            diffSec < 3600L -> "${diffSec / 60L}分钟前"
            diffSec < 86400L -> "${diffSec / 3600L}小时前"
            diffSec < 86400L * 7 -> "${diffSec / 86400L}天前"
            else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(timestamp))
        }
    }
}
