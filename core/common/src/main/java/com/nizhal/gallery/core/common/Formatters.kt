package com.nizhal.gallery.core.common

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun Long.toNormalizedMillis(): Long = if (this in 1L..9_999_999_999L) this * 1000L else this

fun Long.formatTimestamp(
    context: Context? = null,
    dateFormatOption: DateFormatOption = DateFormatOption.READABLE,
    timeFormatOption: TimeFormatOption = TimeFormatOption.SYSTEM
): String {
    val millis = toNormalizedMillis()
    if (millis <= 0L) return ""
    val use24h = when (timeFormatOption) {
        TimeFormatOption.TWENTY_FOUR_HOUR -> true
        TimeFormatOption.TWELVE_HOUR -> false
        TimeFormatOption.SYSTEM -> context?.let { DateFormat.is24HourFormat(it) } ?: false
    }
    val timePattern = if (use24h) "HH:mm" else "h:mm a"
    return SimpleDateFormat("${dateFormatOption.pattern} • $timePattern", Locale.getDefault())
        .format(Date(millis))
}

fun Long.formatGroupHeader(
    grouping: TimelineGrouping,
    dateFormatOption: DateFormatOption = DateFormatOption.READABLE,
    todayLabel: String = "Today",
    yesterdayLabel: String = "Yesterday"
): String {
    val millis = toNormalizedMillis()
    val date = Date(millis)
    return when (grouping) {
        TimelineGrouping.DAY -> {
            val nowCal = Calendar.getInstance()
            val todayYear = nowCal.get(Calendar.YEAR)
            val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)
            val targetCal = Calendar.getInstance().apply { time = date }
            val targetYear = targetCal.get(Calendar.YEAR)
            val targetDay = targetCal.get(Calendar.DAY_OF_YEAR)
            when {
                targetYear == todayYear && targetDay == todayDay -> todayLabel
                targetYear == todayYear && targetDay == todayDay - 1 -> yesterdayLabel
                else -> SimpleDateFormat(dateFormatOption.pattern, Locale.getDefault()).format(date)
            }
        }
        TimelineGrouping.MONTH -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(date)
        TimelineGrouping.YEAR -> SimpleDateFormat("yyyy", Locale.getDefault()).format(date)
    }
}

fun Int.aspectRatioLabel(height: Int): String {
    if (this <= 0 || height <= 0) return "—"
    fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    val d = gcd(this, height)
    return "${this / d}:${height / d}"
}
