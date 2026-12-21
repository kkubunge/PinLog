package com.kkubunge.pinlog.util

import com.kkubunge.pinlog.autoscan.AutoGalleryClusterer
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.TravelLog

/**
 * 같은 지역(regionId) + 여행 기간이 겹치거나 인접(1일 이내)한 여행 기록을 찾아 하나로 합치는 순수 로직.
 * 기간 판정은 자동 스캔 클러스터링과 동일한 [AutoGalleryClusterer.areDateRangesOverlapOrAdjacent]를 사용한다.
 */
object TravelLogMerger {

    /** 기록 1건당 최대 첨부 수 (LogEditorSheet MAX_MEDIA_ITEMS / 자동 스캔 상한과 동일) */
    const val MAX_MEDIA_PER_LOG = AutoGalleryClusterer.ABSOLUTE_MAX_MEDIA_PER_LOG

    /** 자동 스캔이 남기는 기본 메모 (다른 메모가 있으면 합칠 때 생략) */
    const val AUTO_SCAN_NOTE = "갤러리 자동 스캔으로 등록됨"

    sealed class MergeResult {
        data class Success(val merged: TravelLog, val removedLogIds: List<String>) : MergeResult()
        data class Rejected(val reason: String) : MergeResult()
    }

    /**
     * 합칠 수 있는 기록 묶음(2건 이상)을 반환한다. 연쇄적으로 겹치는 기록(A~B, B~C)도 한 묶음으로 본다.
     * 각 묶음은 시작일 오름차순, 묶음 목록은 최신 기간 우선으로 정렬한다.
     */
    fun findMergeGroups(logs: List<TravelLog>): List<List<TravelLog>> {
        val groups = mutableListOf<List<TravelLog>>()
        for ((_, regionLogs) in logs.groupBy { it.regionId }) {
            if (regionLogs.size < 2) continue
            val sorted = regionLogs
                .map { it to TripDurationUtils.resolveLogDateRange(it) }
                .sortedWith(compareBy<Pair<TravelLog, Pair<String, String>>> { it.second.first }.thenBy { it.first.createdAtMillis })

            var current = mutableListOf<TravelLog>()
            var groupStart = ""
            var groupEnd = ""
            for ((log, range) in sorted) {
                val (start, end) = range
                if (current.isEmpty()) {
                    current.add(log)
                    groupStart = start
                    groupEnd = end
                } else if (AutoGalleryClusterer.areDateRangesOverlapOrAdjacent(groupStart, groupEnd, start, end)) {
                    current.add(log)
                    if (end > groupEnd) groupEnd = end
                } else {
                    if (current.size >= 2) groups.add(current)
                    current = mutableListOf(log)
                    groupStart = start
                    groupEnd = end
                }
            }
            if (current.size >= 2) groups.add(current)
        }
        return groups.sortedByDescending { group -> group.maxOf { TripDurationUtils.resolveLogDateRange(it).second } }
    }

    /**
     * [primary]를 대표로 [others]를 합친다. 대표 기록의 id·장소명·좌표를 유지하고
     * 기간은 전체 최소~최대, 사진은 중복 제거 후 이어 붙이며, 태그·메모는 합집합, 별점은 최고값을 쓴다.
     * 합친 미디어가 [MAX_MEDIA_PER_LOG]를 넘으면 사진 유실을 막기 위해 거부한다.
     */
    fun merge(primary: TravelLog, others: List<TravelLog>, nowMillis: Long): MergeResult {
        val targets = others.filter { it.id != primary.id }.distinctBy { it.id }
        if (targets.isEmpty()) return MergeResult.Rejected("합칠 다른 기록이 없습니다.")
        if (targets.any { it.regionId != primary.regionId }) {
            return MergeResult.Rejected("같은 지역의 기록만 합칠 수 있습니다.")
        }

        val all = listOf(primary) + targets
        val mergedMedia = dedupeMedia(
            primary.mediaItems + targets
                .flatMap { it.mediaItems }
                .sortedBy { it.takenAtMillis ?: Long.MAX_VALUE },
        )
        if (mergedMedia.size > MAX_MEDIA_PER_LOG) {
            return MergeResult.Rejected(
                "합치면 사진·동영상이 ${mergedMedia.size}개로 기록당 최대 ${MAX_MEDIA_PER_LOG}개를 넘습니다. " +
                    "${mergedMedia.size - MAX_MEDIA_PER_LOG}개 이상 삭제한 뒤 다시 시도해 주세요.",
            )
        }

        val ranges = all.map { TripDurationUtils.resolveLogDateRange(it) }
        val start = ranges.minOf { it.first }
        val end = ranges.maxOf { it.second }

        val notes = all.map { it.note.trim() }.filter { it.isNotEmpty() }.distinct()
        val meaningfulNotes = notes.filterNot { it == AUTO_SCAN_NOTE }
        val mergedNote = (meaningfulNotes.ifEmpty { notes }).joinToString("\n")

        val merged = primary.copy(
            placeTitle = primary.placeTitle.ifBlank { targets.firstOrNull { it.placeTitle.isNotBlank() }?.placeTitle.orEmpty() },
            visitDate = start,
            endDate = end,
            note = mergedNote,
            rating = all.maxOf { it.rating }.coerceIn(1, 5),
            tags = all.flatMap { it.tags }.distinct(),
            latitude = primary.latitude ?: targets.firstNotNullOfOrNull { it.latitude },
            longitude = primary.longitude ?: targets.firstNotNullOfOrNull { it.longitude },
            mediaItems = mergedMedia,
            createdAtMillis = all.minOf { it.createdAtMillis },
            updatedAtMillis = nowMillis,
        )
        return MergeResult.Success(merged, targets.map { it.id })
    }

    private fun dedupeMedia(items: List<MediaItem>): List<MediaItem> {
        val seenIds = HashSet<String>()
        val seenFiles = HashSet<String>()
        val seenSourceKeys = HashSet<String>()
        return items.filter { item ->
            val sourceKey = item.sourceMediaKey
            val duplicate = item.id in seenIds ||
                (item.localFileName.isNotBlank() && item.localFileName in seenFiles) ||
                (sourceKey != null && sourceKey in seenSourceKeys)
            if (!duplicate) {
                seenIds.add(item.id)
                if (item.localFileName.isNotBlank()) seenFiles.add(item.localFileName)
                if (sourceKey != null) seenSourceKeys.add(sourceKey)
            }
            !duplicate
        }
    }
}
