package com.kkubunge.pinlog

import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.util.MapMarkerKind
import com.kkubunge.pinlog.util.TagUtils
import com.kkubunge.pinlog.util.resolveMarkerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapMarkerKindTest {

    private fun region(id: String, category: RegionCategory) = KoreaRegion(
        id = id,
        category = category,
        provinceCode = "32",
        provinceName = "강원특별자치도",
        provinceShort = "강원",
        cityName = id,
        shortLabel = id,
        displayName = id,
        centerLat = 37.0,
        centerLng = 128.0,
        aliases = emptyList(),
        polygons = emptyList(),
    )

    private fun log(id: String, tags: List<String>) = TravelLog(
        id = id,
        regionId = "r",
        provinceName = "강원특별자치도",
        cityName = "r",
        visitDate = "2026-01-01",
        tags = tags,
        createdAtMillis = 1L,
        updatedAtMillis = 1L,
    )

    private fun summary(category: RegionCategory, vararg logs: TravelLog) = RegionSummary(
        region = region("r", category),
        logs = logs.toList(),
        visitCount = logs.size,
        mediaCount = 0,
        latestVisitDate = "2026-01-01",
        firstVisitDate = "2026-01-01",
        coverMediaFileName = null,
    )

    @Test
    fun latestLogTagsWinThenAllTagsThenCategory() {
        // 최신(첫 번째) 로그 태그 우선: 골프 > 캠핑
        assertEquals(
            MapMarkerKind.GOLF,
            resolveMarkerKind(summary(RegionCategory.ISLAND, log("a", listOf("캠핑", "골프")), log("b", emptyList()))),
        )
        assertEquals(
            MapMarkerKind.CAMPING,
            resolveMarkerKind(summary(RegionCategory.MOUNTAIN, log("a", listOf("캠핑")), log("b", listOf("골프")))),
        )
        // 최신 로그에 태그가 없으면 전체 로그 태그로 폴백 (커스텀 태그 '골프여행'도 포함 매칭)
        assertEquals(
            MapMarkerKind.GOLF,
            resolveMarkerKind(summary(RegionCategory.SI_GUN, log("a", emptyList()), log("b", listOf("골프여행")))),
        )
        // 태그가 전혀 없으면 지역 카테고리
        assertEquals(MapMarkerKind.ISLAND, resolveMarkerKind(summary(RegionCategory.ISLAND, log("a", listOf("바다")))))
        assertEquals(MapMarkerKind.MOUNTAIN, resolveMarkerKind(summary(RegionCategory.MOUNTAIN)))
        assertEquals(MapMarkerKind.PIN, resolveMarkerKind(summary(RegionCategory.SI_GUN)))
    }

    @Test
    fun customTagNormalizationAndMultiParse() {
        assertEquals("제주올레", TagUtils.normalizeTag("  ##제주올레  "))
        assertEquals("한라산 백록담", TagUtils.normalizeTag("한라산    백록담"))
        assertNull(TagUtils.normalizeTag("   # "))
        assertEquals("a".repeat(TagUtils.MAX_TAG_LENGTH), TagUtils.normalizeTag("a".repeat(40)))
        assertEquals(listOf("제주올레", "오름", "캠핑"), TagUtils.parseTags("#제주올레, 오름 #캠핑, , 오름"))
        assertEquals(emptyList<String>(), TagUtils.parseTags("  "))
    }
}
