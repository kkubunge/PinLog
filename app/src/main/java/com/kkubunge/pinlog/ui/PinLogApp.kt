package com.kkubunge.pinlog.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.kkubunge.pinlog.autoscan.AutoScanScheduler
import com.kkubunge.pinlog.autoscan.GalleryAutoScanEngine
import com.kkubunge.pinlog.data.PinLogRepository
import com.kkubunge.pinlog.model.AppThemeMode
import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.ui.archive.ArchiveScreen
import com.kkubunge.pinlog.ui.components.KoreaIllustratedMap
import com.kkubunge.pinlog.ui.components.MediaViewerDialog
import com.kkubunge.pinlog.ui.components.UpdateBannerCard
import com.kkubunge.pinlog.ui.detail.RegionDetailSheet
import com.kkubunge.pinlog.ui.editor.LogEditorSheet
import com.kkubunge.pinlog.ui.settings.SettingsScreen
import com.kkubunge.pinlog.ui.theme.CoralPin
import com.kkubunge.pinlog.ui.theme.PinLogTheme
import com.kkubunge.pinlog.update.AppUpdater
import com.kkubunge.pinlog.util.MapMarkerKind
import com.kkubunge.pinlog.util.resolveMarkerKind

private enum class PinLogTab(val label: String, val icon: ImageVector) {
    MAP("지도", Icons.Default.Map),
    ARCHIVE("아카이브", Icons.Default.CollectionsBookmark),
    SETTINGS("설정", Icons.Default.Settings),
}

@Composable
fun PinLogApp(
    repository: PinLogRepository,
    updater: AppUpdater,
    autoScanEngine: GalleryAutoScanEngine,
    sharedMediaFlow: StateFlow<SharedMediaPayload?> = remember { MutableStateFlow(null) },
    onConsumeSharedMedia: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val db by repository.database.collectAsState()
    val summaries by repository.regionSummaries.collectAsState()
    val updateState by updater.state.collectAsState()
    val autoScanState by autoScanEngine.uiState.collectAsState()
    val sharedPayload by sharedMediaFlow.collectAsState()

    var currentTab by remember { mutableStateOf(PinLogTab.MAP) }
    var activeRegionId by remember { mutableStateOf<String?>(null) }
    var editorVisible by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<TravelLog?>(null) }
    var editorPreselectedRegion by remember { mutableStateOf<KoreaRegion?>(null) }
    var editorInitialSharedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var viewingMedia by remember { mutableStateOf<Pair<MediaItem, TravelLog>?>(null) }
    var markerFilter by remember { mutableStateOf<Set<MapMarkerKind>>(emptySet()) }

    // 외부 갤러리 앱에서 '공유 -> PinLog'로 넘어온 사진·동영상을 즉시 새 기록 화면으로 연결
    LaunchedEffect(sharedPayload?.requestId) {
        val payload = sharedPayload ?: return@LaunchedEffect
        if (payload.uris.isNotEmpty()) {
            currentTab = PinLogTab.MAP
            editingLog = null
            editorPreselectedRegion = null
            editorInitialSharedUris = payload.uris
            editorVisible = true
            onConsumeSharedMedia()
        }
    }

    val activeSummary = remember(summaries, activeRegionId) {
        activeRegionId?.let { id -> summaries.firstOrNull { it.region.id == id } }
    }

    // 아카이브·설정 탭에서 뒤로가기하면 지도 탭으로 먼저 이동하고,
    // 지도 탭에서 한 번 더 뒤로가기할 때 앱이 종료되도록 처리한다.
    // (SettingsScreen 내부 서브 화면의 BackHandler가 더 안쪽에서 등록되므로 서브 화면 닫기가 우선 동작함)
    BackHandler(
        enabled = currentTab != PinLogTab.MAP &&
            activeSummary == null &&
            !editorVisible &&
            viewingMedia == null,
    ) {
        currentTab = PinLogTab.MAP
    }

    val isSystemDark = isSystemInDarkTheme()
    val darkTheme = when (db.settings.themeMode) {
        AppThemeMode.SYSTEM -> isSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
    }

    PinLogTheme(darkTheme = darkTheme) {
        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .statusBarsPadding(),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Explore,
                                    contentDescription = null,
                                    tint = CoralPin,
                                    modifier = Modifier.size(26.dp),
                                )
                                Column {
                                    Text(
                                        text = "PinLog",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                    Text(
                                        text = "대한민국 여행 발자국 지도",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "${summaries.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "/ ${repository.catalog.regions.size}곳 · ${db.logs.size}건",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }

                    UpdateBannerCard(
                        updateState = updateState,
                        skippedVersionCode = db.settings.skippedUpdateVersionCode,
                        onStartUpdate = { updater.startDownloadAndInstall(it) },
                        onRetryInstall = { info, path -> updater.triggerInstallAgain(info, path) },
                        onOpenPermissionSettings = { updater.openUnknownSourcesSettings(context) },
                        onSkipVersion = { code ->
                            repository.updateSettings { it.copy(skippedUpdateVersionCode = code) }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            },
            bottomBar = {
                NavigationBar {
                    PinLogTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            },
            floatingActionButton = {
                if (currentTab == PinLogTab.MAP) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            editingLog = null
                            editorPreselectedRegion = null
                            editorVisible = true
                        },
                        containerColor = CoralPin,
                        contentColor = androidx.compose.ui.graphics.Color.White,
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("여행 기록", fontWeight = FontWeight.Bold) },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when (currentTab) {
                    PinLogTab.MAP -> {
                        // 지도 상단 마커 종류 필터 (비어 있으면 전체). 마커 모양 판정과 같은 규칙(resolveMarkerKind)을 사용
                        val markerKindCounts = remember(summaries) {
                            summaries.groupingBy { resolveMarkerKind(it) }.eachCount()
                        }
                        val filteredSummaries = remember(summaries, markerFilter) {
                            if (markerFilter.isEmpty()) summaries else summaries.filter { resolveMarkerKind(it) in markerFilter }
                        }
                        KoreaIllustratedMap(
                            provinces = repository.catalog.provinces,
                            summaries = filteredSummaries,
                            selectedRegionId = activeRegionId,
                            colorVisitedRegions = db.settings.mapColorVisitedRegions,
                            showPinLabels = db.settings.showPinLabels,
                            darkTheme = darkTheme,
                            onPinClick = { summary -> activeRegionId = summary.region.id },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (summaries.isNotEmpty()) {
                            MapMarkerFilterBar(
                                selected = markerFilter,
                                counts = markerKindCounts,
                                onToggle = { kind ->
                                    markerFilter = if (kind in markerFilter) markerFilter - kind else markerFilter + kind
                                },
                                onClear = { markerFilter = emptySet() },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(top = 10.dp, start = 10.dp, end = 64.dp),
                            )
                        }
                    }

                    PinLogTab.ARCHIVE -> {
                        ArchiveScreen(
                            catalog = repository.catalog,
                            summaries = summaries,
                            logs = db.logs,
                            resolveMediaFile = repository::getMediaFile,
                            onRegionClick = { summary -> activeRegionId = summary.region.id },
                            onLogClick = { log -> activeRegionId = log.regionId },
                        )
                    }

                    PinLogTab.SETTINGS -> {
                        SettingsScreen(
                            catalog = repository.catalog,
                            summaries = summaries,
                            totalLogs = db.logs.size,
                            settings = db.settings,
                            updateState = updateState,
                            autoScanState = autoScanState,
                            onChangeThemeMode = { mode ->
                                repository.updateSettings { it.copy(themeMode = mode) }
                            },
                            onToggleColorVisited = { enabled ->
                                repository.updateSettings { it.copy(mapColorVisitedRegions = enabled) }
                            },
                            onTogglePinLabels = { enabled ->
                                repository.updateSettings { it.copy(showPinLabels = enabled) }
                            },
                            onUpdateAutoScanSettings = { updated ->
                                repository.updateSettings { it.copy(autoScan = updated) }
                                AutoScanScheduler.syncSchedule(context, updated)
                            },
                            onRunAutoScanNow = {
                                coroutineScope.launch {
                                    autoScanEngine.runScan(isManual = true)
                                }
                            },
                            onResetAutoScanHistory = {
                                autoScanEngine.clearProcessedHistory()
                            },
                            onResetAutoScanCursor = {
                                autoScanEngine.resetManualCursor()
                            },
                            onExportBackupJson = repository::exportBackupJson,
                            onImportBackupJson = repository::importBackupJson,
                            onExportBackupZip = { output ->
                                repository.awaitPendingWrites()
                                repository.exportBackupZip(output)
                            },
                            onImportBackupZip = { input -> repository.importBackupZip(input) },
                            onCheckUpdate = { updater.checkForUpdate(silentIfUpToDate = false) },
                            onStartUpdate = { updater.startDownloadAndInstall(it) },
                            onRetryInstall = { info, path -> updater.triggerInstallAgain(info, path) },
                            onOpenPermissionSettings = { updater.openUnknownSourcesSettings(context) },
                            onToggleAutoCheckUpdate = { enabled ->
                                repository.updateSettings { it.copy(autoCheckUpdateOnLaunch = enabled) }
                            },
                        )
                    }
                }
            }
        }
    }

    // 핀 클릭 시 시/군 상세 시트
    activeSummary?.let { summary ->
        RegionDetailSheet(
            summary = summary,
            resolveMediaFile = repository::getMediaFile,
            onDismiss = { activeRegionId = null },
            onAddLogInRegion = { targetSummary ->
                editingLog = null
                editorPreselectedRegion = targetSummary.region
                editorVisible = true
            },
            onEditLog = { log ->
                editingLog = log
                editorPreselectedRegion = null
                editorVisible = true
            },
            onDeleteLog = { logId ->
                repository.deleteLog(logId)
            },
            onMergeLogs = { primaryId, otherIds ->
                repository.mergeLogs(primaryId, otherIds)
            },
            onOpenMedia = { item, log ->
                viewingMedia = item to log
            },
        )
    }

    // 새 기록 추가 / 기존 기록 수정 시트
    if (editorVisible) {
        LogEditorSheet(
            catalog = repository.catalog,
            initialLog = editingLog,
            preselectedRegion = editorPreselectedRegion,
            initialSharedUris = editorInitialSharedUris,
            copyMedia = { uri -> repository.copyMediaToInternal(uri) },
            resolveMediaFile = repository::getMediaFile,
            onAddCustomRegion = { name, category, provCode, lat, lng ->
                repository.addCustomRegion(name, category, provCode, lat, lng)
            },
            onDismiss = {
                editorVisible = false
                editingLog = null
                editorPreselectedRegion = null
                editorInitialSharedUris = emptyList()
            },
            onSave = { savedLog ->
                repository.upsertLog(savedLog)
                activeRegionId = savedLog.regionId
                editorVisible = false
                editingLog = null
                editorPreselectedRegion = null
                editorInitialSharedUris = emptyList()
            },
            onDiscardMedia = { fileNames -> repository.deleteUnreferencedMediaFiles(fileNames) },
        )
    }

    // 전체 화면 사진/동영상 뷰어
    viewingMedia?.let { (mediaItem, parentLog) ->
        MediaViewerDialog(
            mediaItem = mediaItem,
            mediaFile = repository.getMediaFile(mediaItem.localFileName),
            title = parentLog.placeTitle.ifBlank { "${parentLog.cityName} · ${parentLog.visitDate}" },
            onDismiss = { viewingMedia = null },
        )
    }
}

/**
 * 지도 상단 마커 종류 필터 칩 바 (전체 / 시·군 / 산 / 섬 / #캠핑 / #골프, 다중 선택).
 * 기록이 없는 종류는 숨기고, 선택이 비어 있으면 전체 표시.
 */
@Composable
private fun MapMarkerFilterBar(
    selected: Set<MapMarkerKind>,
    counts: Map<MapMarkerKind, Int>,
    onToggle: (MapMarkerKind) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val available = MapMarkerKind.entries.filter { (counts[it] ?: 0) > 0 }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 2.dp,
        modifier = modifier,
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            item(key = "ALL") {
                FilterChip(
                    selected = selected.isEmpty(),
                    onClick = onClear,
                    label = { Text("전체", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.height(30.dp),
                )
            }
            items(available, key = { it.name }) { kind ->
                val isOn = kind in selected
                FilterChip(
                    selected = isOn,
                    onClick = { onToggle(kind) },
                    label = {
                        Text(
                            text = "${kind.label} ${counts[kind] ?: 0}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isOn) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    modifier = Modifier.height(30.dp),
                )
            }
        }
    }
}
