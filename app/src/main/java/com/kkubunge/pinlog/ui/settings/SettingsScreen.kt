package com.kkubunge.pinlog.ui.settings

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.kkubunge.pinlog.BuildConfig
import com.kkubunge.pinlog.autoscan.AutoScanScheduleCalculator
import com.kkubunge.pinlog.autoscan.AutoScanUiState
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.model.AppThemeMode
import com.kkubunge.pinlog.model.AutoScanSettings
import com.kkubunge.pinlog.model.PinLogSettings
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.ui.components.UpdateCenterCard
import com.kkubunge.pinlog.update.RemoteVersionInfo
import com.kkubunge.pinlog.update.UpdateUiState
import java.io.File

/**
 * 전국 시·군 정복 현황, 지도 표시 설정, 백업/복원 및 인앱 업데이터 화면.
 */
@Composable
fun SettingsScreen(
    catalog: KoreaMapCatalog,
    summaries: List<RegionSummary>,
    totalLogs: Int,
    settings: PinLogSettings,
    updateState: UpdateUiState,
    autoScanState: AutoScanUiState,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    onToggleColorVisited: (Boolean) -> Unit,
    onTogglePinLabels: (Boolean) -> Unit,
    onUpdateAutoScanSettings: (AutoScanSettings) -> Unit,
    onRunAutoScanNow: () -> Unit,
    onResetAutoScanHistory: () -> Unit,
    onResetAutoScanCursor: () -> Unit,
    onExportBackupJson: () -> String,
    onImportBackupJson: (String) -> Result<Int>,
    onCheckUpdate: () -> Unit,
    onStartUpdate: (RemoteVersionInfo) -> Unit,
    onRetryInstall: (RemoteVersionInfo, String) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onToggleAutoCheckUpdate: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var backupNotice by remember { mutableStateOf<String?>(null) }
    var showAutoScanCategory by rememberSaveable { mutableStateOf(false) }
    var showUpdateCategory by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showAutoScanCategory) {
        showAutoScanCategory = false
    }
    BackHandler(enabled = showUpdateCategory) {
        showUpdateCategory = false
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
        }.onSuccess { text ->
            onImportBackupJson(text).fold(
                onSuccess = { count -> backupNotice = "백업에서 여행 기록 ${count}건을 가져왔습니다." },
                onFailure = { err -> backupNotice = "가져오기 실패: ${err.message}" },
            )
        }.onFailure { err ->
            backupNotice = "파일을 읽지 못했습니다: ${err.message}"
        }
    }

    if (showAutoScanCategory) {
        AutoScanSettingsScreen(
            catalog = catalog,
            settings = settings.autoScan,
            autoScanState = autoScanState,
            onBack = { showAutoScanCategory = false },
            onUpdateSettings = onUpdateAutoScanSettings,
            onRunScanNow = onRunAutoScanNow,
            onResetHistory = onResetAutoScanHistory,
            onResetManualCursor = onResetAutoScanCursor,
            modifier = modifier,
        )
        return
    }

    if (showUpdateCategory) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = modifier.fillMaxSize(),
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = { showUpdateCategory = false }) {
                        Icon(imageVector = Icons.Default.ChevronLeft, contentDescription = "설정으로 돌아가기")
                    }
                    Text(
                        text = "업데이트",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            item {
                UpdateCenterCard(
                    updateState = updateState,
                    autoCheckOnLaunch = settings.autoCheckUpdateOnLaunch,
                    onCheckUpdate = onCheckUpdate,
                    onStartUpdate = onStartUpdate,
                    onRetryInstall = onRetryInstall,
                    onOpenPermissionSettings = onOpenPermissionSettings,
                    onToggleAutoCheck = onToggleAutoCheckUpdate,
                )
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        // 1. 화면 배경(테마) 및 지도 표시 설정
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "화면 배경(테마) 및 지도 설정",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "앱 배경과 일러스트 지도의 밝기를 폰 설정·화이트·다크 중 선택할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            val icon = when (mode) {
                                AppThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                AppThemeMode.LIGHT -> Icons.Default.LightMode
                                AppThemeMode.DARK -> Icons.Default.DarkMode
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { onChangeThemeMode(mode) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.height(16.dp),
                                    )
                                },
                                label = { Text(mode.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "다녀온 시·군 영역 색칠하기",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "방문한 시·군 행정구역을 지도 위에 민트색으로 채워줍니다. (#캠핑·#골프 제외)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.mapColorVisitedRegions,
                            onCheckedChange = onToggleColorVisited,
                        )
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "지도 핀 아래 이름 표시",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "끄면 확대했을 때만 라벨이 나타납니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.showPinLabels,
                            onCheckedChange = onTogglePinLabels,
                        )
                    }
                }
            }
        }

        // 4. 데이터 백업/복원
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "여행 기록 백업 및 복원",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "저장된 시·군 여행 기록(JSON)을 파일로 공유하거나 복원할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                    val file = File(dir, "PinLog-backup.json")
                                    file.writeText(onExportBackupJson(), Charsets.UTF_8)
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "PinLog 백업 내보내기"))
                                }.onFailure { err ->
                                    backupNotice = "내보내기 실패: ${err.message}"
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("백업 내보내기")
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("백업 가져오기")
                        }
                    }
                    backupNotice?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // 3. 갤러리 자동 스캔 카테고리 진입 항목
        item {
            val isScanningNow = autoScanState is AutoScanUiState.Scanning
            val autoScanBadge = if (isScanningNow) {
                "스캔 중..."
            } else {
                AutoScanScheduleCalculator.formatScheduleShort(settings.autoScan)
            }
            val highlightAutoScan = isScanningNow || settings.autoScan.enabled

            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAutoScanCategory = true },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "갤러리 자동 스캔",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "매일/매주 정해진 시간에 섬·산·시·군 자동 기록",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = if (highlightAutoScan) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = autoScanBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (highlightAutoScan) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "열기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 4. 업데이트 카테고리 진입 항목
        item {
            val statusBadge = when (updateState) {
                is UpdateUiState.UpdateAvailable -> "새 버전 v${updateState.info.versionName}"
                is UpdateUiState.Downloading -> "다운로드 ${(updateState.progressFraction * 100).toInt()}%"
                is UpdateUiState.NeedsInstallPermission -> "설치 권한 필요"
                is UpdateUiState.ReadyToInstall -> "설치 준비됨"
                is UpdateUiState.Checking -> "확인 중..."
                else -> "v${BuildConfig.VERSION_NAME}"
            }
            val highlightBadge = updateState is UpdateUiState.UpdateAvailable ||
                updateState is UpdateUiState.Downloading ||
                updateState is UpdateUiState.NeedsInstallPermission ||
                updateState is UpdateUiState.ReadyToInstall

            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showUpdateCategory = true },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "업데이트",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "최신 버전 확인 · 원터치 인앱 업데이트",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = if (highlightBadge) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = statusBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (highlightBadge) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "열기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}
