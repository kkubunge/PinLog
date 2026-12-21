package com.kkubunge.pinlog.autoscan

import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.util.TripDurationUtils

data class ScannedMediaCandidate(
    val sourceMediaKey: String,
    val uriString: String,
    val mediaType: MediaType,
    val region: KoreaRegion,
    val latitude: Double,
    val longitude: Double,
    val takenAtMillis: Long,
    val dateStr: String,
    val durationMs: Long? = null,
)

data class AutoScanCluster(
    val region: KoreaRegion,
    val startDate: String,
    val endDate: String,
    val representativeLat: Double,
    val representativeLng: Double,
    val selectedCandidates: List<ScannedMediaCandidate>,
    val allCandidateKeys: List<String>,
)

sealed class ClusterMergeAction {
    data class CreateNew(val cluster: AutoScanCluster) : ClusterMergeAction()

    data class MergeIntoExisting(
        val existingLog: TravelLog,
        val cluster: AutoScanCluster,
        val candidatesToAdd: List<ScannedMediaCandidate>,
        val mergedStartDate: String,
        val mergedEndDate: String,
    ) : ClusterMergeAction()

    data class SkipAlreadyFull(
        val existingLog: TravelLog,
        val cluster: AutoScanCluster,
    ) : ClusterMergeAction()
}

/**
 * 스캔된 미디어 후보들을 동일 지역(regionId) + 연속 날짜(인접 1일 이내) 단위로 묶고
 * 기존 여행 기록과의 병합/신규 생성/건너뛰기 계획을 수립하는 순수 로직 모듈.
 */
object AutoGalleryClusterer {

    const val ABSOLUTE_MAX_MEDIA_PER_LOG = 20

    /**
     * 전체 리스트에서 시작과 끝을 포함하여 최대 limit개를 중복 없이 균등 선택한다.
     */
    fun <T> sampleEvenly(items: List<T>, limit: Int): List<T> {
        if (limit <= 0 || items.isEmpty()) return emptyList()
        if (items.size <= limit) return items
        if (limit == 1) return listOf(items.first())

        val result = ArrayList<T>(limit)
        val lastIdx = items.size - 1
        val denom = limit - 1
        for (i in 0 until limit) {
            val idx = ((i.toLong() * lastIdx) / denom).toInt()
            result.add(items[idx])
        }
        return result
    }

    /**
     * 두 날짜 구간이 겹치거나 인접 1일 이내(예: 8/15 ~ 8/16)인지 판정한다.
     * TripDurationUtils.calculateDays("2025-08-15", "2025-08-16") == 2 이므로 <= 2 기준을 사용한다.
     */
    fun areDateRangesOverlapOrAdjacent(
        startA: String,
        endA: String,
        startB: String,
        endB: String,
    ): Boolean {
        val aEnd = if (endA.isBlank() || endA < startA) startA else endA
        val bEnd = if (endB.isBlank() || endB < startB) startB else endB

        // 구간 겹침
        if (startA <= bEnd && startB <= aEnd) return true

        // 1일 인접 여부
        if (aEnd < startB && TripDurationUtils.calculateDays(aEnd, startB) <= 2) return true
        if (bEnd < startA && TripDurationUtils.calculateDays(bEnd, startA) <= 2) return true
        return false
    }

    fun buildClusters(
        candidates: List<ScannedMediaCandidate>,
        excludedRegionIds: Set<String>,
        maxMediaPerLog: Int,
    ): List<AutoScanCluster> {
        val safeLimit = maxMediaPerLog.coerceIn(1, ABSOLUTE_MAX_MEDIA_PER_LOG)
        val filtered = candidates.filter { it.region.id !in excludedRegionIds }
        if (filtered.isEmpty()) return emptyList()

        val clusters = mutableListOf<AutoScanCluster>()
        val byRegion = filtered.groupBy { it.region.id }

        for ((_, regionCandidates) in byRegion) {
            val sorted = regionCandidates.sortedWith(
                compareBy<ScannedMediaCandidate> { it.dateStr }
                    .thenBy { it.takenAtMillis }
                    .thenBy { it.sourceMediaKey },
            )
            var currentGroup = mutableListOf<ScannedMediaCandidate>()
            var currentEndDate = ""

            for (cand in sorted) {
                if (currentGroup.isEmpty()) {
                    currentGroup.add(cand)
                    currentEndDate = cand.dateStr
                } else {
                    val gapDays = TripDurationUtils.calculateDays(currentEndDate, cand.dateStr)
                    if (gapDays <= 2) {
                        currentGroup.add(cand)
                        if (cand.dateStr > currentEndDate) {
                            currentEndDate = cand.dateStr
                        }
                    } else {
                        clusters.add(toCluster(currentGroup, safeLimit))
                        currentGroup = mutableListOf(cand)
                        currentEndDate = cand.dateStr
                    }
                }
            }
            if (currentGroup.isNotEmpty()) {
                clusters.add(toCluster(currentGroup, safeLimit))
            }
        }

        return clusters.sortedWith(
            compareByDescending<AutoScanCluster> { it.endDate }
                .thenByDescending { it.startDate }
                .thenBy { it.region.id },
        )
    }

    private fun toCluster(
        group: List<ScannedMediaCandidate>,
        safeLimit: Int,
    ): AutoScanCluster {
        val first = group.first()
        val startDate = group.minOf { it.dateStr }
        val endDate = group.maxOf { it.dateStr }
        val selected = sampleEvenly(group, safeLimit)
        val representative = selected.first()
        return AutoScanCluster(
            region = first.region,
            startDate = startDate,
            endDate = endDate,
            representativeLat = representative.latitude,
            representativeLng = representative.longitude,
            selectedCandidates = selected,
            allCandidateKeys = group.map { it.sourceMediaKey }.distinct(),
        )
    }

    fun planMergeActions(
        clusters: List<AutoScanCluster>,
        existingLogs: List<TravelLog>,
        maxMediaPerLog: Int,
    ): List<ClusterMergeAction> {
        val safeTargetLimit = maxMediaPerLog.coerceIn(1, ABSOLUTE_MAX_MEDIA_PER_LOG)
        val trackedLogs = existingLogs.toMutableList()
        val actions = mutableListOf<ClusterMergeAction>()

        for (cluster in clusters) {
            val matchedIndex = trackedLogs.indexOfFirst { log ->
                if (log.regionId != cluster.region.id) return@indexOfFirst false
                val (existStart, existEnd) = TripDurationUtils.resolveLogDateRange(log)
                areDateRangesOverlapOrAdjacent(existStart, existEnd, cluster.startDate, cluster.endDate)
            }

            if (matchedIndex < 0) {
                actions.add(ClusterMergeAction.CreateNew(cluster))
                continue
            }

            val matchedLog = trackedLogs[matchedIndex]
            val existingKeys = matchedLog.mediaItems.mapNotNull { it.sourceMediaKey }.toSet()
            val newCandidates = cluster.selectedCandidates.filter { it.sourceMediaKey !in existingKeys }
            val remainingSlots = (ABSOLUTE_MAX_MEDIA_PER_LOG - matchedLog.mediaItems.size).coerceAtLeast(0)
            val toAdd = newCandidates.take(remainingSlots.coerceAtMost(safeTargetLimit))

            if (toAdd.isEmpty()) {
                actions.add(ClusterMergeAction.SkipAlreadyFull(matchedLog, cluster))
                continue
            }

            val (existStart, existEnd) = TripDurationUtils.resolveLogDateRange(matchedLog)
            val mergedStart = minOf(existStart, cluster.startDate)
            val mergedEnd = maxOf(existEnd, cluster.endDate)

            actions.add(
                ClusterMergeAction.MergeIntoExisting(
                    existingLog = matchedLog,
                    cluster = cluster,
                    candidatesToAdd = toAdd,
                    mergedStartDate = mergedStart,
                    mergedEndDate = mergedEnd,
                ),
            )

            // 동일 실행 내 후속 클러스터가 같은 로그와 인접할 때 슬롯·날짜·중복 키를 정확히 이어받도록 가상 갱신
            val placeholderItems = toAdd.map { cand ->
                MediaItem(
                    id = cand.sourceMediaKey,
                    localFileName = "",
                    mediaType = cand.mediaType,
                    latitude = cand.latitude,
                    longitude = cand.longitude,
                    takenAtMillis = cand.takenAtMillis,
                    durationMs = cand.durationMs,
                    sourceMediaKey = cand.sourceMediaKey,
                )
            }
            trackedLogs[matchedIndex] = matchedLog.copy(
                visitDate = mergedStart,
                endDate = mergedEnd,
                mediaItems = matchedLog.mediaItems + placeholderItems,
            )
        }

        return actions
    }
}
