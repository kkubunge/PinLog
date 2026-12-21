package com.kkubunge.pinlog.autoscan

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.kkubunge.pinlog.data.PinLogRepository
import com.kkubunge.pinlog.location.KoreaRegionResolver
import com.kkubunge.pinlog.location.MediaMetadataExtractor
import com.kkubunge.pinlog.model.AutoScanRunSummary
import com.kkubunge.pinlog.model.AutoScanSettings
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.TravelLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.UUID

sealed class AutoScanUiState {
    data class Idle(
        val lastRun: AutoScanRunSummary?,
        /** 수동 스캔 날짜 커서 (빈 값이면 다음 수동 스캔은 오늘부터) */
        val manualCursorEndDate: String = "",
    ) : AutoScanUiState()
    data class Scanning(val message: String, val processed: Int, val total: Int) : AutoScanUiState()
}

private data class RawMediaCandidate(
    val sourceKey: String,
    val uri: Uri,
    val mediaType: MediaType,
    val fallbackMillis: Long,
    val durationMs: Long?,
)

private data class RawQueryResult(
    val candidates: List<RawMediaCandidate>,
    /** 1회 처리 상한(MAX_SCAN_CANDIDATES_PER_RUN)을 넘어 일부만 반환했는지 여부 */
    val truncated: Boolean,
    /** 조회한 전체 미디어 중 가장 오래된 촬영/추가 시각 (처리 여부·필터와 무관), 미디어가 없으면 null */
    val oldestMediaMillis: Long?,
)

/**
 * 기기 갤러리를 스캔하여 오프라인 GPS 5단계 매칭(섬 → 산 → 시·군) 후
 * 연속 날짜 단위로 묶어 여행 기록을 자동 생성·병합하는 엔진.
 */
class GalleryAutoScanEngine(
    private val appContext: Context,
    private val repository: PinLogRepository,
) {
    private val stateStore = AutoScanStateStore(appContext)
    private val regionResolver = KoreaRegionResolver(appContext, repository.catalog)
    private val scanMutex = Mutex()

    private val _uiState = MutableStateFlow<AutoScanUiState>(idleState(stateStore.getLastRun()))
    val uiState: StateFlow<AutoScanUiState> = _uiState.asStateFlow()

    private fun idleState(summary: AutoScanRunSummary?): AutoScanUiState.Idle =
        AutoScanUiState.Idle(summary, stateStore.getManualCursorEndDate())

    fun clearProcessedHistory() {
        stateStore.clearProcessedHistory()
        _uiState.value = idleState(stateStore.getLastRun())
    }

    /** 수동 스캔 날짜 커서만 오늘로 되돌린다 (처리 완료 키는 유지하므로 새 사진만 추가된다). */
    fun resetManualCursor() {
        if (_uiState.value is AutoScanUiState.Scanning) return
        stateStore.setManualCursorEndDate("")
        _uiState.value = idleState(stateStore.getLastRun())
    }

    /**
     * @param isManual true(지금 바로 스캔)면 기간 설정 N일을 날짜 구간 단위로 스캔하고 끝나면 커서를 이전 N일로 옮긴다.
     *                 false(예약 자동 스캔)면 지금부터 최근 N일의 새 사진만 확인한다(커서 미사용).
     */
    suspend fun runScan(isManual: Boolean): AutoScanRunSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!scanMutex.tryLock()) {
            return@withContext stateStore.getLastRun() ?: AutoScanRunSummary(
                ranAtMillis = now,
                isManual = isManual,
                scannedMediaCount = 0,
                matchedMediaCount = 0,
                createdLogCount = 0,
                updatedLogCount = 0,
                importedMediaCount = 0,
                skippedNoGpsOrForeignCount = 0,
                skippedExcludedRegionCount = 0,
                errorMessage = "이미 갤러리 자동 스캔이 진행 중입니다.",
            )
        }

        try {
            val settings = repository.database.value.settings.autoScan
            val previousCursor = stateStore.getManualCursorEndDate()
            val manualWindow = if (isManual) {
                ManualScanWindowPlanner.computeWindow(settings.lookback.days, previousCursor, now)
            } else {
                null
            }
            if (!hasImageGalleryPermission(appContext)) {
                val summary = AutoScanRunSummary(
                    ranAtMillis = now,
                    isManual = isManual,
                    scannedMediaCount = 0,
                    matchedMediaCount = 0,
                    createdLogCount = 0,
                    updatedLogCount = 0,
                    importedMediaCount = 0,
                    skippedNoGpsOrForeignCount = 0,
                    skippedExcludedRegionCount = 0,
                    errorMessage = "갤러리 읽기 권한이 없어 스캔하지 못했습니다.",
                )
                stateStore.recordRun(emptyList(), summary)
                _uiState.value = idleState(summary)
                return@withContext summary
            }

            _uiState.value = AutoScanUiState.Scanning(
                manualWindow?.let { "${it.label} 갤러리 미디어 목록을 불러오는 중..." }
                    ?: "갤러리 미디어 목록을 불러오는 중...",
                0,
                0,
            )

            val existingKeysFromLogs = repository.database.value.logs
                .asSequence()
                .flatMap { it.mediaItems.asSequence() }
                .mapNotNull { it.sourceMediaKey }
                .toHashSet()
            val alreadyProcessedKeys = stateStore.getProcessedKeySet() + existingKeysFromLogs
            val excludedRegionSet = settings.excludedRegionIds.toHashSet()

            val queryResult = queryRawCandidates(settings, alreadyProcessedKeys, now, manualWindow)
            val rawCandidates = queryResult.candidates
            val matchedCandidates = mutableListOf<ScannedMediaCandidate>()
            val nonMatchedProcessedKeys = mutableListOf<String>()
            var skippedNoGpsOrForeign = 0
            var skippedExcluded = 0

            val total = rawCandidates.size
            for ((index, raw) in rawCandidates.withIndex()) {
                if (index == 0 || (index + 1) % 10 == 0 || index + 1 == total) {
                    _uiState.value = AutoScanUiState.Scanning(
                        message = "GPS 위치 분석 중... (${index + 1}/$total)",
                        processed = index + 1,
                        total = total,
                    )
                }

                val meta = MediaMetadataExtractor.extract(appContext, raw.uri, raw.mediaType)
                val lat = meta.latitude
                val lng = meta.longitude
                if (lat == null || lng == null) {
                    skippedNoGpsOrForeign++
                    nonMatchedProcessedKeys.add(raw.sourceKey)
                    continue
                }

                val region = repository.catalog.findByPointOffline(lat, lng)
                if (region == null) {
                    skippedNoGpsOrForeign++
                    nonMatchedProcessedKeys.add(raw.sourceKey)
                    continue
                }

                if (region.id in excludedRegionSet) {
                    skippedExcluded++
                    nonMatchedProcessedKeys.add(raw.sourceKey)
                    continue
                }

                val takenAt = meta.takenAtMillis ?: raw.fallbackMillis
                val dateStr = MediaMetadataExtractor.formatEpochToDateString(takenAt)
                matchedCandidates.add(
                    ScannedMediaCandidate(
                        sourceMediaKey = raw.sourceKey,
                        uriString = raw.uri.toString(),
                        mediaType = raw.mediaType,
                        region = region,
                        latitude = lat,
                        longitude = lng,
                        takenAtMillis = takenAt,
                        dateStr = dateStr,
                        durationMs = meta.durationMs ?: raw.durationMs,
                    ),
                )
            }

            _uiState.value = AutoScanUiState.Scanning("여행 기록을 정리하고 저장하는 중...", total, total)

            val clusters = AutoGalleryClusterer.buildClusters(
                candidates = matchedCandidates,
                excludedRegionIds = excludedRegionSet,
                maxMediaPerLog = settings.maxMediaPerLog,
            )
            val actions = AutoGalleryClusterer.planMergeActions(
                clusters = clusters,
                existingLogs = repository.database.value.logs,
                maxMediaPerLog = settings.maxMediaPerLog,
            )

            // 동일 기존 로그에 여러 클러스터가 병합되는 경우를 안전하게 누적 처리
            val logsByIdToUpsert = LinkedHashMap<String, TravelLog>()
            val newLogsToUpsert = mutableListOf<TravelLog>()
            val processedKeysToCommit = LinkedHashSet<String>(nonMatchedProcessedKeys)
            val touchedRegionNames = LinkedHashSet<String>()
            var createdCount = 0
            var updatedCount = 0
            var importedMediaCount = 0

            for (action in actions) {
                when (action) {
                    is ClusterMergeAction.CreateNew -> {
                        val cluster = action.cluster
                        val copied = cluster.selectedCandidates.mapNotNull { cand ->
                            repository.copyMediaToInternal(
                                uri = Uri.parse(cand.uriString),
                                hintType = cand.mediaType,
                                sourceMediaKey = cand.sourceMediaKey,
                            )
                        }
                        if (copied.isNotEmpty()) {
                            val placeHint = regionResolver.resolvePlaceHintOfflineSafe(
                                latitude = cluster.representativeLat,
                                longitude = cluster.representativeLng,
                                region = cluster.region,
                            )
                            val newLog = TravelLog(
                                id = UUID.randomUUID().toString(),
                                regionId = cluster.region.id,
                                provinceName = cluster.region.provinceName,
                                cityName = cluster.region.cityName,
                                placeTitle = placeHint,
                                visitDate = cluster.startDate,
                                endDate = cluster.endDate,
                                note = "갤러리 자동 스캔으로 등록됨",
                                rating = 5,
                                tags = emptyList(),
                                latitude = cluster.representativeLat,
                                longitude = cluster.representativeLng,
                                mediaItems = copied,
                                createdAtMillis = now,
                                updatedAtMillis = now,
                            )
                            newLogsToUpsert.add(newLog)
                            createdCount++
                            importedMediaCount += copied.size
                            touchedRegionNames.add(cluster.region.cityName)
                            processedKeysToCommit.addAll(cluster.allCandidateKeys)
                        }
                    }

                    is ClusterMergeAction.MergeIntoExisting -> {
                        val cluster = action.cluster
                        val copied = action.candidatesToAdd.mapNotNull { cand ->
                            repository.copyMediaToInternal(
                                uri = Uri.parse(cand.uriString),
                                hintType = cand.mediaType,
                                sourceMediaKey = cand.sourceMediaKey,
                            )
                        }
                        if (copied.isNotEmpty()) {
                            val baseLog = logsByIdToUpsert[action.existingLog.id] ?: action.existingLog
                            val existingSourceKeys = baseLog.mediaItems.mapNotNull { it.sourceMediaKey }.toSet()
                            val deduped = copied.filter { item ->
                                item.sourceMediaKey == null || item.sourceMediaKey !in existingSourceKeys
                            }
                            if (deduped.isNotEmpty()) {
                                val remaining = (AutoGalleryClusterer.ABSOLUTE_MAX_MEDIA_PER_LOG - baseLog.mediaItems.size)
                                    .coerceAtLeast(0)
                                val limited = deduped.take(remaining)
                                if (limited.isNotEmpty()) {
                                    val isFirstUpdateForLog = baseLog.id !in logsByIdToUpsert
                                    val updatedLog = baseLog.copy(
                                        mediaItems = baseLog.mediaItems + limited,
                                        visitDate = minOf(baseLog.visitDate, action.mergedStartDate),
                                        endDate = maxOf(
                                            baseLog.endDate.ifBlank { baseLog.visitDate },
                                            action.mergedEndDate,
                                        ),
                                        updatedAtMillis = now,
                                    )
                                    logsByIdToUpsert[updatedLog.id] = updatedLog
                                    if (isFirstUpdateForLog) updatedCount++
                                    importedMediaCount += limited.size
                                    touchedRegionNames.add(cluster.region.cityName)
                                }
                            }
                        }
                        processedKeysToCommit.addAll(cluster.allCandidateKeys)
                    }

                    is ClusterMergeAction.SkipAlreadyFull -> {
                        processedKeysToCommit.addAll(action.cluster.allCandidateKeys)
                    }
                }
            }

            val allUpserts = logsByIdToUpsert.values.toList() + newLogsToUpsert
            if (allUpserts.isNotEmpty()) {
                repository.upsertLogsBatch(allUpserts)
            }

            val summary = AutoScanRunSummary(
                ranAtMillis = now,
                isManual = isManual,
                scannedMediaCount = rawCandidates.size,
                matchedMediaCount = matchedCandidates.size,
                createdLogCount = createdCount,
                updatedLogCount = updatedCount,
                importedMediaCount = importedMediaCount,
                skippedNoGpsOrForeignCount = skippedNoGpsOrForeign,
                skippedExcludedRegionCount = skippedExcluded,
                regionNames = touchedRegionNames.toList(),
                errorMessage = null,
                scanRangeLabel = manualWindow?.label,
                truncated = queryResult.truncated,
                reachedOldest = manualWindow != null && !queryResult.truncated &&
                    ManualScanWindowPlanner.hasReachedOldest(manualWindow, queryResult.oldestMediaMillis),
            )
            val nextCursor = if (manualWindow != null) {
                ManualScanWindowPlanner.nextCursorAfterScan(
                    window = manualWindow,
                    previousCursor = previousCursor,
                    truncated = queryResult.truncated,
                    oldestMediaMillis = queryResult.oldestMediaMillis,
                )
            } else {
                // 예약 자동 스캔은 커서를 건드리지 않는다 (실행 중 변경된 값도 그대로 보존)
                stateStore.getManualCursorEndDate()
            }
            stateStore.recordRun(processedKeysToCommit, summary, nextCursor)
            _uiState.value = idleState(summary)

            if (!isManual && settings.notifyOnAutoImport && (createdCount + updatedCount) > 0) {
                AutoScanNotifier.showImportNotification(appContext, summary)
            }
            summary
        } catch (t: Throwable) {
            val summary = AutoScanRunSummary(
                ranAtMillis = now,
                isManual = isManual,
                scannedMediaCount = 0,
                matchedMediaCount = 0,
                createdLogCount = 0,
                updatedLogCount = 0,
                importedMediaCount = 0,
                skippedNoGpsOrForeignCount = 0,
                skippedExcludedRegionCount = 0,
                errorMessage = t.message ?: "자동 스캔 중 알 수 없는 오류가 발생했습니다.",
            )
            // 실패한 구간은 커서를 옮기지 않아 다음 수동 실행 때 같은 구간을 다시 스캔한다.
            stateStore.recordRun(emptyList(), summary)
            _uiState.value = idleState(summary)
            summary
        } finally {
            scanMutex.unlock()
        }
    }

    private fun queryRawCandidates(
        settings: AutoScanSettings,
        alreadyProcessedKeys: Set<String>,
        nowMillis: Long,
        manualWindow: ManualScanWindowPlanner.ScanWindow?,
    ): RawQueryResult {
        // 수동 날짜 구간이면 [구간 시작 00:00, 구간 끝 다음 날 00:00), 아니면 기존처럼 지금부터 최근 N일
        val cutoffMs = manualWindow?.startMillis ?: settings.lookback.days?.let { days ->
            nowMillis - days.toLong() * 24L * 60L * 60L * 1000L
        } ?: 0L
        val upperExclusiveMs = manualWindow?.endExclusiveMillis ?: Long.MAX_VALUE
        fun isInRange(effectiveMs: Long): Boolean =
            !(cutoffMs > 0L && effectiveMs < cutoffMs) && effectiveMs < upperExclusiveMs

        var oldestMediaMs = Long.MAX_VALUE
        fun trackOldest(effectiveMs: Long) {
            if (effectiveMs > 0L && effectiveMs < oldestMediaMs) oldestMediaMs = effectiveMs
        }
        val results = ArrayList<RawMediaCandidate>(256)

        // 1) 이미지 조회
        runCatching {
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DATE_TAKEN)
                add(MediaStore.Images.Media.DATE_ADDED)
                add(MediaStore.Images.Media.SIZE)
                add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                }
            }.toTypedArray()

            appContext.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val sourceKey = "IMG:$id"

                    val takenMs = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                    val addedSec = cursor.getLong(addedCol)
                    val effectiveMs = if (takenMs > 0L) takenMs else addedSec * 1000L
                    trackOldest(effectiveMs)

                    if (sourceKey in alreadyProcessedKeys) continue
                    if (!isInRange(effectiveMs)) continue

                    if (settings.excludeScreenshots) {
                        val bucket = if (bucketCol >= 0 && !cursor.isNull(bucketCol)) cursor.getString(bucketCol) else null
                        val relPath = if (relPathCol >= 0 && !cursor.isNull(relPathCol)) cursor.getString(relPathCol) else null
                        if (isScreenshotFolder(relPath, bucket)) continue
                    }

                    results.add(
                        RawMediaCandidate(
                            sourceKey = sourceKey,
                            uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            mediaType = MediaType.IMAGE,
                            fallbackMillis = effectiveMs,
                            durationMs = null,
                        ),
                    )
                }
            }
        }

        // 2) 동영상 조회 (옵션 활성화 + 권한 보유 + 50MB 이하 제한)
        if (settings.includeVideos && hasVideoGalleryPermission(appContext)) {
            runCatching {
                val projection = buildList {
                    add(MediaStore.Video.Media._ID)
                    add(MediaStore.Video.Media.DATE_TAKEN)
                    add(MediaStore.Video.Media.DATE_ADDED)
                    add(MediaStore.Video.Media.SIZE)
                    add(MediaStore.Video.Media.DURATION)
                    add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(MediaStore.Video.Media.RELATIVE_PATH)
                    }
                }.toTypedArray()

                appContext.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC",
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val takenCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN)
                    val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                    val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                    val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                    } else {
                        -1
                    }

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val sourceKey = "VID:$id"

                        val takenMs = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                        val addedSec = cursor.getLong(addedCol)
                        val effectiveMs = if (takenMs > 0L) takenMs else addedSec * 1000L
                        trackOldest(effectiveMs)

                        if (sourceKey in alreadyProcessedKeys) continue

                        val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        if (sizeBytes !in 1L..MAX_VIDEO_SIZE_BYTES) continue

                        if (!isInRange(effectiveMs)) continue

                        if (settings.excludeScreenshots) {
                            val bucket = if (bucketCol >= 0 && !cursor.isNull(bucketCol)) cursor.getString(bucketCol) else null
                            val relPath = if (relPathCol >= 0 && !cursor.isNull(relPathCol)) cursor.getString(relPathCol) else null
                            if (isScreenshotFolder(relPath, bucket)) continue
                        }

                        val durationMs = if (durCol >= 0 && !cursor.isNull(durCol)) cursor.getLong(durCol) else null
                        results.add(
                            RawMediaCandidate(
                                sourceKey = sourceKey,
                                uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                                mediaType = MediaType.VIDEO,
                                fallbackMillis = effectiveMs,
                                durationMs = durationMs,
                            ),
                        )
                    }
                }
            }
        }

        return RawQueryResult(
            candidates = results
                .sortedByDescending { it.fallbackMillis }
                .take(MAX_SCAN_CANDIDATES_PER_RUN),
            truncated = results.size > MAX_SCAN_CANDIDATES_PER_RUN,
            oldestMediaMillis = oldestMediaMs.takeIf { it != Long.MAX_VALUE },
        )
    }

    private fun isScreenshotFolder(relativePath: String?, bucketName: String?): Boolean {
        val combined = "${relativePath.orEmpty()} ${bucketName.orEmpty()}".lowercase()
        return combined.contains("screenshot") || combined.contains("스크린샷")
    }

    companion object {
        const val MAX_VIDEO_SIZE_BYTES = 50L * 1024L * 1024L
        const val MAX_SCAN_CANDIDATES_PER_RUN = 1500

        fun hasImageGalleryPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun hasVideoGalleryPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_VIDEO,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun hasRequiredGalleryPermissions(context: Context, includeVideos: Boolean): Boolean {
            if (!hasImageGalleryPermission(context)) return false
            if (includeVideos && !hasVideoGalleryPermission(context)) return false
            return true
        }

        fun hasMediaLocationPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun requiredPermissionsToRequest(
            includeVideos: Boolean,
            includeNotifications: Boolean,
        ): Array<String> = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
                if (includeVideos) {
                    add(Manifest.permission.READ_MEDIA_VIDEO)
                }
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
                if (includeNotifications) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }
}
