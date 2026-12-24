package com.kkubunge.pinlog.data

import android.content.Context
import com.kkubunge.pinlog.model.CustomRegion
import com.kkubunge.pinlog.model.KoreaProvince
import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.LatLngPoint
import com.kkubunge.pinlog.model.RegionCategory
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
private data class ProvincesAssetRoot(
    val provinces: List<ProvinceAssetDto>,
)

@Serializable
private data class ProvinceAssetDto(
    val code: String,
    val name: String,
    val shortName: String,
    val centerLat: Double,
    val centerLng: Double,
    val polygons: List<List<List<Double>>>,
)

@Serializable
private data class RegionsAssetRoot(
    val regions: List<RegionAssetDto>,
)

@Serializable
private data class RegionAssetDto(
    val id: String,
    val category: String = "SI_GUN",
    val provinceCode: String,
    val provinceName: String,
    val provinceShort: String,
    val cityName: String,
    val shortLabel: String,
    val displayName: String,
    val centerLat: Double,
    val centerLng: Double,
    val radiusKm: Double = 0.0,
    val aliases: List<String> = emptyList(),
    val polygons: List<List<List<Double>>> = emptyList(),
)

/**
 * 대한민국 17개 시·도 일러스트 지도 폴리곤 및 377개 지역(시·군 159 / 대형 섬 7 / 개별 섬 96 / 명산 115) 마스터 카탈로그.
 * 사용자가 직접 추가한 `CustomRegion`은 [setCustomRegions]로 런타임에 합쳐진다.
 */
class KoreaMapCatalog private constructor(
    val provinces: List<KoreaProvince>,
    private val baseRegions: List<KoreaRegion>,
) {
    private val provinceByCode: Map<String, KoreaProvince> = provinces.associateBy { it.code }

    @Volatile
    private var _regions: List<KoreaRegion> = baseRegions

    @Volatile
    private var regionById: Map<String, KoreaRegion> = baseRegions.associateBy { it.id }

    val regions: List<KoreaRegion>
        get() = _regions

    fun setCustomRegions(customs: List<CustomRegion>) {
        val mapped = customs.mapNotNull { c ->
            val prov = provinceByCode[c.provinceCode] ?: return@mapNotNull null
            val display = when (c.category) {
                RegionCategory.SI_GUN -> "${prov.shortName} · ${c.name}"
                RegionCategory.ISLAND -> "${c.name} (섬 · ${prov.shortName})"
                RegionCategory.MOUNTAIN -> "${c.name} (산 · ${prov.shortName})"
            }
            KoreaRegion(
                id = c.id,
                category = c.category,
                provinceCode = prov.code,
                provinceName = prov.name,
                provinceShort = prov.shortName,
                cityName = c.name,
                shortLabel = c.name,
                displayName = display,
                centerLat = c.latitude,
                centerLng = c.longitude,
                radiusKm = c.radiusKm.coerceAtLeast(1.5),
                aliases = listOf(c.name),
                polygons = emptyList(),
            )
        }
        val merged = baseRegions + mapped
        _regions = merged
        regionById = merged.associateBy { it.id }
    }

    fun findProvinceByCode(code: String): KoreaProvince? = provinceByCode[code]

    fun findById(regionId: String): KoreaRegion? = regionById[regionId]

    fun searchRegions(query: String): List<KoreaRegion> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return regions
        return regions.filter { region ->
            region.cityName.lowercase().contains(q) ||
                region.provinceName.lowercase().contains(q) ||
                region.provinceShort.lowercase().contains(q) ||
                region.displayName.lowercase().contains(q) ||
                region.aliases.any { it.lowercase().contains(q) }
        }
    }

    /**
     * 위도·경도가 대한민국 대략적인 영역 안에 있는지 판별한다.
     */
    fun isLikelyInKorea(lat: Double, lng: Double): Boolean {
        return lat in 32.5..39.0 && lng in 124.0..132.5
    }

    /**
     * 네트워크 없이 내장 섬·산 반경 및 시·군 폴리곤(Point-in-Polygon)으로 지역을 추론한다.
     * 우선순위: 1) 개별 섬(무의도·우도·대부도 등) -> 2) 주요 명산(설악산·한라산·북한산 등) -> 3) 시·군 및 대형 섬 폴리곤
     */
    fun findByPointOffline(lat: Double, lng: Double): KoreaRegion? {
        if (!isLikelyInKorea(lat, lng)) return null

        // 1순위: 반경 기반 개별 섬(ISLAND)
        val matchedIsland = regions
            .filter { it.category == RegionCategory.ISLAND && it.radiusKm > 0.0 }
            .map { it to haversineKm(lat, lng, it.centerLat, it.centerLng) }
            .filter { (region, dist) -> dist <= region.radiusKm }
            .minByOrNull { it.second }
            ?.first
        if (matchedIsland != null) return matchedIsland

        // 2순위: 반경 기반 주요 명산(MOUNTAIN)
        val matchedMountain = regions
            .filter { it.category == RegionCategory.MOUNTAIN && it.radiusKm > 0.0 }
            .map { it to haversineKm(lat, lng, it.centerLat, it.centerLng) }
            .filter { (region, dist) -> dist <= region.radiusKm }
            .minByOrNull { it.second }
            ?.first
        if (matchedMountain != null) return matchedMountain

        // 3순위: 시·군 및 대형 섬(제주도·울릉도·거제도 등) 폴리곤 내부 포함 여부
        val polygonRegions = regions.filter { it.polygons.isNotEmpty() }
        for (region in polygonRegions) {
            for (ring in region.polygons) {
                if (isPointInPolygon(lat, lng, ring)) {
                    return region
                }
            }
        }

        // 4순위: 해안선·방파제·단순화 폴리곤 경계 오차 보정 (가장 가까운 폴리곤 꼭짓점 기준 25km 이내)
        var bestByVertex: KoreaRegion? = null
        var bestVertexDistKm = Double.MAX_VALUE
        for (region in polygonRegions) {
            for (ring in region.polygons) {
                for (pt in ring) {
                    val dist = haversineKm(lat, lng, pt.lat, pt.lng)
                    if (dist < bestVertexDistKm) {
                        bestVertexDistKm = dist
                        bestByVertex = region
                    }
                }
            }
        }
        if (bestByVertex != null && bestVertexDistKm <= 25.0) {
            return bestByVertex
        }

        // 5순위: 중심 좌표 최단 거리 (35km 이내)
        val nearest = polygonRegions.minByOrNull { haversineKm(lat, lng, it.centerLat, it.centerLng) } ?: return null
        val distCenter = haversineKm(lat, lng, nearest.centerLat, nearest.centerLng)
        return if (distCenter <= 35.0) nearest else null
    }

    /**
     * 역지오코딩으로 얻은 한국어 행정구역 문자열을 정규화된 시/군 마스터 항목으로 변환한다.
     */
    fun resolveFromAddressStrings(
        adminArea: String? = null,
        locality: String? = null,
        subAdminArea: String? = null,
        thoroughfare: String? = null,
        fullAddress: String? = null,
    ): KoreaRegion? {
        val rawCombined = listOfNotNull(adminArea, locality, subAdminArea, thoroughfare, fullAddress)
            .joinToString(" ")
            .replace(",", " ")
            .trim()
        if (rawCombined.isBlank()) return null

        // 0순위: 주소에 개별 섬(무의도·대부도·영흥도·우도 등)이나 명산 이름이 명시된 경우 우선 매칭
        val spotMatch = regions
            .filter { it.radiusKm > 0.0 }
            .firstOrNull { spot ->
                rawCombined.contains(spot.cityName) ||
                    spot.aliases.any { alias -> alias.length >= 2 && rawCombined.contains(alias) }
            }
        if (spotMatch != null) return spotMatch

        val normProvinceCode = detectProvinceCode(adminArea.orEmpty(), rawCombined)

        // 1. 시/도 범위가 좁혀진 경우 해당 시/도 내에서 먼저 정밀 매칭 (특히 광역시 내 '군' 우선 검사)
        if (normProvinceCode != null) {
            val candidates = regions.filter { it.provinceCode == normProvinceCode }
            // 광역시 소속 '군' (예: 기장군, 강화군, 옹진군, 달성군, 군위군, 울주군) 우선 검사
            val gunMatch = candidates
                .filter { it.cityName.endsWith("군") }
                .firstOrNull { region ->
                    matchesCityOrAlias(region, locality, subAdminArea, rawCombined)
                }
            if (gunMatch != null) return gunMatch

            // 일반 시/군 매칭
            val directMatch = candidates.firstOrNull { region ->
                !region.id.endsWith("000") && matchesCityOrAlias(region, locality, subAdminArea, rawCombined)
            }
            if (directMatch != null) return directMatch

            // 특별시/광역시 자체 반환 (서울, 부산, 대구, 인천, 광주, 대전, 울산, 세종)
            val metroSelf = candidates.firstOrNull { it.id.endsWith("000") || it.id == "29010" }
            if (metroSelf != null) return metroSelf
        }

        // 2. 옛 군위군 주소(경상북도 군위군 -> 대구광역시 군위군) 예외 처리
        if (rawCombined.contains("군위군") || rawCombined.contains("군위")) {
            findById("22320")?.let { return it }
        }

        // 3. 시/도 정보 없이 시/군 이름만 있는 경우 전체 검색 (고유 시/군명 우선)
        val tokens = listOfNotNull(locality, subAdminArea)
            .flatMap { it.split(" ", "\t") }
            .map { it.trim() }
            .filter { it.isNotBlank() }

        for (token in tokens) {
            val clean = stripGuFromCity(token)
            val matched = regions.filter {
                it.cityName == clean || it.cityName == token || it.aliases.any { a -> a == token }
            }
            if (matched.size == 1) return matched.first()
        }

        return regions.firstOrNull { region ->
            !region.id.endsWith("000") &&
                (rawCombined.contains(region.cityName) || region.aliases.any { rawCombined.contains(it) })
        }
    }

    private fun matchesCityOrAlias(
        region: KoreaRegion,
        locality: String?,
        subAdminArea: String?,
        rawCombined: String,
    ): Boolean {
        val city = region.cityName
        val cityNoSuffix = city.removeSuffix("시").removeSuffix("군")
        val fields = listOfNotNull(locality, subAdminArea)
        for (f in fields) {
            val trimmed = f.trim()
            if (trimmed.isBlank()) continue
            val stripped = stripGuFromCity(trimmed)
            if (stripped == city || trimmed == city) return true
            if (cityNoSuffix.length >= 2 && trimmed == cityNoSuffix) return true
            if (region.aliases.any { trimmed.contains(it) }) return true
        }
        if (rawCombined.contains(city)) return true
        if (region.aliases.any { it.length >= 3 && rawCombined.contains(it) }) return true
        return false
    }

    private fun stripGuFromCity(name: String): String {
        val siIdx = name.indexOf('시')
        return if (siIdx > 0 && name.endsWith("구")) {
            name.substring(0, siIdx + 1)
        } else {
            name
        }
    }

    private fun detectProvinceCode(adminArea: String, fullText: String): String? {
        val target = adminArea.ifBlank { fullText }
        // 옛 경상북도 군위군 주소 보정
        if (fullText.contains("군위군")) return "22"

        val checks = listOf(
            "11" to listOf("서울특별시", "서울시", "서울"),
            "21" to listOf("부산광역시", "부산시", "부산"),
            "22" to listOf("대구광역시", "대구시", "대구"),
            "23" to listOf("인천광역시", "인천시", "인천"),
            "24" to listOf("광주광역시"),
            "25" to listOf("대전광역시", "대전시", "대전"),
            "26" to listOf("울산광역시", "울산시", "울산"),
            "29" to listOf("세종특별자치시", "세종시", "세종"),
            "31" to listOf("경기도", "경기"),
            "32" to listOf("강원특별자치도", "강원도", "강원"),
            "33" to listOf("충청북도", "충북"),
            "34" to listOf("충청남도", "충남"),
            "35" to listOf("전북특별자치도", "전라북도", "전북"),
            "36" to listOf("전라남도", "전남"),
            "37" to listOf("경상북도", "경북"),
            "38" to listOf("경상남도", "경남"),
            "39" to listOf("제주특별자치도", "제주도", "제주"),
        )
        for ((code, keywords) in checks) {
            if (keywords.any { target.contains(it) }) return code
        }
        // adminArea에서 못 찾았을 때 fullText 앞부분 기준 재탐색 ("경기도 광주시" vs "광주광역시" 구분)
        if (fullText.contains("광주광역시")) return "24"
        if (fullText.contains("경기도")) return "31"
        for ((code, keywords) in checks) {
            if (keywords.any { fullText.contains(it) }) return code
        }
        return null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        @Volatile
        private var cachedInstance: KoreaMapCatalog? = null

        fun getInstance(context: Context): KoreaMapCatalog {
            cachedInstance?.let { return it }
            synchronized(this) {
                cachedInstance?.let { return it }
                val loaded = context.assets.open("korea_map_provinces.json").use { pStream ->
                    context.assets.open("korea_regions.json").use { rStream ->
                        fromStreams(pStream, rStream)
                    }
                }
                cachedInstance = loaded
                return loaded
            }
        }

        fun fromStreams(provincesStream: InputStream, regionsStream: InputStream): KoreaMapCatalog {
            val provRaw = provincesStream.bufferedReader(Charsets.UTF_8).readText()
            val regRaw = regionsStream.bufferedReader(Charsets.UTF_8).readText()

            val provRoot = json.decodeFromString<ProvincesAssetRoot>(provRaw)
            val regRoot = json.decodeFromString<RegionsAssetRoot>(regRaw)

            val provinces = provRoot.provinces.map { dto ->
                KoreaProvince(
                    code = dto.code,
                    name = dto.name,
                    shortName = dto.shortName,
                    centerLat = dto.centerLat,
                    centerLng = dto.centerLng,
                    polygons = dto.polygons.map { ring ->
                        ring.map { pt -> LatLngPoint(lat = pt[1], lng = pt[0]) }
                    },
                )
            }
            val regions = regRoot.regions.map { dto ->
                val cat = when (dto.category) {
                    "ISLAND" -> RegionCategory.ISLAND
                    "MOUNTAIN" -> RegionCategory.MOUNTAIN
                    else -> RegionCategory.SI_GUN
                }
                KoreaRegion(
                    id = dto.id,
                    category = cat,
                    provinceCode = dto.provinceCode,
                    provinceName = dto.provinceName,
                    provinceShort = dto.provinceShort,
                    cityName = dto.cityName,
                    shortLabel = dto.shortLabel,
                    displayName = dto.displayName,
                    centerLat = dto.centerLat,
                    centerLng = dto.centerLng,
                    radiusKm = dto.radiusKm,
                    aliases = dto.aliases,
                    polygons = dto.polygons.map { ring ->
                        ring.map { pt -> LatLngPoint(lat = pt[1], lng = pt[0]) }
                    },
                )
            }
            return KoreaMapCatalog(provinces = provinces, baseRegions = regions)
        }

        internal fun isPointInPolygon(lat: Double, lng: Double, ring: List<LatLngPoint>): Boolean {
            if (ring.size < 3) return false
            var inside = false
            var j = ring.lastIndex
            for (i in ring.indices) {
                val xi = ring[i].lng
                val yi = ring[i].lat
                val xj = ring[j].lng
                val yj = ring[j].lat
                val denom = if (yj - yi != 0.0) (yj - yi) else 1e-12
                val intersect = ((yi > lat) != (yj > lat)) &&
                    (lng < (xj - xi) * (lat - yi) / denom + xi)
                if (intersect) inside = !inside
                j = i
            }
            return inside
        }

        internal fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLng / 2) * sin(dLng / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}
