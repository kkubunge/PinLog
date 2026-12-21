package com.kkubunge.pinlog.autoscan

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 수동 "지금 바로 갤러리 스캔"의 날짜 구간을 계산하는 순수 유틸리티 (Daylog `ScheduledScanPlanner` 커서 방식 이식).
 *
 * - 첫 실행: 오늘을 끝으로 하는 최근 N일 구간을 스캔한다.
 * - 구간을 끝까지 처리하면 커서를 `구간 시작일 - 1일`로 옮겨, 다음 실행 때 그 이전 N일을 이어서 스캔한다.
 * - 날짜 키는 앱 전체 기준과 같은 `Asia/Seoul` `yyyy-MM-dd`이며, minSdk 24 호환을 위해 java.time을 쓰지 않는다.
 */
object ManualScanWindowPlanner {

    private val SEOUL: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    data class ScanWindow(
        val startDate: String,
        val endDate: String,
        val dayCount: Int,
        /** 포함 시작 시각 (startDate 00:00 KST) */
        val startMillis: Long,
        /** 제외 종료 시각 (endDate 다음 날 00:00 KST) */
        val endExclusiveMillis: Long,
        /** 이 구간을 끝까지 처리한 뒤 저장할 다음 커서(= startDate - 1일) */
        val nextCursorEndDate: String,
    ) {
        val label: String get() = if (startDate == endDate) startDate else "$startDate ~ $endDate"
    }

    /**
     * @param lookbackDays 1회 스캔 일수. null(전체 기간)이면 날짜 구간을 쓰지 않으므로 null을 반환한다.
     * @param cursorEndDate 저장된 커서. 비어 있거나 형식이 잘못됐거나 오늘보다 미래면 오늘부터 시작한다.
     */
    fun computeWindow(
        lookbackDays: Int?,
        cursorEndDate: String,
        nowMillis: Long,
    ): ScanWindow? {
        val days = lookbackDays ?: return null
        val safeDays = days.coerceAtLeast(1)
        val today = formatDate(nowMillis)
        val endDate = cursorEndDate.trim()
            .takeIf { it.isNotEmpty() && parseDateStartMillis(it) != null && it <= today }
            ?: today
        val startDate = shiftDate(endDate, -(safeDays - 1))
        val startMillis = parseDateStartMillis(startDate) ?: return null
        val endExclusiveMillis = parseDateStartMillis(shiftDate(endDate, 1)) ?: return null
        return ScanWindow(
            startDate = startDate,
            endDate = endDate,
            dayCount = safeDays,
            startMillis = startMillis,
            endExclusiveMillis = endExclusiveMillis,
            nextCursorEndDate = shiftDate(startDate, -1),
        )
    }

    /**
     * 구간 스캔이 끝난 뒤 저장할 커서를 결정한다.
     * - 후보가 많아 한 번에 다 처리하지 못했으면(truncated) 같은 구간을 이어서 처리하도록 커서를 유지한다.
     * - 갤러리의 가장 오래된 미디어보다 과거까지 내려갔으면 커서를 비워 다음 실행을 오늘부터 다시 시작한다.
     */
    fun nextCursorAfterScan(
        window: ScanWindow,
        previousCursor: String,
        truncated: Boolean,
        oldestMediaMillis: Long?,
    ): String = when {
        truncated -> previousCursor
        hasReachedOldest(window, oldestMediaMillis) -> ""
        else -> window.nextCursorEndDate
    }

    /** 갤러리에 미디어가 없거나, 구간 시작이 가장 오래된 미디어 이전이면 더 과거로 갈 필요가 없다. */
    fun hasReachedOldest(window: ScanWindow, oldestMediaMillis: Long?): Boolean =
        oldestMediaMillis == null || window.startMillis <= oldestMediaMillis

    fun shiftDate(date: String, deltaDays: Int): String {
        val base = parseDateStartMillis(date) ?: return date
        val cal = Calendar.getInstance(SEOUL).apply {
            timeInMillis = base
            add(Calendar.DAY_OF_YEAR, deltaDays)
        }
        return formatDate(cal.timeInMillis)
    }

    fun formatDate(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = SEOUL }.format(Date(millis))

    fun parseDateStartMillis(date: String): Long? {
        val clean = date.trim()
        if (clean.length != 10) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = SEOUL
                isLenient = false
            }.parse(clean)?.time
        }.getOrNull()
    }
}
