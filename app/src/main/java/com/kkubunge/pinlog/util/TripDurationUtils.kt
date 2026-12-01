package com.kkubunge.pinlog.util

import com.kkubunge.pinlog.location.MediaMetadataExtractor
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.TravelLog
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * 사진·동영상 촬영 날짜(YYYY-MM-DD)를 바탕으로 여행 기간(당일치기 / N박 M일)을 계산한다.
 * minSdk 24 호환을 위해 java.time 대신 SimpleDateFormat(Asia/Seoul)을 사용한다.
 */
object TripDurationUtils {

    private const val DAY_MS = 24.0 * 60.0 * 60.0 * 1000.0

    /**
     * 미디어 목록에서 촬영 날짜가 있는 항목들의 (최소 날짜, 최대 날짜) 쌍을 반환한다.
     */
    fun extractDateRangeFromMedia(mediaItems: List<MediaItem>): Pair<String, String>? {
        val timestamps = mediaItems.mapNotNull { it.takenAtMillis }.filter { it > 0L }
        if (timestamps.isEmpty()) return null
        val minDate = MediaMetadataExtractor.formatEpochToDateString(timestamps.min())
        val maxDate = MediaMetadataExtractor.formatEpochToDateString(timestamps.max())
        return minDate to maxDate
    }

    /**
     * 시작일~종료일 포함 일수(최소 1일)를 계산한다.
     */
    fun calculateDays(startDate: String, endDate: String): Int {
        val startMs = parseDateMidnightMillis(startDate) ?: return 1
        val endMs = parseDateMidnightMillis(endDate.ifBlank { startDate }) ?: return 1
        if (endMs <= startMs) return 1
        val diffDays = ((endMs - startMs) / DAY_MS).roundToInt()
        return (diffDays + 1).coerceAtLeast(1)
    }

    fun formatDurationLabel(startDate: String, endDate: String): String {
        val days = calculateDays(startDate, endDate)
        return if (days <= 1) {
            "당일치기"
        } else {
            "${days - 1}박 ${days}일"
        }
    }

    /**
     * TravelLog의 유효 (시작일, 종료일) 범위를 반환한다.
     * endDate가 비어있는 기존 기록이라도 사진/동영상의 촬영일에서 자동으로 기간을 도출한다.
     */
    fun resolveLogDateRange(log: TravelLog): Pair<String, String> {
        if (log.endDate.isNotBlank()) {
            val start = log.visitDate
            val end = if (log.endDate >= start) log.endDate else start
            return start to end
        }
        val fromMedia = extractDateRangeFromMedia(log.mediaItems)
        if (fromMedia != null) {
            val minStart = minOf(log.visitDate, fromMedia.first)
            val maxEnd = maxOf(log.visitDate, fromMedia.second)
            // 사진 날짜가 visitDate와 30일 이상 동떨어지지 않았으면 사진 기간을 자동 반영
            if (calculateDays(minStart, maxEnd) <= 30) {
                return fromMedia.first to fromMedia.second
            }
        }
        return log.visitDate to log.visitDate
    }

    fun formatDateRangeText(startDate: String, endDate: String): String {
        return if (endDate.isBlank() || endDate == startDate) {
            startDate
        } else {
            "$startDate ~ $endDate"
        }
    }

    private fun parseDateMidnightMillis(dateStr: String): Long? {
        val clean = dateStr.trim()
        if (clean.length < 10) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Seoul")
                isLenient = false
            }.parse(clean.take(10))?.time
        }.getOrNull()
    }
}
