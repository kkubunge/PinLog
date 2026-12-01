package com.kkubunge.pinlog.location

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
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
 * Android 10~15 Photo Picker가 개인정보 보호로 GPS를 제거하는 경우,
 * MediaStore 원본 URI를 역추적하여 `MediaStore.setRequireOriginal`로 원본 GPS를 복원한다.
 */
object MediaMetadataExtractor {

    suspend fun extract(context: Context, uri: Uri, hintType: MediaType? = null): ExtractedMediaMetadata =
        withContext(Dispatchers.IO) {
            val resolvedType = hintType ?: detectMediaType(context, uri)
            val candidateUris = buildCandidateUris(context, uri, resolvedType)

            var bestLat: Double? = null
            var bestLng: Double? = null
            var bestTakenAt: Long? = null
            var bestDuration: Long? = null

            for (cand in candidateUris) {
                val meta = if (resolvedType == MediaType.VIDEO) {
                    extractVideoMetadataOnce(context, cand)
                } else {
                    extractImageMetadataOnce(context, cand)
                }
                if (bestLat == null && meta.latitude != null && meta.longitude != null) {
                    bestLat = meta.latitude
                    bestLng = meta.longitude
                }
                if (bestTakenAt == null && meta.takenAtMillis != null) {
                    bestTakenAt = meta.takenAtMillis
                }
                if (bestDuration == null && meta.durationMs != null) {
                    bestDuration = meta.durationMs
                }
                if (bestLat != null && bestTakenAt != null) {
                    break
                }
            }

            ExtractedMediaMetadata(
                mediaType = resolvedType,
                latitude = bestLat,
                longitude = bestLng,
                takenAtMillis = bestTakenAt,
                durationMs = bestDuration,
            )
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

    /**
     * Photo Picker / Documents / MediaStore URI로부터 원본 GPS가 살아있는 후보 URI 목록을 구성한다.
     */
    private fun buildCandidateUris(context: Context, uri: Uri, type: MediaType): List<Uri> {
        val list = LinkedHashSet<Uri>()

        // 1. 이미 MediaStore URI인 경우 setRequireOriginal을 최우선 시도
        if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
            val path = uri.path.orEmpty()
            if (!path.contains("picker")) {
                list.add(requireOriginalIfSupported(uri))
            }
        }

        // 2. Photo Picker 또는 DocumentsProvider URI에서 실제 MediaStore ID 추출 시도
        extractMediaStoreId(uri)?.let { mediaId ->
            val base = if (type == MediaType.VIDEO) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val directMediaUri = ContentUris.withAppendedId(base, mediaId)
            list.add(requireOriginalIfSupported(directMediaUri))
            list.add(directMediaUri)
        }

        // 3. 원본 URI 자체 시도
        list.add(requireOriginalIfSupported(uri))
        list.add(uri)

        // 4. 파일명 + 크기 기반으로 MediaStore 원본 항목 역추적
        lookupOriginalByNameAndSize(context, uri, type)?.let { matchedUri ->
            list.add(requireOriginalIfSupported(matchedUri))
            list.add(matchedUri)
        }

        return list.toList()
    }

    private fun requireOriginalIfSupported(uri: Uri): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            return runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        }
        return uri
    }

    internal fun extractMediaStoreId(uri: Uri): Long? {
        val uriStr = uri.toString()
        // 예: content://media/picker/0/com.android.providers.media.photopicker/media/1000012345
        // 예: content://media/picker_get_content/0/.../media/1000012345
        val lastSeg = uri.lastPathSegment.orEmpty()
        if (lastSeg.all { it.isDigit() } && lastSeg.isNotEmpty()) {
            return lastSeg.toLongOrNull()
        }
        // 예: content://com.android.providers.media.documents/document/image:12345
        if (uriStr.contains("media.documents")) {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty()
            val afterColon = docId.substringAfter(':', "")
            if (afterColon.all { it.isDigit() } && afterColon.isNotEmpty()) {
                return afterColon.toLongOrNull()
            }
        }
        return null
    }

    private fun lookupOriginalByNameAndSize(context: Context, uri: Uri, type: MediaType): Uri? {
        var displayName: String? = null
        var fileSize: Long? = null
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileSize = c.getLong(sizeIdx)
                }
            }
        }

        val name = displayName?.takeIf { it.isNotBlank() } ?: return null
        val collection = if (type == MediaType.VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        return runCatching {
            val selection: String
            val selectionArgs: Array<String>
            if (fileSize != null && fileSize!! > 0L) {
                selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?"
                selectionArgs = arrayOf(name, fileSize.toString())
            } else {
                selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                selectionArgs = arrayOf(name)
            }
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    ContentUris.withAppendedId(collection, id)
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun extractImageMetadataOnce(context: Context, targetUri: Uri): ExtractedMediaMetadata {
        return runCatching {
            context.contentResolver.openInputStream(targetUri)?.use { input ->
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
        }.getOrNull() ?: ExtractedMediaMetadata(MediaType.IMAGE, null, null, null, null)
    }

    private fun extractVideoMetadataOnce(context: Context, targetUri: Uri): ExtractedMediaMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, targetUri)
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
            ExtractedMediaMetadata(MediaType.VIDEO, null, null, null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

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
