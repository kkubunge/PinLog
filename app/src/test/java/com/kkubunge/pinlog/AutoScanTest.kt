package com.kkubunge.pinlog

import com.kkubunge.pinlog.autoscan.AutoGalleryClusterer
import com.kkubunge.pinlog.autoscan.AutoScanScheduleCalculator
import com.kkubunge.pinlog.autoscan.ClusterMergeAction
import com.kkubunge.pinlog.autoscan.ScannedMediaCandidate
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.AutoScanFrequency
import com.kkubunge.pinlog.model.AutoScanLookback
import com.kkubunge.pinlog.model.AutoScanSettings
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.PinLogDatabase
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.TravelLog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class AutoScanTest {

    private lateinit var catalog: KoreaMapCatalog
    private val seoulTz: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    @Before
    fun setup() {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        )
        val assetsDir = candidates.first { it.exists() }
        val provFile = File(assetsDir, "korea_map_provinces.json")
        val regFile = File(assetsDir, "korea_regions.json")
        catalog = provFile.inputStream().use { p ->
            regFile.inputStream().use { r ->
                KoreaMapCatalog.fromStreams(p, r)
            }
        }
    }

    private fun kstMillis(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long {
        return Calendar.getInstance(seoulTz).apply {
            clear()
            set(year, month1Based - 1, day, hour, minute, second)
        }.timeInMillis
    }

    private fun calendarOf(millis: Long): Calendar {
        return Calendar.getInstance(seoulTz).apply { timeInMillis = millis }
    }

    @Test
    fun computesDailyNextRunCorrectly() {
        val settings = AutoScanSettings(
            enabled = true,
            frequency = AutoScanFrequency.DAILY,
            hourOfDay = 21,
            minute = 0,
        )

        // 1) 지정 시각 이전(20:00) -> 당일 21:00
        val before = kstMillis(2026, 12, 21, 20, 0)
        val nextFromBefore = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(settings, before, seoulTz))
        assertEquals(21, nextFromBefore.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, nextFromBefore.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextFromBefore.get(Calendar.MINUTE))

        // 2) 지정 시각 직전 30초(20:59:30) -> 최소 버퍼(60초) 적용으로 익일 21:00
        val withinBuffer = kstMillis(2026, 12, 21, 20, 59, 30)
        val nextFromBuffer = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(settings, withinBuffer, seoulTz))
        assertEquals(22, nextFromBuffer.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, nextFromBuffer.get(Calendar.HOUR_OF_DAY))

        // 3) 지정 시각 이후(21:05) -> 익일 21:00
        val after = kstMillis(2026, 12, 21, 21, 5)
        val nextFromAfter = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(settings, after, seoulTz))
        assertEquals(22, nextFromAfter.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, nextFromAfter.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun computesWeeklyNextRunCorrectly() {
        // 2026-12-21은 월요일(Calendar.MONDAY = 2)
        val mondayMorning = kstMillis(2026, 12, 21, 9, 0)
        val mondayLate = kstMillis(2026, 12, 21, 22, 0)

        val mondaySettings = AutoScanSettings(
            enabled = true,
            frequency = AutoScanFrequency.WEEKLY,
            dayOfWeek = Calendar.MONDAY,
            hourOfDay = 21,
            minute = 0,
        )

        // 같은 요일 시각 전 -> 오늘 21:00
        val sameDay = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(mondaySettings, mondayMorning, seoulTz))
        assertEquals(2026, sameDay.get(Calendar.YEAR))
        assertEquals(12, sameDay.get(Calendar.MONTH) + 1)
        assertEquals(21, sameDay.get(Calendar.DAY_OF_MONTH))

        // 같은 요일 시각 후 -> 7일 뒤(28일) 21:00
        val nextWeek = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(mondaySettings, mondayLate, seoulTz))
        assertEquals(28, nextWeek.get(Calendar.DAY_OF_MONTH))

        // 다른 요일(일요일) -> 다가오는 일요일(27일) 10:30
        val sundaySettings = mondaySettings.copy(dayOfWeek = Calendar.SUNDAY, hourOfDay = 10, minute = 30)
        val sundayRun = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(sundaySettings, mondayMorning, seoulTz))
        assertEquals(27, sundayRun.get(Calendar.DAY_OF_MONTH))
        assertEquals(10, sundayRun.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, sundayRun.get(Calendar.MINUTE))

        // 연말 롤오버: 2026-12-28(월) 22:00 -> 2027-01-04(월) 21:00
        val yearEndLate = kstMillis(2026, 12, 28, 22, 0)
        val nextYear = calendarOf(AutoScanScheduleCalculator.computeNextRunMillis(mondaySettings, yearEndLate, seoulTz))
        assertEquals(2027, nextYear.get(Calendar.YEAR))
        assertEquals(1, nextYear.get(Calendar.MONTH) + 1)
        assertEquals(4, nextYear.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun clustersByRegionAndConsecutiveDaysAndExcludesConfiguredRegions() {
        val gangneung = catalog.findByPointOffline(37.7956, 128.8965)
        val seorak = catalog.findByPointOffline(38.1194, 128.4655)
        val muui = catalog.findByPointOffline(37.3860, 126.4160)
        val seoul = catalog.findByPointOffline(37.5665, 126.9780)

        assertNotNull(gangneung)
        assertNotNull(seorak)
        assertEquals(RegionCategory.MOUNTAIN, seorak?.category)
        assertNotNull(muui)
        assertEquals(RegionCategory.ISLAND, muui?.category)
        assertNotNull(seoul)

        val candidates = listOf(
            // 강릉 연속 3일 (8/15 ~ 8/17) -> 1개 클러스터로 병합되어야 함
            ScannedMediaCandidate("IMG:1", "content://1", MediaType.IMAGE, gangneung!!, 37.7956, 128.8965, kstMillis(2026, 8, 15, 10, 0), "2026-08-15"),
            ScannedMediaCandidate("IMG:2", "content://2", MediaType.IMAGE, gangneung, 37.7956, 128.8965, kstMillis(2026, 8, 16, 12, 0), "2026-08-16"),
            ScannedMediaCandidate("IMG:3", "content://3", MediaType.IMAGE, gangneung, 37.7956, 128.8965, kstMillis(2026, 8, 17, 15, 0), "2026-08-17"),
            // 강릉 8/22 -> 별도 클러스터
            ScannedMediaCandidate("IMG:4", "content://4", MediaType.IMAGE, gangneung, 37.7956, 128.8965, kstMillis(2026, 8, 22, 11, 0), "2026-08-22"),
            // 설악산(산), 무의도(섬) 분리 매칭
            ScannedMediaCandidate("IMG:5", "content://5", MediaType.IMAGE, seorak!!, 38.1194, 128.4655, kstMillis(2026, 8, 16, 9, 0), "2026-08-16"),
            ScannedMediaCandidate("IMG:6", "content://6", MediaType.IMAGE, muui!!, 37.3860, 126.4160, kstMillis(2026, 8, 18, 14, 0), "2026-08-18"),
            // 제외 지역(서울)
            ScannedMediaCandidate("IMG:7", "content://7", MediaType.IMAGE, seoul!!, 37.5665, 126.9780, kstMillis(2026, 8, 19, 18, 0), "2026-08-19"),
        )

        val clusters = AutoGalleryClusterer.buildClusters(
            candidates = candidates,
            excludedRegionIds = setOf(seoul.id),
            maxMediaPerLog = 10,
        )

        assertEquals(4, clusters.size)
        assertTrue(clusters.none { it.region.id == seoul.id })

        val gangneungTrip = clusters.firstOrNull { it.region.id == gangneung.id && it.startDate == "2026-08-15" }
        assertNotNull(gangneungTrip)
        assertEquals("2026-08-17", gangneungTrip?.endDate)
        assertEquals(3, gangneungTrip?.allCandidateKeys?.size)

        val gangneungLater = clusters.firstOrNull { it.region.id == gangneung.id && it.startDate == "2026-08-22" }
        assertNotNull(gangneungLater)
        assertEquals(1, gangneungLater?.allCandidateKeys?.size)

        assertTrue(clusters.any { it.region.cityName == "설악산" })
        assertTrue(clusters.any { it.region.cityName == "무의도" })
    }

    @Test
    fun samplesEvenlyWithoutDuplicatesAndKeepsAllKeys() {
        val region = catalog.findByPointOffline(37.7956, 128.8965)!!
        val candidates = (1..25).map { idx ->
            ScannedMediaCandidate(
                sourceMediaKey = "IMG:$idx",
                uriString = "content://$idx",
                mediaType = MediaType.IMAGE,
                region = region,
                latitude = 37.7956,
                longitude = 128.8965,
                takenAtMillis = kstMillis(2026, 8, 15, 9, idx),
                dateStr = "2026-08-15",
            )
        }

        val clusters = AutoGalleryClusterer.buildClusters(
            candidates = candidates,
            excludedRegionIds = emptySet(),
            maxMediaPerLog = 10,
        )

        assertEquals(1, clusters.size)
        val cluster = clusters.first()
        assertEquals(10, cluster.selectedCandidates.size)
        assertEquals(10, cluster.selectedCandidates.map { it.sourceMediaKey }.toSet().size)
        assertEquals("IMG:1", cluster.selectedCandidates.first().sourceMediaKey)
        assertEquals("IMG:25", cluster.selectedCandidates.last().sourceMediaKey)
        assertEquals(25, cluster.allCandidateKeys.size)
    }

    @Test
    fun plansMergeIntoExistingLogAndSkipsWhenFull() {
        val region = catalog.findByPointOffline(37.7956, 128.8965)!!

        // 1) 기존 로그 (8/15, IMG:1 포함)
        val existingMergeLog = TravelLog(
            id = "log_merge",
            regionId = region.id,
            provinceName = region.provinceName,
            cityName = region.cityName,
            visitDate = "2026-08-15",
            endDate = "2026-08-15",
            mediaItems = listOf(
                MediaItem("m1", "a.jpg", MediaType.IMAGE, sourceMediaKey = "IMG:1"),
            ),
            createdAtMillis = 100L,
            updatedAtMillis = 100L,
        )

        // 2) 20장 꽉 찬 기존 로그 (9/10)
        val existingFullLog = TravelLog(
            id = "log_full",
            regionId = region.id,
            provinceName = region.provinceName,
            cityName = region.cityName,
            visitDate = "2026-09-10",
            endDate = "2026-09-10",
            mediaItems = (1..20).map { i ->
                MediaItem("full_$i", "f$i.jpg", MediaType.IMAGE, sourceMediaKey = "FULL:$i")
            },
            createdAtMillis = 200L,
            updatedAtMillis = 200L,
        )

        val candidates = listOf(
            // 8/15~8/16 (IMG:1 중복, IMG:2 신규) -> existingMergeLog와 병합 + 종료일 8/16 확장
            ScannedMediaCandidate("IMG:1", "content://1", MediaType.IMAGE, region, 37.7956, 128.8965, kstMillis(2026, 8, 15, 10, 0), "2026-08-15"),
            ScannedMediaCandidate("IMG:2", "content://2", MediaType.IMAGE, region, 37.7956, 128.8965, kstMillis(2026, 8, 16, 11, 0), "2026-08-16"),
            // 9/10 -> existingFullLog가 20장으로 가득 차 있으므로 SkipAlreadyFull
            ScannedMediaCandidate("IMG:3", "content://3", MediaType.IMAGE, region, 37.7956, 128.8965, kstMillis(2026, 9, 10, 12, 0), "2026-09-10"),
            // 10/01 -> 무관한 날짜이므로 CreateNew
            ScannedMediaCandidate("IMG:4", "content://4", MediaType.IMAGE, region, 37.7956, 128.8965, kstMillis(2026, 10, 1, 13, 0), "2026-10-01"),
        )

        val clusters = AutoGalleryClusterer.buildClusters(candidates, emptySet(), maxMediaPerLog = 10)
        val actions = AutoGalleryClusterer.planMergeActions(
            clusters = clusters,
            existingLogs = listOf(existingMergeLog, existingFullLog),
            maxMediaPerLog = 10,
        )

        val mergeAction = actions.filterIsInstance<ClusterMergeAction.MergeIntoExisting>().firstOrNull()
        assertNotNull(mergeAction)
        assertEquals("log_merge", mergeAction?.existingLog?.id)
        assertEquals(listOf("IMG:2"), mergeAction?.candidatesToAdd?.map { it.sourceMediaKey })
        assertEquals("2026-08-15", mergeAction?.mergedStartDate)
        assertEquals("2026-08-16", mergeAction?.mergedEndDate)

        val skipAction = actions.filterIsInstance<ClusterMergeAction.SkipAlreadyFull>().firstOrNull()
        assertNotNull(skipAction)
        assertEquals("log_full", skipAction?.existingLog?.id)

        val createAction = actions.filterIsInstance<ClusterMergeAction.CreateNew>().firstOrNull()
        assertNotNull(createAction)
        assertEquals("2026-10-01", createAction?.cluster?.startDate)
    }

    @Test
    fun deserializesLegacyDatabaseJsonWithoutAutoScanSettings() {
        val legacyJson = """
            {
              "version": 1,
              "logs": [
                {
                  "id": "legacy_1",
                  "regionId": "39000",
                  "provinceName": "제주특별자치도",
                  "cityName": "제주도",
                  "visitDate": "2025-05-01",
                  "mediaItems": [
                    {
                      "id": "media_1",
                      "localFileName": "pin_1.jpg",
                      "mediaType": "IMAGE"
                    }
                  ],
                  "createdAtMillis": 1000,
                  "updatedAtMillis": 1000
                }
              ],
              "settings": {
                "autoCheckUpdateOnLaunch": true,
                "mapColorVisitedRegions": true
              }
            }
        """.trimIndent()

        val json = Json { ignoreUnknownKeys = true }
        val db = json.decodeFromString<PinLogDatabase>(legacyJson)

        assertEquals(1, db.logs.size)
        assertNull(db.logs.first().mediaItems.first().sourceMediaKey)
        assertEquals(false, db.settings.autoScan.enabled)
        assertEquals(AutoScanFrequency.DAILY, db.settings.autoScan.frequency)
        assertEquals(AutoScanLookback.DAYS_30, db.settings.autoScan.lookback)
        assertEquals(21, db.settings.autoScan.hourOfDay)
        assertEquals(10, db.settings.autoScan.maxMediaPerLog)
    }
}
