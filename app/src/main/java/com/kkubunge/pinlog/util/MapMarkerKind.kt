package com.kkubunge.pinlog.util

import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary

/**
 * 지도 위 마커의 종류(모양). 지도 렌더링(`KoreaIllustratedMap`)과 지도 상단 카테고리 필터가
 * 같은 판정 규칙을 공유하도록 UI 의존성 없이 분리했다.
 *
 * 우선순위(03_DECISIONS_AND_GOTCHAS Do Not Touch 2번 유지):
 * 최신 로그 태그(`골프` > `캠핑`) → 전체 로그 태그(`골프` > `캠핑`) → `RegionCategory`(`ISLAND` > `MOUNTAIN` > `SI_GUN`).
 */
enum class MapMarkerKind(val label: String) {
    PIN("시·군"),
    MOUNTAIN("산"),
    ISLAND("섬"),
    CAMPING("#캠핑"),
    GOLF("#골프"),
}

fun resolveMarkerKind(summary: RegionSummary): MapMarkerKind {
    val latestTags = summary.logs.firstOrNull()?.tags.orEmpty()
    if (latestTags.any { it.contains("골프") }) return MapMarkerKind.GOLF
    if (latestTags.any { it.contains("캠핑") }) return MapMarkerKind.CAMPING

    val allTags = summary.logs.flatMap { it.tags }
    if (allTags.any { it.contains("골프") }) return MapMarkerKind.GOLF
    if (allTags.any { it.contains("캠핑") }) return MapMarkerKind.CAMPING

    return when (summary.region.category) {
        RegionCategory.ISLAND -> MapMarkerKind.ISLAND
        RegionCategory.MOUNTAIN -> MapMarkerKind.MOUNTAIN
        RegionCategory.SI_GUN -> MapMarkerKind.PIN
    }
}
