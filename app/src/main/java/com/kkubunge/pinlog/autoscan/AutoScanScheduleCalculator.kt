package com.kkubunge.pinlog.autoscan

import com.kkubunge.pinlog.model.AutoScanFrequency
import com.kkubunge.pinlog.model.AutoScanSettings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 매일/매주 지정 시각에 대한 다음 자동 스캔 실행 시점을 계산하는 순수 유틸리티.
 * minSdk 24 호환을 위해 java.time 대신 java.util.Calendar/SimpleDateFormat만 사용한다.
 */
object AutoScanScheduleCalculator {

    // 막 실행된 시각과 겹쳐 재실행 루프가 생기는 것을 방지하는 최소 버퍼(60초)
    const val MIN_SCHEDULE_BUFFER_MS = 60_000L

    fun computeNextRunMillis(
        settings: AutoScanSettings,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val hour = settings.hourOfDay.coerceIn(0, 23)
        val minute = settings.minute.coerceIn(0, 59)
        val targetDow = settings.dayOfWeek.coerceIn(Calendar.SUNDAY, Calendar.SATURDAY)

        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        when (settings.frequency) {
            AutoScanFrequency.DAILY -> {
                if (cal.timeInMillis <= nowMillis + MIN_SCHEDULE_BUFFER_MS) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            AutoScanFrequency.WEEKLY -> {
                val currentDow = cal.get(Calendar.DAY_OF_WEEK)
                val diffDays = (targetDow - currentDow + 7) % 7
                cal.add(Calendar.DAY_OF_YEAR, diffDays)
                if (cal.timeInMillis <= nowMillis + MIN_SCHEDULE_BUFFER_MS) {
                    cal.add(Calendar.DAY_OF_YEAR, 7)
                }
            }
        }

        return cal.timeInMillis
    }

    fun computeInitialDelayMillis(
        settings: AutoScanSettings,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        return (computeNextRunMillis(settings, nowMillis, timeZone) - nowMillis)
            .coerceAtLeast(MIN_SCHEDULE_BUFFER_MS)
    }

    fun dayOfWeekLabel(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.SUNDAY -> "일"
        Calendar.MONDAY -> "월"
        Calendar.TUESDAY -> "화"
        Calendar.WEDNESDAY -> "수"
        Calendar.THURSDAY -> "목"
        Calendar.FRIDAY -> "금"
        Calendar.SATURDAY -> "토"
        else -> "일"
    }

    fun formatTime24(hourOfDay: Int, minute: Int): String {
        val h = hourOfDay.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun formatScheduleShort(settings: AutoScanSettings): String {
        if (!settings.enabled) return "꺼짐"
        val timeText = formatTime24(settings.hourOfDay, settings.minute)
        return when (settings.frequency) {
            AutoScanFrequency.DAILY -> "매일 $timeText"
            AutoScanFrequency.WEEKLY -> "매주 ${dayOfWeekLabel(settings.dayOfWeek)} $timeText"
        }
    }

    fun formatNextRunLabel(
        nextRunMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        return SimpleDateFormat("yyyy-MM-dd (E) HH:mm", Locale.KOREA).apply {
            this.timeZone = timeZone
        }.format(Date(nextRunMillis))
    }
}
