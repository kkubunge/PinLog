package com.kkubunge.pinlog.location

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.kkubunge.pinlog.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ExtractedMediaMetadata(
    val mediaType: MediaType,
    val latitude: Double?,
    val longitude: Double?,
    val takenAtMillis: Long?,
    val durationMs: Long?,
)

/**
 * 사진(EXIF) 및 동영상(MediaMetadataRetriever)에서 GPS 위도·경도와 촬영 날짜를 추출한다.
 */
object MediaMetadataExtractor {

    suspend fun extract(context: Context, uri: Uri, hintType: MediaType? = null): ExtractedMediaMetadata =
        withContext(Dispatchers.IO) {
            val resolvedType = hintType ?: detectMediaType(context, uri)
            val targetUri = resolveOriginalMediaUri(context, uri)

            if (resolvedType == MediaType.VIDEO) {
                extractVideoMetadata(context, targetUri, fallbackUri = uri)
            } else {
                extractImageMetadata(context, targetUri, fallbackUri = uri)
            }
        }

    fun detectMediaType(context: Context, uri: Uri): MediaType {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        if (mime.startsWith("video/")) return MediaType.VIDEO
        val path = uri.toString().lowercase()
        if (path.endsWith(".mp4") || path.endsWith(".mov") || path.endsWith(".3gp") || path.endsWith(".mkv")) {
            return MediaType.VIDEO
        }
        return MediaType.IMAGE
    }

    private fun resolveOriginalMediaUri(context: Context, uri: Uri): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            val authority = uri.authority.orEmpty()
            if (authority == MediaStore.AUTHORITY || authority.contains("media")) {
                return runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
            }
        }
        return uri
    }

    private fun extractImageMetadata(context: Context, primaryUri: Uri, fallbackUri: Uri): ExtractedMediaMetadata {
        val uris = if (primaryUri != fallbackUri) listOf(primaryUri, fallbackUri) else listOf(primaryUri)
        for (u in uris) {
            val result = runCatching {
                context.contentResolver.openInputStream(u)?.use { input ->
                    val exif = ExifInterface(input)
                    val latLong = exif.latLong
                    val lat = latLong?.getOrNull(0)?.takeIf { isValidCoord(it, latLong.getOrNull(1)) }
                    val lng = latLong?.getOrNull(1)?.takeIf { isValidCoord(latLong.getOrNull(0), it) }
                    val dateStr = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    val takenAt = parseExifDateMillis(dateStr)
                    ExtractedMediaMetadata(
                        mediaType = MediaType.IMAGE,
                        latitude = lat,
                        longitude = lng,
                        takenAtMillis = takenAt,
                        durationMs = null,
                    )
                }
            }.getOrNull()
            if (result != null && (result.latitude != null || result.takenAtMillis != null)) {
                return result
            }
        }
        return ExtractedMediaMetadata(MediaType.IMAGE, null, null, null, null)
    }

    private fun extractVideoMetadata(context: Context, primaryUri: Uri, fallbackUri: Uri): ExtractedMediaMetadata {
        val uris = if (primaryUri != fallbackUri) listOf(primaryUri, fallbackUri) else listOf(primaryUri)
        for (u in uris) {
            val retriever = MediaMetadataRetriever()
            val result = try {
                retriever.setDataSource(context, u)
                val locStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                val dateStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)

                val coords = parseIso6709Location(locStr)
                val takenAt = parseVideoDateMillis(dateStr)
                val durationMs = durStr?.toLongOrNull()

                ExtractedMediaMetadata(
                    mediaType = MediaType.VIDEO,
                    latitude = coords?.first,
                    longitude = coords?.second,
                    takenAtMillis = takenAt,
                    durationMs = durationMs,
                )
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
            if (result != null && (result.latitude != null || result.takenAtMillis != null || result.durationMs != null)) {
                return result
            }
        }
        return ExtractedMediaMetadata(MediaType.VIDEO, null, null, null, null)
    }

    companion object {
        private val iso6709Regex = Regex("""^\s*([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")

        internal fun isValidCoord(lat: Double?, lng: Double?): Boolean {
            if (lat == null || lng == null) return false
            if (lat.isNaN() || lng.isNaN()) return false
            if (lat == 0.0 && lng == 0.0) return false
            return lat in -90.0..90.0 && lng in -180.0..180.0
        }

        /**
         * 동영상 메타데이터의 ISO 6709 위치 문자열(예: "+37.7956+128.8965/")을 파싱한다.
         */
        internal fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
            if (raw.isNullOrBlank()) return null
            val match = iso6709Regex.find(raw) ?: return null
            val lat = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
            val lng = match.groupValues.getOrNull(2)?.toDoubleOrNull() ?: return null
            return if (isValidCoord(lat, lng)) lat to lng else null
        }

        internal fun parseExifDateMillis(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val formats = listOf("yyyy:MM:dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy:MM:dd")
            for (pattern in formats) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("Asia/Seoul")
                    }.parse(raw.trim())
                }.getOrNull()
                if (parsed != null) return parsed.time
            }
            return null
        }

        internal fun parseVideoDateMillis(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val clean = raw.trim()
            val utcFormats = listOf("yyyyMMdd'T'HHmmss.SSS'Z'", "yyyyMMdd'T'HHmmss'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")
            for (pattern in utcFormats) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(clean)
                }.getOrNull()
                if (parsed != null) return parsed.time
            }
            val localFormats = listOf("yyyyMMdd'T'HHmmss", "yyyy-MM-dd HH:mm:ss", "yyyy MM dd")
            for (pattern in localFormats) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("Asia/Seoul")
                    }.parse(clean)
                }.getOrNull()
                if (parsed != null) return parsed.time
            }
            return null
        }

        fun formatEpochToDateString(millis: Long): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
                timeZone = TimeZone.getTimeZone("Asia/Seoul")
            }.format(Date(millis))
        }
    }
}
