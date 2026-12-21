package com.kkubunge.pinlog.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.KoreaRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class ResolvedRegionResult(
    val region: KoreaRegion?,
    val suggestedPlaceTitle: String,
    val fullAddress: String,
    val isKorea: Boolean,
)

/**
 * GPS 위도·경도를 대한민국 시/군 행정구역과 추천 장소명으로 변환한다.
 * 1) 오프라인 시·군 경계 폴리곤 매칭 (즉시 & 무네트워크 보장)
 * 2) Android Geocoder & OpenStreetMap Nominatim으로 세부 장소명·교차 검증
 */
class KoreaRegionResolver(
    private val context: Context,
    private val catalog: KoreaMapCatalog = KoreaMapCatalog.getInstance(context),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    suspend fun resolve(latitude: Double, longitude: Double): ResolvedRegionResult {
        val isKoreaBounds = catalog.isLikelyInKorea(latitude, longitude)
        val offlineRegion = catalog.findByPointOffline(latitude, longitude)

        if (!isKoreaBounds && offlineRegion == null) {
            return ResolvedRegionResult(
                region = null,
                suggestedPlaceTitle = "",
                fullAddress = String.format(Locale.US, "%.4f, %.4f", latitude, longitude),
                isKorea = false,
            )
        }

        // 온라인 역지오코딩(Android Geocoder 우선, 실패 시 Nominatim 보조)
        val geocoderAddr = if (Geocoder.isPresent()) {
            withTimeoutOrNull(3000L) { fetchGeocoderAddress(latitude, longitude) }
        } else {
            null
        }

        val geocoderRegion = geocoderAddr?.let { addr ->
            catalog.resolveFromAddressStrings(
                adminArea = addr.adminArea,
                locality = addr.locality,
                subAdminArea = addr.subAdminArea,
                thoroughfare = addr.thoroughfare,
                fullAddress = addr.getAddressLine(0),
            )
        }

        val nominatim = if (geocoderAddr == null) {
            withTimeoutOrNull(3000L) { fetchNominatim(latitude, longitude) }
        } else {
            null
        }

        val finalRegion = offlineRegion ?: geocoderRegion ?: nominatim?.region

        val suggestedTitle = when {
            geocoderAddr != null -> buildPlaceHintFromAddress(geocoderAddr, finalRegion)
            nominatim != null -> nominatim.placeHint
            else -> ""
        }

        val fullAddr = geocoderAddr?.getAddressLine(0)
            ?.replace("대한민국", "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: nominatim?.displayName.orEmpty()

        return ResolvedRegionResult(
            region = finalRegion,
            suggestedPlaceTitle = suggestedTitle,
            fullAddress = fullAddr,
            isKorea = finalRegion != null || isKoreaBounds,
        )
    }

    /**
     * 자동 스캔 등 백그라운드 작업용 장소명 보강.
     * Nominatim 호출 없이 Android Geocoder만 짧은 타임아웃(2.5초)으로 시도한다.
     */
    suspend fun resolvePlaceHintOfflineSafe(
        latitude: Double,
        longitude: Double,
        region: KoreaRegion?,
    ): String {
        if (!Geocoder.isPresent()) return ""
        val addr = withTimeoutOrNull(2500L) { fetchGeocoderAddress(latitude, longitude) } ?: return ""
        return buildPlaceHintFromAddress(addr, region)
    }

    private fun buildPlaceHintFromAddress(addr: Address, region: KoreaRegion?): String {
        val feature = addr.featureName.orEmpty().trim()
        val dong = addr.subLocality.orEmpty().trim()
        val road = addr.thoroughfare.orEmpty().trim()
        val city = region?.cityName.orEmpty()

        val isFeatureUseful = feature.isNotBlank() &&
            !feature.all { it.isDigit() || it == '-' } &&
            feature != city &&
            feature != addr.adminArea &&
            feature != addr.locality

        return when {
            isFeatureUseful && dong.isNotBlank() && feature != dong -> "$dong $feature"
            isFeatureUseful -> feature
            dong.isNotBlank() && road.isNotBlank() -> "$dong $road"
            dong.isNotBlank() -> dong
            road.isNotBlank() -> road
            else -> ""
        }.take(36)
    }

    private suspend fun fetchGeocoderAddress(lat: Double, lng: Double): Address? {
        val geocoder = Geocoder(context, Locale.KOREAN)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }.getOrNull()
            }
        }
    }

    private data class NominatimResult(
        val region: KoreaRegion?,
        val placeHint: String,
        val displayName: String,
    )

    private suspend fun fetchNominatim(lat: Double, lng: Double): NominatimResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = String.format(
                    Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f&zoom=16&addressdetails=1&accept-language=ko",
                    lat,
                    lng,
                )
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "PinLogAndroid/1.0 (https://github.com/kkubunge/PinLog)")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string() ?: return@use null
                    val obj = json.parseToJsonElement(raw).jsonObject
                    val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val displayName = obj["display_name"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val addr = obj["address"]?.jsonObject

                    val province = addr?.get("province")?.jsonPrimitive?.content
                        ?: addr?.get("state")?.jsonPrimitive?.content
                    val city = addr?.get("city")?.jsonPrimitive?.content
                        ?: addr?.get("county")?.jsonPrimitive?.content
                        ?: addr?.get("town")?.jsonPrimitive?.content
                    val borough = addr?.get("borough")?.jsonPrimitive?.content
                        ?: addr?.get("suburb")?.jsonPrimitive?.content

                    val region = catalog.resolveFromAddressStrings(
                        adminArea = province,
                        locality = city,
                        subAdminArea = borough,
                        fullAddress = displayName,
                    )
                    val hint = name.takeIf { it.isNotBlank() && it != city && it != province }
                        ?: borough.orEmpty()
                    NominatimResult(region = region, placeHint = hint, displayName = displayName)
                }
            }.getOrNull()
        }
}
