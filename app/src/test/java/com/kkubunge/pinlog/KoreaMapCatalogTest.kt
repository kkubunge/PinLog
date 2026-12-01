package com.kkubunge.pinlog

import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.CustomRegion
import com.kkubunge.pinlog.model.RegionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class KoreaMapCatalogTest {

    private lateinit var catalog: KoreaMapCatalog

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

    @Test
    fun loadsAllProvincesAndRegions() {
        assertEquals(17, catalog.provinces.size)
        assertTrue(catalog.regions.size >= 160)
    }

    @Test
    fun resolvesCoordinatesOfflineIntoCityOrCounty() {
        assertEquals("서울특별시", catalog.findByPointOffline(37.5665, 126.9780)?.cityName)
        assertEquals("부산광역시", catalog.findByPointOffline(35.1587, 129.1604)?.cityName)
        assertEquals("기장군", catalog.findByPointOffline(35.2446, 129.2224)?.cityName)
        assertEquals("강릉시", catalog.findByPointOffline(37.7956, 128.8965)?.cityName)
        assertEquals("제주도", catalog.findByPointOffline(33.4584, 126.9425)?.cityName)
        assertEquals("제주도", catalog.findByPointOffline(33.4996, 126.5312)?.cityName)
        assertEquals("강화도", catalog.findByPointOffline(37.7465, 126.4881)?.cityName)
        assertEquals("울릉도", catalog.findByPointOffline(37.4844, 130.9057)?.cityName)
        assertEquals("수원시", catalog.findByPointOffline(37.2871, 127.0119)?.cityName)
        assertEquals("창원시", catalog.findByPointOffline(35.1469, 128.6596)?.cityName)
        assertEquals("군위군", catalog.findByPointOffline(36.2428, 128.5728)?.cityName)
        assertNull(catalog.findByPointOffline(35.6762, 139.6503)) // 도쿄(해외)
    }

    @Test
    fun resolvesIslandsAndMountainsSeparatelyFromCities() {
        val guleop = catalog.findByPointOffline(37.1945, 125.9950) // 인천 굴업도
        assertEquals("굴업도", guleop?.cityName)
        assertEquals(RegionCategory.ISLAND, guleop?.category)

        val seonjaryeong = catalog.findByPointOffline(37.7010, 128.7515) // 대관령 선자령
        assertEquals("선자령", seonjaryeong?.cityName)
        assertEquals(RegionCategory.MOUNTAIN, seonjaryeong?.category)

        val muuui = catalog.findByPointOffline(37.3860, 126.4160) // 인천 무의도 하나개해수욕장
        assertEquals("무의도", muuui?.cityName)
        assertEquals(RegionCategory.ISLAND, muuui?.category)

        val udo = catalog.findByPointOffline(33.5050, 126.9530) // 제주 우도
        assertEquals("우도", udo?.cityName)
        assertEquals(RegionCategory.ISLAND, udo?.category)

        val seorak = catalog.findByPointOffline(38.1194, 128.4655) // 설악산 대청봉
        assertEquals("설악산", seorak?.cityName)
        assertEquals(RegionCategory.MOUNTAIN, seorak?.category)

        val halla = catalog.findByPointOffline(33.3617, 126.5292) // 한라산 백록담
        assertEquals("한라산", halla?.cityName)
        assertEquals(RegionCategory.MOUNTAIN, halla?.category)

        val bukhan = catalog.findByPointOffline(37.6587, 126.9779) // 북한산 백운대
        assertEquals("북한산", bukhan?.cityName)
        assertEquals(RegionCategory.MOUNTAIN, bukhan?.category)

        val muuuiAddr = catalog.resolveFromAddressStrings(
            adminArea = "인천광역시",
            locality = "중구",
            thoroughfare = "무의동",
        )
        assertEquals("무의도", muuuiAddr?.cityName)
    }

    @Test
    fun resolvesKoreanAddressStringsCorrectly() {
        val seongnam = catalog.resolveFromAddressStrings(
            adminArea = "경기도",
            locality = "성남시",
            subAdminArea = "분당구",
        )
        assertNotNull(seongnam)
        assertEquals("성남시", seongnam?.cityName)

        val seogwipoAsJeju = catalog.resolveFromAddressStrings(
            adminArea = "제주특별자치도",
            locality = "서귀포시",
        )
        assertEquals("39000", seogwipoAsJeju?.id)
        assertEquals("제주도", seogwipoAsJeju?.cityName)

        val ganghwaIsland = catalog.resolveFromAddressStrings(
            adminArea = "인천광역시",
            locality = "강화군",
        )
        assertEquals("강화도", ganghwaIsland?.cityName)

        val geojeIsland = catalog.resolveFromAddressStrings(
            adminArea = "경상남도",
            locality = "거제시",
        )
        assertEquals("거제도", geojeIsland?.cityName)

        val gangwonGoseong = catalog.resolveFromAddressStrings(
            adminArea = "강원특별자치도",
            locality = "고성군",
        )
        assertEquals("32400", gangwonGoseong?.id)

        val gyeongnamGoseong = catalog.resolveFromAddressStrings(
            adminArea = "경상남도",
            locality = "고성군",
        )
        assertEquals("38340", gyeongnamGoseong?.id)

        val gyeonggiGwangju = catalog.resolveFromAddressStrings(
            adminArea = "경기도",
            locality = "광주시",
        )
        assertEquals("31250", gyeonggiGwangju?.id)

        val gwangjuMetro = catalog.resolveFromAddressStrings(
            adminArea = "광주광역시",
            locality = "서구",
        )
        assertEquals("24000", gwangjuMetro?.id)

        val legacyGunwi = catalog.resolveFromAddressStrings(
            adminArea = "경상북도",
            locality = "군위군",
        )
        assertEquals("22320", legacyGunwi?.id)
    }

    @Test
    fun supportsUserCustomRegionsInCatalogAndOfflineGps() {
        val custom = CustomRegion(
            id = "CUSTOM_WONJEOK",
            category = RegionCategory.MOUNTAIN,
            provinceCode = "23",
            name = "원적산",
            latitude = 37.5030,
            longitude = 126.7010,
            radiusKm = 2.0,
        )
        catalog.setCustomRegions(listOf(custom))

        val byId = catalog.findById("CUSTOM_WONJEOK")
        assertNotNull(byId)
        assertEquals("원적산", byId?.cityName)
        assertEquals(RegionCategory.MOUNTAIN, byId?.category)

        val byGps = catalog.findByPointOffline(37.5035, 126.7015)
        assertEquals("원적산", byGps?.cityName)

        assertTrue(catalog.searchRegions("원적산").any { it.id == "CUSTOM_WONJEOK" })
    }
}
