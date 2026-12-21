package com.kkubunge.pinlog.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.kkubunge.pinlog.location.MediaMetadataExtractor
import com.kkubunge.pinlog.model.CustomRegion
import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.PinLogDatabase
import com.kkubunge.pinlog.model.PinLogSettings
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.util.TravelLogMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 여행 기록 JSON 데이터베이스와 내부 미디어 파일(사진/동영상)을 영속 관리하는 저장소.
 */
class PinLogRepository(
    private val appContext: Context,
    val catalog: KoreaMapCatalog = KoreaMapCatalog.getInstance(appContext),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val dbFile: File = File(appContext.filesDir, "pinlog_data.json")
    val mediaDir: File = File(appContext.filesDir, "media").apply { mkdirs() }

    private val _database = MutableStateFlow(
        loadDatabase().also { loaded -> catalog.setCustomRegions(loaded.customRegions) },
    )
    val database: StateFlow<PinLogDatabase> = _database.asStateFlow()

    private val _regionSummaries = MutableStateFlow(buildSummaries(_database.value.logs))
    val regionSummaries: StateFlow<List<RegionSummary>> = _regionSummaries.asStateFlow()

    private fun loadDatabase(): PinLogDatabase {
        if (!dbFile.exists()) return PinLogDatabase()
        return runCatching {
            val raw = dbFile.readText(Charsets.UTF_8)
            val loaded = json.decodeFromString<PinLogDatabase>(raw)
            migrateLegacyRegionIds(loaded)
        }.getOrDefault(PinLogDatabase())
    }

    /**
     * 이전 버전에서 저장된 제주시(39010)·서귀포시(39020) 기록을 '제주도(39000)'로 자동 통합하고
     * 섬 지역 표기(울릉도·거제도·남해도·강화도·진도·완도)를 최신 카탈로그와 맞춘다.
     */
    private fun migrateLegacyRegionIds(db: PinLogDatabase): PinLogDatabase {
        val migratedLogs = db.logs.map { log ->
            val normalizedId = when (log.regionId) {
                "39010", "39020" -> "39000"
                else -> log.regionId
            }
            val region = catalog.findById(normalizedId)
            if (region != null && (normalizedId != log.regionId || log.cityName != region.cityName)) {
                log.copy(
                    regionId = region.id,
                    provinceName = region.provinceName,
                    cityName = region.cityName,
                )
            } else {
                log
            }
        }
        return db.copy(logs = migratedLogs)
    }

    @Synchronized
    private fun saveDatabase(updated: PinLogDatabase) {
        catalog.setCustomRegions(updated.customRegions)
        _database.value = updated
        _regionSummaries.value = buildSummaries(updated.logs)
        runCatching {
            val tmp = File(appContext.filesDir, "pinlog_data.json.tmp")
            tmp.writeText(json.encodeToString(updated), Charsets.UTF_8)
            if (!tmp.renameTo(dbFile)) {
                tmp.copyTo(dbFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    /**
     * 한 시/군에 여러 여행 기록이 있어도 시/군 단위로 합쳐서 1개의 RegionSummary로 집계한다.
     */
    fun buildSummaries(logs: List<TravelLog>): List<RegionSummary> {
        return logs
            .groupBy { it.regionId }
            .mapNotNull { (regionId, regionLogs) ->
                val region = catalog.findById(regionId) ?: return@mapNotNull null
                val sorted = regionLogs.sortedWith(
                    compareByDescending<TravelLog> { it.visitDate }.thenByDescending { it.createdAtMillis },
                )
                val cover = sorted.firstNotNullOfOrNull { log ->
                    log.mediaItems.firstOrNull { it.mediaType == MediaType.IMAGE }?.localFileName
                        ?: log.mediaItems.firstOrNull()?.localFileName
                }
                RegionSummary(
                    region = region,
                    logs = sorted,
                    visitCount = sorted.size,
                    mediaCount = sorted.sumOf { it.mediaItems.size },
                    latestVisitDate = sorted.maxOf { it.visitDate },
                    firstVisitDate = sorted.minOf { it.visitDate },
                    coverMediaFileName = cover,
                )
            }
            .sortedByDescending { it.latestVisitDate }
    }

    fun getMediaFile(fileName: String): File = File(mediaDir, fileName)

    suspend fun copyMediaToInternal(
        uri: Uri,
        hintType: MediaType? = null,
        sourceMediaKey: String? = null,
    ): MediaItem? =
        withContext(Dispatchers.IO) {
            val meta = MediaMetadataExtractor.extract(appContext, uri, hintType)
            val ext = resolveExtension(uri, meta.mediaType)
            val id = UUID.randomUUID().toString()
            val fileName = "pin_${System.currentTimeMillis()}_${id.take(8)}.$ext"
            val destFile = File(mediaDir, fileName)

            val copied = runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
                destFile.exists() && destFile.length() > 0L
            }.getOrDefault(false)

            if (!copied) {
                destFile.delete()
                return@withContext null
            }

            MediaItem(
                id = id,
                localFileName = fileName,
                mediaType = meta.mediaType,
                latitude = meta.latitude,
                longitude = meta.longitude,
                takenAtMillis = meta.takenAtMillis,
                durationMs = meta.durationMs,
                sourceMediaKey = sourceMediaKey,
            )
        }

    private fun resolveExtension(uri: Uri, type: MediaType): String {
        val mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        return when {
            mime == "image/png" -> "png"
            mime == "image/webp" -> "webp"
            mime == "image/heic" || mime == "image/heif" -> "heic"
            mime == "video/mp4" -> "mp4"
            mime == "video/quicktime" -> "mov"
            mime == "video/webm" -> "webm"
            type == MediaType.VIDEO -> "mp4"
            else -> {
                val displayName = queryDisplayName(uri).lowercase()
                displayName.substringAfterLast('.', "").takeIf { it.length in 2..4 } ?: "jpg"
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    fun addCustomRegion(
        name: String,
        category: RegionCategory,
        provinceCode: String,
        latitude: Double?,
        longitude: Double?,
    ): KoreaRegion? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return null
        val prov = catalog.findProvinceByCode(provinceCode) ?: return null

        // 동일 시·도에 같은 이름·카테고리가 이미 있으면 기존 항목 반환
        val existing = catalog.regions.firstOrNull {
            it.provinceCode == provinceCode &&
                it.category == category &&
                it.cityName.equals(cleanName, ignoreCase = true)
        }
        if (existing != null) return existing

        val lat = latitude ?: prov.centerLat
        val lng = longitude ?: prov.centerLng
        val custom = CustomRegion(
            id = "CUSTOM_${UUID.randomUUID().toString().take(8)}",
            category = category,
            provinceCode = provinceCode,
            name = cleanName,
            latitude = lat,
            longitude = lng,
            radiusKm = 2.0,
        )
        val current = _database.value
        saveDatabase(current.copy(customRegions = current.customRegions + custom))
        return catalog.findById(custom.id)
    }

    fun upsertLog(log: TravelLog) {
        upsertLogsBatch(listOf(log))
    }

    /**
     * 여러 여행 기록을 단일 락 안에서 원자적으로 병합·저장한다.
     * 자동 스캔 등 대량 등록 시 파일 쓰기 횟수와 동시성 경쟁 조건을 줄인다.
     */
    @Synchronized
    fun upsertLogsBatch(logsToUpsert: List<TravelLog>) {
        if (logsToUpsert.isEmpty()) return
        val current = _database.value
        val updatedLogs = current.logs.toMutableList()
        for (log in logsToUpsert) {
            val existingIdx = updatedLogs.indexOfFirst { it.id == log.id }
            if (existingIdx >= 0) {
                updatedLogs[existingIdx] = log
            } else {
                updatedLogs.add(0, log)
            }
        }
        saveDatabase(current.copy(logs = updatedLogs))
    }

    /**
     * 같은 지역·겹치는 기간의 여행 기록을 [primaryLogId] 하나로 합친다(단일 저장).
     * 중복 제거로 빠진 사진 파일은 다른 기록이 참조하지 않을 때만 삭제한다.
     */
    @Synchronized
    fun mergeLogs(primaryLogId: String, otherLogIds: List<String>): TravelLogMerger.MergeResult {
        val current = _database.value
        val primary = current.logs.firstOrNull { it.id == primaryLogId }
            ?: return TravelLogMerger.MergeResult.Rejected("대표 기록을 찾을 수 없습니다.")
        val others = current.logs.filter { it.id in otherLogIds && it.id != primaryLogId }
        val result = TravelLogMerger.merge(primary, others, System.currentTimeMillis())
        if (result !is TravelLogMerger.MergeResult.Success) return result

        val removedIds = result.removedLogIds.toSet()
        val updatedLogs = current.logs
            .filterNot { it.id in removedIds }
            .map { if (it.id == primaryLogId) result.merged else it }

        val beforeFiles = (listOf(primary) + others).flatMap { it.mediaItems }.map { it.localFileName }.toSet()
        val stillReferencedFiles = updatedLogs.flatMap { it.mediaItems }.map { it.localFileName }.toSet()
        saveDatabase(current.copy(logs = updatedLogs))
        (beforeFiles - stillReferencedFiles).forEach { name ->
            if (name.isNotBlank()) File(mediaDir, name).delete()
        }
        return result
    }

    fun deleteLog(logId: String) {
        val current = _database.value
        val target = current.logs.firstOrNull { it.id == logId } ?: return
        val remaining = current.logs.filterNot { it.id == logId }
        val stillReferencedFiles = remaining.flatMap { it.mediaItems }.map { it.localFileName }.toSet()
        target.mediaItems.forEach { item ->
            if (item.localFileName !in stillReferencedFiles) {
                File(mediaDir, item.localFileName).delete()
            }
        }
        saveDatabase(current.copy(logs = remaining))
    }

    fun updateSettings(transform: (PinLogSettings) -> PinLogSettings) {
        val current = _database.value
        saveDatabase(current.copy(settings = transform(current.settings)))
    }

    fun exportBackupJson(): String = json.encodeToString(_database.value)

    fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        val imported = migrateLegacyRegionIds(json.decodeFromString<PinLogDatabase>(rawJson))
        val mergedCustoms = (_database.value.customRegions + imported.customRegions)
            .associateBy { it.id }
            .values
            .toList()
        catalog.setCustomRegions(mergedCustoms)

        val mergedById = _database.value.logs.associateBy { it.id }.toMutableMap()
        var addedOrUpdated = 0
        for (log in imported.logs) {
            if (catalog.findById(log.regionId) != null) {
                mergedById[log.id] = log
                addedOrUpdated++
            }
        }
        saveDatabase(
            _database.value.copy(
                logs = mergedById.values.toList(),
                customRegions = mergedCustoms,
            ),
        )
        addedOrUpdated
    }
}
