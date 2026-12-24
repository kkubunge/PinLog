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
import com.kkubunge.pinlog.util.BackupArchive
import com.kkubunge.pinlog.util.TravelLogMerger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * 여행 기록 JSON 데이터베이스와 내부 미디어 파일(사진/동영상)을 영속 관리하는 저장소.
 *
 * 저장 방식(쓰기 지연/병합):
 * - 모든 변경은 `@Synchronized` 블록에서 메모리 상태([database]/[regionSummaries])에 즉시 반영된다.
 * - 디스크 쓰기는 `Dispatchers.IO` 전용 스코프에서 [persistMutex]로 직렬화되며, 연속 변경은 마지막 스냅샷만 기록한다
 *   (`pendingSnapshot` 병합). 메인 스레드 파일 I/O 제거 + 대량 변경 시 쓰기 횟수 절감.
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

    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistMutex = Mutex()
    private val pendingSnapshot = AtomicReference<PinLogDatabase?>(null)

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

    /**
     * 메모리 상태를 즉시 갱신하고 디스크 쓰기는 IO 스코프로 넘긴다(쓰기 병합).
     */
    @Synchronized
    private fun saveDatabase(updated: PinLogDatabase) {
        catalog.setCustomRegions(updated.customRegions)
        _database.value = updated
        _regionSummaries.value = buildSummaries(updated.logs)
        pendingSnapshot.set(updated)
        persistScope.launch { flushPendingSnapshot() }
    }

    private suspend fun flushPendingSnapshot() {
        persistMutex.withLock {
            val snapshot = pendingSnapshot.getAndSet(null) ?: return
            writeDatabaseFile(snapshot)
        }
    }

    /** 대기 중인 디스크 쓰기를 모두 마칠 때까지 기다린다(백업 직전 등 디스크 일관성이 필요할 때). */
    suspend fun awaitPendingWrites() {
        flushPendingSnapshot()
    }

    private fun writeDatabaseFile(snapshot: PinLogDatabase) {
        runCatching {
            val tmp = File(appContext.filesDir, "pinlog_data.json.tmp")
            tmp.writeText(json.encodeToString(snapshot), Charsets.UTF_8)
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

    @Synchronized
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
     * 기존 기록을 덮어쓰며 빠진 미디어 파일은 다른 기록이 참조하지 않을 때만 삭제한다(수정 화면에서 X로 제거한 사진 등).
     */
    @Synchronized
    fun upsertLogsBatch(logsToUpsert: List<TravelLog>) {
        if (logsToUpsert.isEmpty()) return
        val current = _database.value
        val updatedLogs = current.logs.toMutableList()
        val droppedFiles = HashSet<String>()
        for (log in logsToUpsert) {
            val existingIdx = updatedLogs.indexOfFirst { it.id == log.id }
            if (existingIdx >= 0) {
                val previous = updatedLogs[existingIdx]
                val keptFiles = log.mediaItems.map { it.localFileName }.toSet()
                previous.mediaItems.forEach { item ->
                    if (item.localFileName !in keptFiles) droppedFiles.add(item.localFileName)
                }
                updatedLogs[existingIdx] = log
            } else {
                updatedLogs.add(0, log)
            }
        }
        saveDatabase(current.copy(logs = updatedLogs))
        if (droppedFiles.isNotEmpty()) {
            deleteFilesIfUnreferenced(droppedFiles, updatedLogs)
        }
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
        saveDatabase(current.copy(logs = updatedLogs))
        deleteFilesIfUnreferenced(beforeFiles, updatedLogs)
        return result
    }

    @Synchronized
    fun deleteLog(logId: String) {
        val current = _database.value
        val target = current.logs.firstOrNull { it.id == logId } ?: return
        val remaining = current.logs.filterNot { it.id == logId }
        saveDatabase(current.copy(logs = remaining))
        deleteFilesIfUnreferenced(target.mediaItems.map { it.localFileName }.toSet(), remaining)
    }

    @Synchronized
    fun updateSettings(transform: (PinLogSettings) -> PinLogSettings) {
        val current = _database.value
        saveDatabase(current.copy(settings = transform(current.settings)))
    }

    /**
     * 기록 작성 화면에서 복사해 두었다가 저장되지 않은(작성 취소·첨부 제거) 미디어 파일을 지운다.
     * 어떤 기록이든 참조 중인 파일은 절대 지우지 않는다.
     */
    @Synchronized
    fun deleteUnreferencedMediaFiles(fileNames: Collection<String>) {
        if (fileNames.isEmpty()) return
        deleteFilesIfUnreferenced(fileNames.toSet(), _database.value.logs)
    }

    private fun deleteFilesIfUnreferenced(candidates: Set<String>, logs: List<TravelLog>) {
        if (candidates.isEmpty()) return
        val stillReferenced = logs.asSequence().flatMap { it.mediaItems.asSequence() }.map { it.localFileName }.toHashSet()
        val toDelete = candidates.filter { it.isNotBlank() && it !in stillReferenced }
        if (toDelete.isEmpty()) return
        persistScope.launch {
            toDelete.forEach { name -> runCatching { File(mediaDir, name).delete() } }
        }
    }

    /**
     * 어떤 기록에서도 참조하지 않는 `media/` 고아 파일을 백그라운드에서 정리한다.
     * 작성 중(아직 저장 전)인 기록이나 자동 스캔이 막 복사한 파일을 지우지 않도록
     * 마지막 수정 시각이 [minAgeMillis]보다 오래된 파일만 대상으로 한다.
     */
    fun cleanupOrphanMediaAsync(minAgeMillis: Long = DEFAULT_ORPHAN_MIN_AGE_MILLIS) {
        persistScope.launch {
            runCatching {
                val referenced = _database.value.logs
                    .asSequence()
                    .flatMap { it.mediaItems.asSequence() }
                    .map { it.localFileName }
                    .toHashSet()
                val threshold = System.currentTimeMillis() - minAgeMillis
                mediaDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name !in referenced && file.lastModified() < threshold) {
                        file.delete()
                    }
                }
            }
        }
    }

    fun exportBackupJson(): String = json.encodeToString(_database.value)

    fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        val imported = migrateLegacyRegionIds(json.decodeFromString<PinLogDatabase>(rawJson))
        mergeImportedDatabase(imported)
    }

    @Synchronized
    private fun mergeImportedDatabase(imported: PinLogDatabase): Int {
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
        return addedOrUpdated
    }

    data class BackupExportStats(
        val logCount: Int,
        val mediaWritten: Int,
        val mediaMissing: Int,
        val bytesWritten: Long,
    )

    /**
     * 기록 JSON + 참조 중인 모든 사진·동영상을 하나의 ZIP으로 [output]에 스트리밍 기록한다.
     * (캐시 복제 없이 SAF `CreateDocument` 스트림에 바로 쓰므로 미디어가 수 GB여도 저장 공간을 두 배로 쓰지 않는다.)
     */
    suspend fun exportBackupZip(output: OutputStream): Result<BackupExportStats> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = _database.value
            val mediaFiles = snapshot.logs
                .asSequence()
                .flatMap { it.mediaItems.asSequence() }
                .map { it.localFileName }
                .filter { it.isNotBlank() }
                .distinct()
                .map { File(mediaDir, it) }
                .toList()
            val stats = output.use { BackupArchive.write(it, json.encodeToString(snapshot), mediaFiles) }
            BackupExportStats(
                logCount = snapshot.logs.size,
                mediaWritten = stats.mediaWritten,
                mediaMissing = stats.mediaMissing,
                bytesWritten = stats.bytesWritten,
            )
        }
    }

    /**
     * 통합 ZIP 백업을 복원한다. JSON 파싱이 성공한 뒤에만 미디어 파일을 `media/`로 옮기며,
     * 복원 기록이 참조하는 파일만 가져온다. 실패 시 임시 폴더를 정리한다.
     */
    suspend fun importBackupZip(input: InputStream): Result<Int> = withContext(Dispatchers.IO) {
        val tmpDir = File(appContext.cacheDir, "import_tmp_${System.currentTimeMillis()}")
        runCatching {
            val parsed = input.use { BackupArchive.read(it, tmpDir) }
            val imported = migrateLegacyRegionIds(json.decodeFromString<PinLogDatabase>(parsed.databaseJson))
            val referenced = imported.logs.asSequence().flatMap { it.mediaItems.asSequence() }.map { it.localFileName }.toHashSet()
            parsed.extractedFiles.forEach { file ->
                if (file.name in referenced) {
                    val dest = File(mediaDir, file.name)
                    if (!file.renameTo(dest)) {
                        file.copyTo(dest, overwrite = true)
                    }
                }
            }
            mergeImportedDatabase(imported)
        }.also {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    companion object {
        const val DEFAULT_ORPHAN_MIN_AGE_MILLIS = 24L * 60L * 60L * 1000L
    }
}
