package com.kkubunge.pinlog.ui.settings

import android.content.Intent
import android.provider.DocumentsContract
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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.kkubunge.pinlog.data.PinLogRepository
import com.kkubunge.pinlog.model.AppThemeMode
import com.kkubunge.pinlog.model.AutoScanSettings
import com.kkubunge.pinlog.model.PinLogSettings
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.ui.components.UpdateCenterCard
import com.kkubunge.pinlog.update.RemoteVersionInfo
import com.kkubunge.pinlog.update.UpdateUiState
import com.kkubunge.pinlog.util.BackupArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onExportBackupZip: suspend (OutputStream) -> Result<PinLogRepository.BackupExportStats>,
    onImportBackupZip: suspend (InputStream) -> Result<Int>,
    onCheckUpdate: () -> Unit,
    onStartUpdate: (RemoteVersionInfo) -> Unit,
    onRetryInstall: (RemoteVersionInfo, String) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onToggleAutoCheckUpdate: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupNotice by remember { mutableStateOf<String?>(null) }
    var backupBusyLabel by remember { mutableStateOf<String?>(null) }
    var showAutoScanCategory by rememberSaveable { mutableStateOf(false) }
    var showUpdateCategory by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showAutoScanCategory) {
        showAutoScanCategory = false
    }
    BackHandler(enabled = showUpdateCategory) {
        showUpdateCategory = false
    }

    // 백업 가져오기: ZIP(통합 백업)과 JSON(기록만) 모두 지원 — 파일 선두 4바이트(PK 헤더)로 자동 판별
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (backupBusyLabel != null) return@rememberLauncherForActivityResult
        scope.launch {
            backupBusyLabel = "백업을 복원하는 중..."
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val head = context.contentResolver.openInputStream(uri)?.use { input ->
                        val buf = ByteArray(4)
                        val n = input.read(buf)
                        if (n > 0) buf.copyOf(n) else ByteArray(0)
                    } ?: throw IllegalStateException("파일을 열 수 없습니다.")
                    if (BackupArchive.isZipHeader(head)) {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("파일을 열 수 없습니다.")
                        onImportBackupZip(stream).getOrThrow() to true
                    } else {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                        onImportBackupJson(text).getOrThrow() to false
                    }
                }
            }
            backupBusyLabel = null
            result.fold(
                onSuccess = { (count, wasZip) ->
                    backupNotice = if (wasZip) {
                        "통합 백업(ZIP)에서 여행 기록 ${count}건과 사진·동영상을 복원했습니다."
                    } else {
                        "백업(JSON)에서 여행 기록 ${count}건을 가져왔습니다. (사진·동영상은 미포함)"
                    }
                },
                onFailure = { err -> backupNotice = "가져오기 실패: ${err.message}" },
            )
        }
    }

    // 통합 백업 저장: SAF CreateDocument 스트림에 바로 ZIP을 기록 (캐시 복제 없이 대용량 미디어 대응)
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (backupBusyLabel != null) return@rememberLauncherForActivityResult
        scope.launch {
            backupBusyLabel = "사진·동영상을 포함해 백업 파일을 만드는 중... (용량에 따라 수 분 걸릴 수 있어요)"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = context.contentResolver.openOutputStream(uri, "w")
                        ?: throw IllegalStateException("저장 위치를 열 수 없습니다.")
                    onExportBackupZip(stream).getOrThrow()
                }.onFailure {
                    // 실패한 불완전 파일은 지워 둔다
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
            }
            backupBusyLabel = null
            result.fold(
                onSuccess = { stats ->
                    val sizeMb = stats.bytesWritten / (1024.0 * 1024.0)
                    backupNotice = buildString {
                        append("통합 백업 저장 완료: 여행 기록 ${stats.logCount}건, 사진·동영상 ${stats.mediaWritten}개")
                        append(" (${String.format(Locale.KOREA, "%.1f", sizeMb)} MB)")
                        if (stats.mediaMissing > 0) append(" · 원본이 없는 파일 ${stats.mediaMissing}개는 제외")
                    }
                },
                onFailure = { err -> backupNotice = "통합 백업 실패: ${err.message}" },
            )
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
                        text = "통합 백업(ZIP)은 여행 기록과 첨부한 사진·동영상을 모두 담아 기기 이전 시 그대로 복원됩니다. " +
                            "기록만 공유(JSON)는 사진 없이 가볍게 보낼 때 사용하세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val isBusy = backupBusyLabel != null
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.KOREA).format(Date())
                                runCatching { exportZipLauncher.launch("PinLog-backup-$stamp.zip") }
                                    .onFailure { err -> backupNotice = "저장 위치 선택 화면을 열지 못했습니다: ${err.message}" }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("통합 백업 저장")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching { importLauncher.launch(arrayOf("application/zip", "application/json", "*/*")) }
                                    .onFailure { err -> backupNotice = "파일 선택 화면을 열지 못했습니다: ${err.message}" }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("백업 가져오기")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isBusy,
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
                            Text("기록만 공유 (JSON)")
                        }
                    }
                    backupBusyLabel?.let { label ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
