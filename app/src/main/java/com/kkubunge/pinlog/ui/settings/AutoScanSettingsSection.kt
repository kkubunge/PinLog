package com.kkubunge.pinlog.ui.settings

import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkubunge.pinlog.autoscan.AutoScanScheduleCalculator
import com.kkubunge.pinlog.autoscan.AutoScanUiState
import com.kkubunge.pinlog.autoscan.GalleryAutoScanEngine
import com.kkubunge.pinlog.autoscan.ManualScanWindowPlanner
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.AutoScanFrequency
import com.kkubunge.pinlog.model.AutoScanLookback
import com.kkubunge.pinlog.model.AutoScanRunSummary
import com.kkubunge.pinlog.model.AutoScanSettings
import com.kkubunge.pinlog.model.KoreaRegion
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class PendingPermissionAction {
    NONE,
    ENABLE_SCAN,
    RUN_NOW,
}

private val dayOfWeekOrder = listOf(
    Calendar.MONDAY,
    Calendar.TUESDAY,
    Calendar.WEDNESDAY,
    Calendar.THURSDAY,
    Calendar.FRIDAY,
    Calendar.SATURDAY,
    Calendar.SUNDAY,
)

private val quickTimePresets = listOf(
    9 to 0,
    12 to 0,
    21 to 0,
    23 to 0,
)

private val mediaLimitOptions = listOf(5, 10, 20)

/**
 * 설정 화면 내 '갤러리 자동 스캔' 서브 화면.
 * 매일/매주 지정 시각에 갤러리를 오프라인 GPS 5단계 매핑하여 자동 등록하도록 제어한다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoScanSettingsScreen(
    catalog: KoreaMapCatalog,
    settings: AutoScanSettings,
    autoScanState: AutoScanUiState,
    onBack: () -> Unit,
    onUpdateSettings: (AutoScanSettings) -> Unit,
    onRunScanNow: () -> Unit,
    onResetHistory: () -> Unit,
    onResetManualCursor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var pendingAction by remember { mutableStateOf(PendingPermissionAction.NONE) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    var showExcludedRegionPicker by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val isScanning = autoScanState is AutoScanUiState.Scanning
    val lastRun = when (autoScanState) {
        is AutoScanUiState.Idle -> autoScanState.lastRun
        is AutoScanUiState.Scanning -> null
    }
    val manualCursorEndDate = (autoScanState as? AutoScanUiState.Idle)?.manualCursorEndDate
    val nextManualWindow = remember(settings.lookback, manualCursorEndDate) {
        manualCursorEndDate?.let { cursor ->
            ManualScanWindowPlanner.computeWindow(settings.lookback.days, cursor, System.currentTimeMillis())
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val action = pendingAction
        pendingAction = PendingPermissionAction.NONE

        val hasImage = GalleryAutoScanEngine.hasImageGalleryPermission(context)
        if (!hasImage) {
            permissionNotice = "갤러리 읽기 권한이 거부되어 자동 스캔을 실행할 수 없습니다. 앱 설정에서 권한을 허용해 주세요."
            return@rememberLauncherForActivityResult
        }

        permissionNotice = if (!GalleryAutoScanEngine.hasMediaLocationPermission(context)) {
            "사진의 원본 GPS 위치를 읽으려면 '미디어 위치 정보' 권한을 허용하는 것이 좋습니다."
        } else {
            null
        }

        when (action) {
            PendingPermissionAction.ENABLE_SCAN -> {
                onUpdateSettings(settings.copy(enabled = true))
            }

            PendingPermissionAction.RUN_NOW -> {
                onRunScanNow()
            }

            PendingPermissionAction.NONE -> Unit
        }
    }

    fun requestPermissionsOrRun(action: PendingPermissionAction, includeVideosOverride: Boolean = settings.includeVideos) {
        val hasImage = GalleryAutoScanEngine.hasImageGalleryPermission(context)
        val hasVideo = !includeVideosOverride || GalleryAutoScanEngine.hasVideoGalleryPermission(context)
        val hasLocation = GalleryAutoScanEngine.hasMediaLocationPermission(context)

        if (hasImage && hasVideo && hasLocation) {
            permissionNotice = null
            when (action) {
                PendingPermissionAction.ENABLE_SCAN -> onUpdateSettings(settings.copy(enabled = true))
                PendingPermissionAction.RUN_NOW -> onRunScanNow()
                PendingPermissionAction.NONE -> Unit
            }
            return
        }

        pendingAction = action
        permissionLauncher.launch(
            GalleryAutoScanEngine.requiredPermissionsToRequest(
                includeVideos = includeVideosOverride,
                includeNotifications = settings.notifyOnAutoImport,
            ),
        )
    }

    val nextRunMillis = remember(settings) {
        if (settings.enabled) {
            AutoScanScheduleCalculator.computeNextRunMillis(settings, System.currentTimeMillis())
        } else {
            null
        }
    }

    val hasLocationPermission = GalleryAutoScanEngine.hasMediaLocationPermission(context)
    val hasImagePermission = GalleryAutoScanEngine.hasImageGalleryPermission(context)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        // 상단 바
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = "설정으로 돌아가기",
                    )
                }
                Text(
                    text = "갤러리 자동 스캔",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }

        // 권한 안내 배너
        if (!permissionNotice.isNullOrBlank() || (hasImagePermission && !hasLocationPermission)) {
            item {
                val warningText = permissionNotice
                    ?: "원본 GPS 인식을 위해 '미디어 위치 정보(ACCESS_MEDIA_LOCATION)' 권한 허용이 필요합니다."
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = warningText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 1. 자동 스캔 활성화 카드
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "정기 자동 스캔 사용",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "정해진 시간에 갤러리 사진의 GPS를 분석해 섬·산·시·군 단위로 자동 등록합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.enabled,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    requestPermissionsOrRun(PendingPermissionAction.ENABLE_SCAN)
                                } else {
                                    onUpdateSettings(settings.copy(enabled = false))
                                }
                            },
                        )
                    }

                    if (nextRunMillis != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "다음 예약: ${AutoScanScheduleCalculator.formatNextRunLabel(nextRunMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 실행 주기 및 시간 카드
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "실행 주기 및 시간",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AutoScanFrequency.entries.forEach { freq ->
                            FilterChip(
                                selected = settings.frequency == freq,
                                onClick = { onUpdateSettings(settings.copy(frequency = freq)) },
                                label = {
                                    Text(
                                        text = freq.label,
                                        fontWeight = if (settings.frequency == freq) FontWeight.Bold else FontWeight.Medium,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (settings.frequency == AutoScanFrequency.WEEKLY) {
                        Text(
                            text = "실행 요일",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            dayOfWeekOrder.forEach { dow ->
                                val selected = settings.dayOfWeek == dow
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateSettings(settings.copy(dayOfWeek = dow)) },
                                    label = {
                                        Text(
                                            text = AutoScanScheduleCalculator.dayOfWeekLabel(dow),
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Text(
                                text = "실행 시각",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = AutoScanScheduleCalculator.formatTime24(settings.hourOfDay, settings.minute),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, selectedHour, selectedMinute ->
                                        onUpdateSettings(
                                            settings.copy(
                                                hourOfDay = selectedHour,
                                                minute = selectedMinute,
                                            ),
                                        )
                                    },
                                    settings.hourOfDay,
                                    settings.minute,
                                    true,
                                ).show()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("시간 변경")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        quickTimePresets.forEach { (h, m) ->
                            val selected = settings.hourOfDay == h && settings.minute == m
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    onUpdateSettings(settings.copy(hourOfDay = h, minute = m))
                                },
                                label = { Text(AutoScanScheduleCalculator.formatTime24(h, m)) },
                            )
                        }
                    }

                    Text(
                        text = "Android 배터리 최적화 정책에 따라 실제 실행 시각은 수 분 내외 차이가 있을 수 있습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 3. 스캔 조건 및 안전 옵션 카드
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "스캔 조건 및 안전 옵션",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "스캔 대상 기간",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AutoScanLookback.entries.forEach { option ->
                                FilterChip(
                                    selected = settings.lookback == option,
                                    onClick = { onUpdateSettings(settings.copy(lookback = option)) },
                                    label = { Text(option.label) },
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "여행 기록당 최대 첨부 수",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "같은 여행에 사진이 많으면 시간대별로 균등하게 골라 저장합니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            mediaLimitOptions.forEach { limit ->
                                FilterChip(
                                    selected = settings.maxMediaPerLog == limit,
                                    onClick = { onUpdateSettings(settings.copy(maxMediaPerLog = limit)) },
                                    label = { Text("${limit}장") },
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    AutoScanSwitchRow(
                        title = "동영상도 함께 자동 스캔",
                        subtitle = "50MB 이하 동영상 포함 (끄면 사진만 스캔해 더 빠르고 용량이 절약됩니다)",
                        checked = settings.includeVideos,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(includeVideos = checked))
                            if (checked && !GalleryAutoScanEngine.hasVideoGalleryPermission(context)) {
                                requestPermissionsOrRun(
                                    action = PendingPermissionAction.NONE,
                                    includeVideosOverride = true,
                                )
                            }
                        },
                    )

                    HorizontalDivider()

                    AutoScanSwitchRow(
                        title = "스크린샷 폴더 제외",
                        subtitle = "Screenshots·스크린샷 폴더의 이미지는 스캔하지 않습니다.",
                        checked = settings.excludeScreenshots,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(excludeScreenshots = checked))
                        },
                    )

                    HorizontalDivider()

                    AutoScanSwitchRow(
                        title = "자동 등록 완료 알림",
                        subtitle = "백그라운드 스캔으로 새 기록이 추가되면 알림으로 알려줍니다.",
                        checked = settings.notifyOnAutoImport,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(notifyOnAutoImport = checked))
                        },
                    )
                }
            }
        }

        // 4. 제외 지역(거주지 등) 카드
        item {
            val excludedRegions = remember(settings.excludedRegionIds, catalog.regions) {
                settings.excludedRegionIds.mapNotNull { id -> catalog.findById(id) }
            }

            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "자동 스캔 제외 지역 (거주지 등)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "집·직장 주변처럼 매번 여행 기록으로 올리고 싶지 않은 지역을 제외할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (excludedRegions.isEmpty()) {
                        Text(
                            text = "현재 제외된 지역이 없습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            excludedRegions.forEach { region ->
                                InputChip(
                                    selected = true,
                                    onClick = {
                                        onUpdateSettings(
                                            settings.copy(
                                                excludedRegionIds = settings.excludedRegionIds.filterNot { it == region.id },
                                            ),
                                        )
                                    },
                                    label = { Text(region.displayName) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "제외 해제",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    OutlinedButton(onClick = { showExcludedRegionPicker = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("제외 지역 추가")
                    }
                }
            }
        }

        // 5. 지금 바로 스캔 & 최근 실행 이력 카드
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "즉시 실행 및 최근 결과",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    if (manualCursorEndDate != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            ) {
                                Text(
                                    text = if (nextManualWindow != null) {
                                        "다음 스캔 구간: ${nextManualWindow.label} (${nextManualWindow.dayCount}일)"
                                    } else {
                                        "다음 스캔: 전체 기간 중 아직 확인하지 않은 사진"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 8.dp),
                                )
                                if (nextManualWindow != null && manualCursorEndDate.isNotBlank()) {
                                    TextButton(onClick = onResetManualCursor) {
                                        Text("오늘부터 다시", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        if (nextManualWindow != null) {
                            Text(
                                text = "누를 때마다 '스캔 대상 기간'만큼 이전 날짜로 이어서 스캔합니다. 오늘 새로 찍은 사진은 정기 자동 스캔이나 '오늘부터 다시'로 반영됩니다.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Button(
                        onClick = { requestPermissionsOrRun(PendingPermissionAction.RUN_NOW) },
                        enabled = !isScanning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isScanning) "갤러리 스캔 중..." else "지금 바로 갤러리 스캔",
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (autoScanState is AutoScanUiState.Scanning) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (autoScanState.total > 0) {
                                LinearProgressIndicator(
                                    progress = {
                                        (autoScanState.processed.toFloat() / autoScanState.total.toFloat())
                                            .coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                text = autoScanState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (lastRun != null) {
                        HorizontalDivider()
                        LastRunSummaryCard(summary = lastRun)
                    }

                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        enabled = !isScanning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("스캔 처리 이력 초기화")
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }

    if (showExcludedRegionPicker) {
        ExcludedRegionPickerDialog(
            catalog = catalog,
            alreadyExcludedIds = settings.excludedRegionIds.toSet(),
            onDismiss = { showExcludedRegionPicker = false },
            onSelect = { region ->
                if (region.id !in settings.excludedRegionIds) {
                    onUpdateSettings(
                        settings.copy(excludedRegionIds = settings.excludedRegionIds + region.id),
                    )
                }
                showExcludedRegionPicker = false
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("스캔 처리 이력 초기화") },
            text = {
                Text(
                    "이미 스캔 완료로 표시된 미디어 기록과 수동 스캔 날짜 구간을 초기화합니다. 다음 스캔은 오늘부터 대상 기간 내 사진을 다시 확인합니다. (이미 등록된 여행 기록에 포함된 사진은 중복 추가되지 않습니다.)",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetHistory()
                        showResetConfirm = false
                    },
                ) {
                    Text("초기화")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("취소")
                }
            },
        )
    }
}

@Composable
private fun AutoScanSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun LastRunSummaryCard(summary: AutoScanRunSummary) {
    val timeLabel = remember(summary.ranAtMillis) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(summary.ranAtMillis))
    }
    val modeLabel = if (summary.isManual) "수동 실행" else "자동 실행"

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "최근 실행: $timeLabel ($modeLabel)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        if (!summary.scanRangeLabel.isNullOrBlank()) {
            Text(
                text = "스캔 구간: ${summary.scanRangeLabel}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (summary.errorMessage.isNullOrBlank() && summary.truncated) {
            Text(
                text = "사진이 많아 이번에 일부만 처리했습니다. 다시 누르면 같은 구간을 이어서 스캔합니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (summary.errorMessage.isNullOrBlank() && summary.reachedOldest) {
            Text(
                text = "갤러리의 가장 오래된 사진까지 모두 스캔했습니다. 다음 스캔은 오늘부터 다시 시작합니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (!summary.errorMessage.isNullOrBlank()) {
            Text(
                text = "오류: ${summary.errorMessage}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                text = "검사 ${summary.scannedMediaCount}건 · 매칭 ${summary.matchedMediaCount}건 · 신규 기록 ${summary.createdLogCount}건 · 병합 ${summary.updatedLogCount}건 (저장 미디어 ${summary.importedMediaCount}개)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "건너뜀: GPS 없음/해외 ${summary.skippedNoGpsOrForeignCount}건 · 제외 지역 ${summary.skippedExcludedRegionCount}건",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (summary.regionNames.isNotEmpty()) {
                Text(
                    text = "반영 지역: ${summary.regionNames.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun ExcludedRegionPickerDialog(
    catalog: KoreaMapCatalog,
    alreadyExcludedIds: Set<String>,
    onDismiss: () -> Unit,
    onSelect: (KoreaRegion) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filteredRegions = remember(query, alreadyExcludedIds, catalog.regions) {
        catalog.searchRegions(query)
            .filterNot { it.id in alreadyExcludedIds }
            .take(80)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("제외 지역 선택") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("시·군·섬·산 이름 검색") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filteredRegions, key = { it.id }) { region ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(region) },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = region.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = region.category.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (filteredRegions.isEmpty()) {
                        item {
                            Text(
                                text = "검색 결과가 없습니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기")
            }
        },
    )
}
