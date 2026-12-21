package com.kkubunge.pinlog

import com.kkubunge.pinlog.autoscan.ManualScanWindowPlanner
import com.kkubunge.pinlog.model.AutoScanRunSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualScanWindowPlannerTest {

    // 2026-12-21 15:00 KST
    private val now: Long = ManualScanWindowPlanner.parseDateStartMillis("2026-12-21")!! + 15L * 60 * 60 * 1000
    private val dayMs = 24L * 60 * 60 * 1000

    @Test
    fun firstWindowEndsTodayAndNextPressStepsBackWithoutOverlap() {
        val first = ManualScanWindowPlanner.computeWindow(7, "", now)!!
        assertEquals("2026-12-15", first.startDate)
        assertEquals("2026-12-21", first.endDate)
        assertEquals(7, first.dayCount)
        assertEquals("2026-12-14", first.nextCursorEndDate)
        // 오늘 23:59 촬영분까지 포함, 다음 날 00:00은 제외
        assertEquals(ManualScanWindowPlanner.parseDateStartMillis("2026-12-22"), first.endExclusiveMillis)

        val cursor = ManualScanWindowPlanner.nextCursorAfterScan(first, "", truncated = false, oldestMediaMillis = 1L)
        assertEquals("2026-12-14", cursor)

        val second = ManualScanWindowPlanner.computeWindow(7, cursor, now)!!
        assertEquals("2026-12-08", second.startDate)
        assertEquals("2026-12-14", second.endDate)
        // 두 구간이 겹치지 않고 바로 이어짐 → 오늘 날짜를 다시 스캔하지 않음
        assertEquals(first.startMillis, second.endExclusiveMillis)
    }

    @Test
    fun truncatedKeepsCursorAndOldestReachedResetsToToday() {
        val window = ManualScanWindowPlanner.computeWindow(7, "2026-12-14", now)!!
        assertEquals(
            "2026-12-14",
            ManualScanWindowPlanner.nextCursorAfterScan(window, "2026-12-14", truncated = true, oldestMediaMillis = 1L),
        )
        // 가장 오래된 미디어가 구간 안(12/10)에 있으면 더 과거로 가지 않고 오늘로 리셋
        val oldestInWindow = ManualScanWindowPlanner.parseDateStartMillis("2026-12-10")!!
        assertTrue(ManualScanWindowPlanner.hasReachedOldest(window, oldestInWindow))
        assertEquals(
            "",
            ManualScanWindowPlanner.nextCursorAfterScan(window, "2026-12-14", truncated = false, oldestMediaMillis = oldestInWindow),
        )
        // 갤러리가 비어 있어도 리셋
        assertEquals("", ManualScanWindowPlanner.nextCursorAfterScan(window, "2026-12-14", false, null))
        assertFalse(ManualScanWindowPlanner.hasReachedOldest(window, window.startMillis - dayMs))
    }

    @Test
    fun invalidOrFutureCursorFallsBackToTodayAndAllPeriodHasNoWindow() {
        assertEquals("2026-12-21", ManualScanWindowPlanner.computeWindow(7, "2026-12-30", now)!!.endDate)
        assertEquals("2026-12-21", ManualScanWindowPlanner.computeWindow(7, "garbage", now)!!.endDate)
        assertEquals("2026-12-21", ManualScanWindowPlanner.computeWindow(7, "2026-02-30", now)!!.endDate)
        assertNull(ManualScanWindowPlanner.computeWindow(null, "2026-12-14", now))

        // 연말·윤년 경계
        val yearBoundary = ManualScanWindowPlanner.computeWindow(30, "2026-01-05", now)!!
        assertEquals("2025-12-07", yearBoundary.startDate)
        assertEquals("2024-02-29", ManualScanWindowPlanner.shiftDate("2024-03-01", -1))
        assertEquals("2026-12-21", ManualScanWindowPlanner.computeWindow(1, "", now)!!.label)
    }

    @Test
    fun legacyRunSummaryJsonWithoutNewFieldsStillDecodes() {
        val json = Json { ignoreUnknownKeys = true }
        val legacy = """
            {"ranAtMillis":1,"isManual":true,"scannedMediaCount":3,"matchedMediaCount":2,
             "createdLogCount":1,"updatedLogCount":0,"importedMediaCount":2,
             "skippedNoGpsOrForeignCount":1,"skippedExcludedRegionCount":0}
        """.trimIndent()
        val decoded = json.decodeFromString(AutoScanRunSummary.serializer(), legacy)
        assertNotNull(decoded)
        assertNull(decoded.scanRangeLabel)
        assertFalse(decoded.truncated)
        assertFalse(decoded.reachedOldest)
    }
}
