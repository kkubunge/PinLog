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
    data class Idle(val lastRun: AutoScanRunSummary?) : AutoScanUiState()
    data class Scanning(val message: String, val processed: Int, val total: Int) : AutoScanUiState()
}

private data class RawMediaCandidate(
    val sourceKey: String,
    val uri: Uri,
    val mediaType: MediaType,
    val fallbackMillis: Long,
    val durationMs: Long?,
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

    private val _uiState = MutableStateFlow<AutoScanUiState>(
        AutoScanUiState.Idle(stateStore.getLastRun()),
    )
    val uiState: StateFlow<AutoScanUiState> = _uiState.asStateFlow()

    fun clearProcessedHistory() {
        stateStore.clearProcessedHistory()
        _uiState.value = AutoScanUiState.Idle(stateStore.getLastRun())
    }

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
                _uiState.value = AutoScanUiState.Idle(summary)
                return@withContext summary
            }

            _uiState.value = AutoScanUiState.Scanning("갤러리 미디어 목록을 불러오는 중...", 0, 0)

            val existingKeysFromLogs = repository.database.value.logs
                .asSequence()
                .flatMap { it.mediaItems.asSequence() }
                .mapNotNull { it.sourceMediaKey }
                .toHashSet()
            val alreadyProcessedKeys = stateStore.getProcessedKeySet() + existingKeysFromLogs
            val excludedRegionSet = settings.excludedRegionIds.toHashSet()

            val rawCandidates = queryRawCandidates(settings, alreadyProcessedKeys, now)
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
            )
            stateStore.recordRun(processedKeysToCommit, summary)
            _uiState.value = AutoScanUiState.Idle(summary)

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
            stateStore.recordRun(emptyList(), summary)
            _uiState.value = AutoScanUiState.Idle(summary)
            summary
        } finally {
            scanMutex.unlock()
        }
    }

    private fun queryRawCandidates(
        settings: AutoScanSettings,
        alreadyProcessedKeys: Set<String>,
        nowMillis: Long,
    ): List<RawMediaCandidate> {
        val cutoffMs = settings.lookback.days?.let { days ->
            nowMillis - days.toLong() * 24L * 60L * 60L * 1000L
        } ?: 0L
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
                    if (sourceKey in alreadyProcessedKeys) continue

                    val takenMs = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                    val addedSec = cursor.getLong(addedCol)
                    val effectiveMs = if (takenMs > 0L) takenMs else addedSec * 1000L
                    if (cutoffMs > 0L && effectiveMs < cutoffMs) continue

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
                        if (sourceKey in alreadyProcessedKeys) continue

                        val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        if (sizeBytes !in 1L..MAX_VIDEO_SIZE_BYTES) continue

                        val takenMs = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                        val addedSec = cursor.getLong(addedCol)
                        val effectiveMs = if (takenMs > 0L) takenMs else addedSec * 1000L
                        if (cutoffMs > 0L && effectiveMs < cutoffMs) continue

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

        return results
            .sortedByDescending { it.fallbackMillis }
            .take(MAX_SCAN_CANDIDATES_PER_RUN)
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
