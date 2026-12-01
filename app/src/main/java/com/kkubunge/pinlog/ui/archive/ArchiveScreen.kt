package com.kkubunge.pinlog.ui.archive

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.ui.theme.CoralPin
import com.kkubunge.pinlog.util.TripDurationUtils
import java.io.File

private enum class ArchiveMode(val label: String) {
    BY_REGION("지역별"),
    TIMELINE("타임라인"),
    CONQUEST("정복현황"),
}

/**
 * 다녀온 지역(시·군·섬·산) 목록, 전체 여행 타임라인, 광역자치단체별 정복현황을 탐색하는 아카이브 화면.
 */
@Composable
fun ArchiveScreen(
    catalog: KoreaMapCatalog,
    summaries: List<RegionSummary>,
    logs: List<TravelLog>,
    resolveMediaFile: (String) -> File,
    onRegionClick: (RegionSummary) -> Unit,
    onLogClick: (TravelLog) -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember { mutableStateOf(ArchiveMode.BY_REGION) }
    var searchQuery by remember { mutableStateOf("") }

    val context = LocalContext.current
    val mediaImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()
    }

    val filteredSummaries = remember(summaries, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) {
            summaries
        } else {
            summaries.filter { s ->
                s.region.displayName.lowercase().contains(q) ||
                    s.logs.any {
                        it.placeTitle.lowercase().contains(q) ||
                            it.note.lowercase().contains(q) ||
                            it.tags.any { t -> t.lowercase().contains(q) }
                    }
            }
        }
    }

    val filteredLogs = remember(logs, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val sorted = logs.sortedWith(
            compareByDescending<TravelLog> { it.visitDate }.thenByDescending { it.createdAtMillis },
        )
        if (q.isBlank()) {
            sorted
        } else {
            sorted.filter { log ->
                log.cityName.lowercase().contains(q) ||
                    log.provinceName.lowercase().contains(q) ||
                    log.placeTitle.lowercase().contains(q) ||
                    log.note.lowercase().contains(q) ||
                    log.tags.any { t -> t.lowercase().contains(q) }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("시·군, 장소, 메모, #태그 검색") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArchiveMode.entries.forEach { item ->
                FilterChip(
                    selected = mode == item,
                    onClick = { mode = item },
                    label = { Text(item.label) },
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (mode == ArchiveMode.CONQUEST) {
            ConquestStatusList(
                catalog = catalog,
                summaries = filteredSummaries,
                totalLogsCount = logs.size,
                onRegionClick = onRegionClick,
                modifier = Modifier.weight(1f),
            )
        } else if (logs.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Text(
                    text = "아직 저장된 여행 기록이 없습니다.\n+ 버튼으로 첫 여행지를 기록해 보세요!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (mode == ArchiveMode.BY_REGION) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(filteredSummaries, key = { it.region.id }) { summary ->
                    RegionSummaryCard(
                        summary = summary,
                        imageLoader = mediaImageLoader,
                        resolveMediaFile = resolveMediaFile,
                        onClick = { onRegionClick(summary) },
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(filteredLogs, key = { it.id }) { log ->
                    TimelineLogCard(
                        log = log,
                        imageLoader = mediaImageLoader,
                        resolveMediaFile = resolveMediaFile,
                        onClick = { onLogClick(log) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConquestStatusList(
    catalog: KoreaMapCatalog,
    summaries: List<RegionSummary>,
    totalLogsCount: Int,
    onRegionClick: (RegionSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val summariesByProvince = remember(summaries) {
        summaries.groupBy { it.region.provinceCode }
    }
    val siGunCount = remember(summaries) { summaries.count { it.region.category == RegionCategory.SI_GUN } }
    val islandCount = remember(summaries) { summaries.count { it.region.category == RegionCategory.ISLAND } }
    val mountainCount = remember(summaries) { summaries.count { it.region.category == RegionCategory.MOUNTAIN } }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        // 상단 전체 요약 카드 (분수 없이 방문 지역 수와 총 횟수로 표시)
        item {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "대한민국 정복 현황",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "총 ${totalLogsCount}회 방문",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = "방문 지역 ${summaries.size}곳 (시·군 ${siGunCount} · 섬 ${islandCount} · 산 ${mountainCount})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 17개 광역자치단체별 방문 횟수(시·군·섬·산 포함) 및 방문 지역 칩 목록
        items(catalog.provinces, key = { it.code }) { province ->
            val regionSummaries = summariesByProvince[province.code].orEmpty()
                .sortedByDescending { it.visitCount }
            val provinceVisitCount = regionSummaries.sumOf { it.visitCount }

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
                        Text(
                            text = province.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (provinceVisitCount > 0) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Surface(
                            color = if (provinceVisitCount > 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "${provinceVisitCount}회",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (provinceVisitCount > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }

                    if (regionSummaries.isEmpty()) {
                        Text(
                            text = "아직 방문한 지역이 없습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            regionSummaries.forEach { summary ->
                                val chipBg = when (summary.region.category) {
                                    RegionCategory.ISLAND -> Color(0xFF0284C7).copy(alpha = 0.14f)
                                    RegionCategory.MOUNTAIN -> Color(0xFF15803D).copy(alpha = 0.14f)
                                    RegionCategory.SI_GUN -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                }
                                val chipBorder = when (summary.region.category) {
                                    RegionCategory.ISLAND -> Color(0xFF0284C7).copy(alpha = 0.35f)
                                    RegionCategory.MOUNTAIN -> Color(0xFF15803D).copy(alpha = 0.35f)
                                    RegionCategory.SI_GUN -> CoralPin.copy(alpha = 0.25f)
                                }
                                val chipText = when (summary.region.category) {
                                    RegionCategory.ISLAND -> Color(0xFF0369A1)
                                    RegionCategory.MOUNTAIN -> Color(0xFF166534)
                                    RegionCategory.SI_GUN -> MaterialTheme.colorScheme.onSecondaryContainer
                                }
                                val chipLabel = if (summary.visitCount > 1) {
                                    "${summary.region.shortLabel} (${summary.visitCount}회)"
                                } else {
                                    summary.region.shortLabel
                                }
                                Surface(
                                    color = chipBg,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, chipBorder),
                                    modifier = Modifier.clickable { onRegionClick(summary) },
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = chipText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionSummaryCard(
    summary: RegionSummary,
    imageLoader: ImageLoader,
    resolveMediaFile: (String) -> File,
    onClick: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (summary.coverMediaFileName != null) {
                    AsyncImage(
                        model = resolveMediaFile(summary.coverMediaFileName),
                        imageLoader = imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = CoralPin,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.region.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "최근 방문 ${summary.latestVisitDate} · 미디어 ${summary.mediaCount}개",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val placePreview = summary.logs
                    .mapNotNull { it.placeTitle.takeIf(String::isNotBlank) }
                    .distinct()
                    .take(3)
                    .joinToString(", ")
                if (placePreview.isNotBlank()) {
                    Text(
                        text = placePreview,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, CoralPin.copy(alpha = 0.25f)),
            ) {
                Text(
                    text = "${summary.visitCount}회",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun TimelineLogCard(
    log: TravelLog,
    imageLoader: ImageLoader,
    resolveMediaFile: (String) -> File,
    onClick: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                val first = log.mediaItems.firstOrNull()
                if (first != null) {
                    AsyncImage(
                        model = resolveMediaFile(first.localFileName),
                        imageLoader = imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = log.placeTitle.ifBlank { log.cityName },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val (startDate, endDate) = remember(log) { TripDurationUtils.resolveLogDateRange(log) }
                val dateText = TripDurationUtils.formatDateRangeText(startDate, endDate)
                val durationText = TripDurationUtils.formatDurationLabel(startDate, endDate)
                Text(
                    text = "${log.provinceName} ${log.cityName} · $dateText ($durationText)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (log.note.isNotBlank()) {
                    Text(
                        text = log.note,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
