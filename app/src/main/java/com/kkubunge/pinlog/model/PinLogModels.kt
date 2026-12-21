package com.kkubunge.pinlog.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    IMAGE,
    VIDEO,
}

@Serializable
data class MediaItem(
    val id: String,
    val localFileName: String,
    val mediaType: MediaType,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val takenAtMillis: Long? = null,
    val durationMs: Long? = null,
    val sourceMediaKey: String? = null,
)

@Serializable
data class TravelLog(
    val id: String,
    val regionId: String,
    val provinceName: String,
    val cityName: String,
    val placeTitle: String = "",
    val visitDate: String, // 시작일 YYYY-MM-DD
    val endDate: String = "", // 종료일 YYYY-MM-DD (비어있으면 미디어 촬영일 또는 visitDate 기준)
    val note: String = "",
    val rating: Int = 5,
    val tags: List<String> = emptyList(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val mediaItems: List<MediaItem> = emptyList(),
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("폰 설정"),
    LIGHT("화이트"),
    DARK("다크"),
}

@Serializable
enum class AutoScanFrequency(val label: String) {
    DAILY("매일"),
    WEEKLY("매주"),
}

@Serializable
enum class AutoScanLookback(val label: String, val days: Int?) {
    DAYS_7("최근 7일", 7),
    DAYS_30("최근 30일", 30),
    DAYS_90("최근 90일", 90),
    DAYS_365("최근 1년", 365),
    ALL("전체 기간", null),
}

@Serializable
data class AutoScanSettings(
    val enabled: Boolean = false,
    val frequency: AutoScanFrequency = AutoScanFrequency.DAILY,
    val dayOfWeek: Int = 1, // Calendar.SUNDAY(1) ~ Calendar.SATURDAY(7)
    val hourOfDay: Int = 21, // 0~23
    val minute: Int = 0, // 0~59
    val lookback: AutoScanLookback = AutoScanLookback.DAYS_30,
    val maxMediaPerLog: Int = 10, // 5, 10, 20 중 선택 (상한 20)
    val includeVideos: Boolean = false,
    val excludeScreenshots: Boolean = true,
    val excludedRegionIds: List<String> = emptyList(),
    val notifyOnAutoImport: Boolean = true,
)

@Serializable
data class AutoScanRunSummary(
    val ranAtMillis: Long,
    val isManual: Boolean,
    val scannedMediaCount: Int,
    val matchedMediaCount: Int,
    val createdLogCount: Int,
    val updatedLogCount: Int,
    val importedMediaCount: Int,
    val skippedNoGpsOrForeignCount: Int,
    val skippedExcludedRegionCount: Int,
    val regionNames: List<String> = emptyList(),
    val errorMessage: String? = null,
    /** 수동 날짜 구간 스캔일 때 스캔한 구간 (예: "2026-12-15 ~ 2026-12-21"), 전체 기간/자동 실행이면 null */
    val scanRangeLabel: String? = null,
    /** 대상이 많아 이번 실행에서 구간을 다 처리하지 못함 (다음 수동 실행 때 같은 구간을 이어서 처리) */
    val truncated: Boolean = false,
    /** 갤러리의 가장 오래된 미디어까지 수동 스캔을 마쳐 커서를 오늘로 되돌림 */
    val reachedOldest: Boolean = false,
)

@Serializable
data class PinLogSettings(
    val autoCheckUpdateOnLaunch: Boolean = true,
    val skippedUpdateVersionCode: Int = 0,
    val mapColorVisitedRegions: Boolean = true,
    val showPinLabels: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val autoScan: AutoScanSettings = AutoScanSettings(),
)

@Serializable
data class CustomRegion(
    val id: String,
    val category: RegionCategory = RegionCategory.MOUNTAIN,
    val provinceCode: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusKm: Double = 2.0,
)

@Serializable
data class PinLogDatabase(
    val version: Int = 1,
    val logs: List<TravelLog> = emptyList(),
    val customRegions: List<CustomRegion> = emptyList(),
    val settings: PinLogSettings = PinLogSettings(),
)

data class LatLngPoint(
    val lat: Double,
    val lng: Double,
)

data class KoreaProvince(
    val code: String,
    val name: String,
    val shortName: String,
    val centerLat: Double,
    val centerLng: Double,
    val polygons: List<List<LatLngPoint>>,
)

@Serializable
enum class RegionCategory(val label: String) {
    SI_GUN("시·군"),
    ISLAND("섬"),
    MOUNTAIN("산"),
}

data class KoreaRegion(
    val id: String,
    val category: RegionCategory = RegionCategory.SI_GUN,
    val provinceCode: String,
    val provinceName: String,
    val provinceShort: String,
    val cityName: String,
    val shortLabel: String,
    val displayName: String,
    val centerLat: Double,
    val centerLng: Double,
    val radiusKm: Double = 0.0,
    val aliases: List<String>,
    val polygons: List<List<LatLngPoint>>,
)

/**
 * 지도 위에 하나의 Pin으로 합쳐져 표시되는 시/군 단위 집계 모델.
 */
data class RegionSummary(
    val region: KoreaRegion,
    val logs: List<TravelLog>,
    val visitCount: Int,
    val mediaCount: Int,
    val latestVisitDate: String,
    val firstVisitDate: String,
    val coverMediaFileName: String?,
)
