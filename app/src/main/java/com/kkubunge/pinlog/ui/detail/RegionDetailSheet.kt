package com.kkubunge.pinlog.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.ui.theme.CoralPin
import com.kkubunge.pinlog.util.TravelLogMerger
import com.kkubunge.pinlog.util.TripDurationUtils
import java.io.File
import java.util.Locale

/**
 * 지도 위 시/군 Pin을 터치했을 때 열리는 상세 기록 시트.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionDetailSheet(
    summary: RegionSummary,
    resolveMediaFile: (String) -> File,
    onDismiss: () -> Unit,
    onAddLogInRegion: (RegionSummary) -> Unit,
    onEditLog: (TravelLog) -> Unit,
    onDeleteLog: (String) -> Unit,
    onMergeLogs: (primaryLogId: String, otherLogIds: List<String>) -> TravelLogMerger.MergeResult,
    onOpenMedia: (MediaItem, TravelLog) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteLog by remember { mutableStateOf<TravelLog?>(null) }
    val mergeGroups = remember(summary.logs) { TravelLogMerger.findMergeGroups(summary.logs) }
    var mergingGroup by remember { mutableStateOf<List<TravelLog>?>(null) }
    var mergeNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // 메시지 to 오류 여부

    val context = LocalContext.current
    val mediaImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .build()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            // 상단 시/군 헤더
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "${summary.region.category.label} · ${summary.region.provinceName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = "방문 ${summary.visitCount}회 · 미디어 ${summary.mediaCount}개",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = summary.region.cityName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = if (summary.firstVisitDate == summary.latestVisitDate) {
                            "방문일: ${summary.latestVisitDate}"
                        } else {
                            "기간: ${summary.firstVisitDate} ~ ${summary.latestVisitDate}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { onAddLogInRegion(summary) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("기록 추가")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "닫기")
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            // 같은 지역 + 겹치거나 이어지는 기간의 기록 합치기 안내
            mergeGroups.forEach { group ->
                val groupStart = group.minOf { TripDurationUtils.resolveLogDateRange(it).first }
                val groupEnd = group.maxOf { TripDurationUtils.resolveLogDateRange(it).second }
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Text(
                            text = "같은 여행으로 보이는 기록 ${group.size}건 " +
                                "(${TripDurationUtils.formatDateRangeText(groupStart, groupEnd)})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp),
                        )
                        TextButton(onClick = { mergingGroup = group }) {
                            Text("합치기", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            mergeNotice?.let { (message, isError) ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            // 해당 시/군 내 개별 여행 기록 리스트
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp),
            ) {
                items(summary.logs, key = { it.id }) { log ->
                    TravelLogDetailCard(
                        log = log,
                        imageLoader = mediaImageLoader,
                        resolveMediaFile = resolveMediaFile,
                        onEdit = { onEditLog(log) },
                        onDelete = { pendingDeleteLog = log },
                        onMediaClick = { item -> onOpenMedia(item, log) },
                    )
                }
            }
        }
    }

    mergingGroup?.let { group ->
        MergeLogsDialog(
            group = group,
            onDismiss = { mergingGroup = null },
            onConfirm = { primary ->
                val result = onMergeLogs(primary.id, group.map { it.id }.filter { it != primary.id })
                mergeNotice = when (result) {
                    is TravelLogMerger.MergeResult.Success ->
                        "기록 ${group.size}건을 '${primary.placeTitle.ifBlank { primary.cityName }}' 하나로 합쳤습니다." to false
                    is TravelLogMerger.MergeResult.Rejected -> result.reason to true
                }
                mergingGroup = null
            },
        )
    }

    pendingDeleteLog?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLog = null },
            title = { Text("여행 기록 삭제") },
            text = {
                val label = target.placeTitle.ifBlank { target.cityName }
                Text("'$label (${target.visitDate})' 기록을 삭제할까요? 첨부된 사진·동영상도 함께 삭제됩니다.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteLog(target.id)
                        pendingDeleteLog = null
                    },
                ) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteLog = null }) {
                    Text("취소")
                }
            },
        )
    }
}

/**
 * 합칠 기록 묶음에서 대표(장소명·좌표를 남길) 기록을 고르고 합친 결과를 미리 보여주는 확인 다이얼로그.
 */
@Composable
private fun MergeLogsDialog(
    group: List<TravelLog>,
    onDismiss: () -> Unit,
    onConfirm: (TravelLog) -> Unit,
) {
    // 기본 대표: 태그(#캠핑 등)가 있는 기록 우선, 그다음 사진이 많은 기록
    var primaryId by remember(group) {
        mutableStateOf(
            group.maxWith(
                compareBy<TravelLog> { it.tags.isNotEmpty() }
                    .thenBy { it.mediaItems.size }
                    .thenByDescending { it.createdAtMillis },
            ).id,
        )
    }
    val primary = group.firstOrNull { it.id == primaryId } ?: group.first()
    val preview = remember(group, primaryId) {
        TravelLogMerger.merge(primary, group.filter { it.id != primary.id }, System.currentTimeMillis())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("여행 기록 합치기") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "남길 대표 기록을 선택하세요. 대표 기록의 장소명·위치를 유지하고, 나머지 기록의 사진·태그·메모를 옮깁니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                group.forEach { log ->
                    val (start, end) = remember(log) { TripDurationUtils.resolveLogDateRange(log) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { primaryId = log.id },
                    ) {
                        RadioButton(selected = log.id == primaryId, onClick = { primaryId = log.id })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.placeTitle.ifBlank { log.cityName },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${TripDurationUtils.formatDateRangeText(start, end)} · 미디어 ${log.mediaItems.size}개" +
                                    if (log.tags.isNotEmpty()) " · ${log.tags.joinToString(" ") { "#$it" }}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                when (preview) {
                    is TravelLogMerger.MergeResult.Success -> {
                        val merged = preview.merged
                        Text(
                            text = "합친 결과: ${TripDurationUtils.formatDateRangeText(merged.visitDate, merged.endDate)} " +
                                "(${TripDurationUtils.formatDurationLabel(merged.visitDate, merged.endDate)}) · " +
                                "미디어 ${merged.mediaItems.size}개" +
                                if (merged.tags.isNotEmpty()) " · ${merged.tags.joinToString(" ") { "#$it" }}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    is TravelLogMerger.MergeResult.Rejected -> {
                        Text(
                            text = preview.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(primary) },
                enabled = preview is TravelLogMerger.MergeResult.Success,
            ) {
                Text("합치기", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TravelLogDetailCard(
    log: TravelLog,
    imageLoader: ImageLoader,
    resolveMediaFile: (String) -> File,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMediaClick: (MediaItem) -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = CoralPin,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = log.placeTitle.ifBlank { log.cityName },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "수정",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "삭제",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            val (startDate, endDate) = remember(log) { TripDurationUtils.resolveLogDateRange(log) }
            val dateRangeText = remember(startDate, endDate) {
                TripDurationUtils.formatDateRangeText(startDate, endDate)
            }
            val durationLabel = remember(startDate, endDate) {
                TripDurationUtils.formatDurationLabel(startDate, endDate)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = dateRangeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    repeat(log.rating.coerceIn(1, 5)) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFF4A261),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            if (log.mediaItems.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(log.mediaItems, key = { it.id }) { item ->
                        val file = resolveMediaFile(item.localFileName)
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onMediaClick(item) },
                        ) {
                            AsyncImage(
                                model = file,
                                imageLoader = imageLoader,
                                contentDescription = if (item.mediaType == MediaType.VIDEO) "여행 동영상" else "여행 사진",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                            if (item.mediaType == MediaType.VIDEO) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.62f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "동영상 재생",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                item.durationMs?.let { dur ->
                                    val sec = (dur / 1000L).coerceAtLeast(0L)
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.68f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp),
                                    ) {
                                        Text(
                                            text = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (log.note.isNotBlank()) {
                Text(
                    text = log.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (log.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    log.tags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
