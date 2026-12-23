package com.example.ui.components

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.R
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FormatUtils {
    fun formatTime(timestamp: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
    }

    fun formatChatListTime(context: Context, timestamp: Long): String {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = timestamp }
        return when {
            isSameDay(now, target) -> formatTime(timestamp)
            isYesterday(now, target) -> context.getString(R.string.date_yesterday)
            else -> DateFormat.getDateInstance(DateFormat.SHORT, Locale.getDefault()).format(Date(timestamp))
        }
    }

    fun formatDateHeader(context: Context, timestamp: Long): String {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = timestamp }
        return when {
            isSameDay(now, target) -> context.getString(R.string.date_today)
            isYesterday(now, target) -> context.getString(R.string.date_yesterday)
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(timestamp))
        }
    }

    fun formatDurationMs(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%d:%02d".format(minutes, seconds)
    }

    fun formatDurationSeconds(totalSeconds: Long): String {
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        return String.format(Locale.getDefault(), "%.1f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
    }

    fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(now: Calendar, target: Calendar): Boolean {
        val y = now.clone() as Calendar
        y.add(Calendar.DAY_OF_YEAR, -1)
        return isSameDay(y, target)
    }

    fun isSameDayTimestamp(a: Long, b: Long): Boolean {
        val c1 = Calendar.getInstance().apply { timeInMillis = a }
        val c2 = Calendar.getInstance().apply { timeInMillis = b }
        return isSameDay(c1, c2)
    }

    fun parseWhatsAppFormattedText(text: String, codeBgColor: Color = Color(0x22808080)): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            var i = 0
            val n = text.length
            while (i < n) {
                val ch = text[i]
                if (ch == '*' || ch == '_' || ch == '~' || ch == '`') {
                    val closingIdx = text.indexOf(ch, startIndex = i + 1)
                    val newlineIdx = text.indexOf('\n', startIndex = i + 1)
                    val validClose = closingIdx > i + 1 && (newlineIdx == -1 || closingIdx < newlineIdx)
                    if (validClose) {
                        val inner = text.substring(i + 1, closingIdx)
                        val style = when (ch) {
                            '*' -> SpanStyle(fontWeight = FontWeight.Bold)
                            '_' -> SpanStyle(fontStyle = FontStyle.Italic)
                            '~' -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                            else -> SpanStyle(fontFamily = FontFamily.Monospace, background = codeBgColor)
                        }
                        pushStyle(style)
                        append(inner)
                        pop()
                        i = closingIdx + 1
                        continue
                    }
                }
                append(ch)
                i++
            }
        }
    }
}

