package com.kkubunge.pinlog

import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.util.TravelLogMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelLogMergerTest {

    private fun media(id: String, sourceKey: String? = null, takenAt: Long? = null) = MediaItem(
        id = id,
        localFileName = "$id.jpg",
        mediaType = MediaType.IMAGE,
        takenAtMillis = takenAt,
        sourceMediaKey = sourceKey,
    )

    private fun log(
        id: String,
        regionId: String = "43750",
        start: String,
        end: String = "",
        title: String = "",
        note: String = "",
        rating: Int = 5,
        tags: List<String> = emptyList(),
        media: List<MediaItem> = emptyList(),
        createdAt: Long = 1L,
    ) = TravelLog(
        id = id,
        regionId = regionId,
        provinceName = "충청북도",
        cityName = "진천군",
        placeTitle = title,
        visitDate = start,
        endDate = end,
        note = note,
        rating = rating,
        tags = tags,
        mediaItems = media,
        createdAtMillis = createdAt,
        updatedAtMillis = createdAt,
    )

    @Test
    fun findsSameRegionOverlappingOrAdjacentLogsOnly() {
        val camping = log("A", start = "2026-11-13", end = "2026-11-15", title = "생거진천자연휴양림", tags = listOf("캠핑"))
        val town = log("B", start = "2026-11-13", end = "2026-11-15", title = "진천읍")
        val summer = log("C", start = "2026-08-01")
        val otherRegion = log("D", regionId = "43745", start = "2026-11-14")
        // 연쇄 인접: 10/01~10/02, 10/03 → 하나의 묶음
        val chainA = log("E", start = "2026-10-01", end = "2026-10-02")
        val chainB = log("F", start = "2026-10-03")

        val groups = TravelLogMerger.findMergeGroups(listOf(camping, town, summer, otherRegion, chainA, chainB))

        assertEquals(2, groups.size)
        assertEquals(setOf("A", "B"), groups[0].map { it.id }.toSet()) // 최신 기간 우선
        assertEquals(setOf("E", "F"), groups[1].map { it.id }.toSet())
    }

    @Test
    fun mergeKeepsPrimaryIdentityAndCombinesEverythingWithoutDuplicates() {
        val primary = log(
            "A", start = "2026-11-13", end = "2026-11-14", title = "생거진천자연휴양림",
            note = "진천 캠핑", rating = 4, tags = listOf("캠핑"),
            media = listOf(media("m1", "IMG:1"), media("m2", "IMG:2")),
            createdAt = 20L,
        )
        val other = log(
            "B", start = "2026-11-14", end = "2026-11-15", title = "진천읍",
            note = TravelLogMerger.AUTO_SCAN_NOTE, rating = 5, tags = listOf("가족", "캠핑"),
            media = listOf(media("m3", "IMG:2", takenAt = 5L), media("m4", "IMG:4", takenAt = 3L)),
            createdAt = 10L,
        )

        val result = TravelLogMerger.merge(primary, listOf(other), nowMillis = 999L)
        assertTrue(result is TravelLogMerger.MergeResult.Success)
        result as TravelLogMerger.MergeResult.Success
        val merged = result.merged

        assertEquals("A", merged.id)
        assertEquals("생거진천자연휴양림", merged.placeTitle)
        assertEquals("2026-11-13", merged.visitDate)
        assertEquals("2026-11-15", merged.endDate)
        assertEquals("진천 캠핑", merged.note) // 자동 스캔 기본 메모는 생략
        assertEquals(5, merged.rating)
        assertEquals(listOf("캠핑", "가족"), merged.tags)
        // IMG:2 중복 제거, 나머지는 촬영 시각 순으로 뒤에 추가
        assertEquals(listOf("m1", "m2", "m4"), merged.mediaItems.map { it.id })
        assertEquals(10L, merged.createdAtMillis)
        assertEquals(999L, merged.updatedAtMillis)
        assertEquals(listOf("B"), result.removedLogIds)
    }

    @Test
    fun rejectsOverMediaLimitDifferentRegionAndEmptyTargets() {
        val many = (1..15).map { media("a$it") }
        val more = (1..6).map { media("b$it") }
        val primary = log("A", start = "2026-11-13", media = many)
        val other = log("B", start = "2026-11-13", media = more)
        assertTrue(TravelLogMerger.merge(primary, listOf(other), 1L) is TravelLogMerger.MergeResult.Rejected)

        val elsewhere = log("C", regionId = "11110", start = "2026-11-13")
        assertTrue(TravelLogMerger.merge(primary, listOf(elsewhere), 1L) is TravelLogMerger.MergeResult.Rejected)
        assertTrue(TravelLogMerger.merge(primary, listOf(primary), 1L) is TravelLogMerger.MergeResult.Rejected)

        // 정확히 20개는 허용
        val five = (1..5).map { media("c$it") }
        assertTrue(TravelLogMerger.merge(primary, listOf(log("D", start = "2026-11-13", media = five)), 1L) is TravelLogMerger.MergeResult.Success)
    }
}
