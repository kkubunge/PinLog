package com.kkubunge.pinlog.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import com.kkubunge.pinlog.data.KoreaMapCatalog
import com.kkubunge.pinlog.location.KoreaRegionResolver
import com.kkubunge.pinlog.location.MediaMetadataExtractor
import com.kkubunge.pinlog.model.KoreaRegion
import com.kkubunge.pinlog.model.MediaItem
import com.kkubunge.pinlog.model.MediaType
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.TravelLog
import com.kkubunge.pinlog.util.TagUtils
import com.kkubunge.pinlog.util.TripDurationUtils
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private const val MAX_MEDIA_ITEMS = 20
private val presetTags = listOf("캠핑", "골프", "바다", "산", "맛집", "카페", "가족여행", "혼여행", "야경", "드라이브")

/**
 * 사진·동영상 업로드 시 GPS를 자동 분석하여 시/군을 작성하고 여행 기록을 저장하는 시트.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogEditorSheet(
    catalog: KoreaMapCatalog,
    initialLog: TravelLog? = null,
    preselectedRegion: KoreaRegion? = null,
    initialSharedUris: List<Uri> = emptyList(),
    copyMedia: suspend (Uri) -> MediaItem?,
    resolveMediaFile: (String) -> File,
    onAddCustomRegion: (name: String, category: RegionCategory, provinceCode: String, lat: Double?, lng: Double?) -> KoreaRegion?,
    onDismiss: () -> Unit,
    onSave: (TravelLog) -> Unit,
    /** 이 화면에서 새로 복사했지만 저장되지 않은 미디어 파일명(고아 파일) 정리 콜백 */
    onDiscardMedia: (List<String>) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val regionResolver = remember(context, catalog) { KoreaRegionResolver(context, catalog) }

    val mediaImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()
    }

    var selectedRegion by remember {
        mutableStateOf(
            initialLog?.let { catalog.findById(it.regionId) } ?: preselectedRegion,
        )
    }
    var placeTitle by remember { mutableStateOf(initialLog?.placeTitle.orEmpty()) }
    val initialDateRange = remember(initialLog) {
        initialLog?.let { TripDurationUtils.resolveLogDateRange(it) }
    }
    var visitDate by remember {
        mutableStateOf(
            initialDateRange?.first
                ?: MediaMetadataExtractor.formatEpochToDateString(System.currentTimeMillis()),
        )
    }
    var endDate by remember {
        mutableStateOf(
            initialDateRange?.second ?: visitDate,
        )
    }
    var rating by remember { mutableIntStateOf(initialLog?.rating ?: 5) }
    var selectedTags by remember { mutableStateOf(initialLog?.tags?.toSet() ?: emptySet()) }
    var customTagInput by remember { mutableStateOf("") }
    var note by remember { mutableStateOf(initialLog?.note.orEmpty()) }
    var mediaItems by remember { mutableStateOf(initialLog?.mediaItems ?: emptyList()) }
    // 이 화면을 연 뒤 내부 저장소로 새로 복사한 파일명 (취소·제거 시 고아 파일 정리용)
    var sessionAddedFileNames by remember { mutableStateOf(setOf<String>()) }
    var detectedLat by remember { mutableStateOf(initialLog?.latitude) }
    var detectedLng by remember { mutableStateOf(initialLog?.longitude) }

    var isAnalyzingMedia by remember { mutableStateOf(false) }
    var gpsStatusMessage by remember { mutableStateOf<String?>(null) }
    var gpsFound by remember { mutableStateOf<Boolean?>(null) }
    var showRegionPicker by remember { mutableStateOf(false) }
    var showInAppGallery by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val hasUnsavedChanges = remember(
        selectedRegion,
        placeTitle,
        note,
        mediaItems,
        selectedTags,
        initialLog,
        preselectedRegion,
    ) {
        if (initialLog == null) {
            mediaItems.isNotEmpty() || placeTitle.isNotBlank() || note.isNotBlank() || selectedTags.isNotEmpty() ||
                (selectedRegion != null && selectedRegion?.id != preselectedRegion?.id)
        } else {
            selectedRegion?.id != initialLog.regionId ||
                placeTitle != initialLog.placeTitle ||
                note != initialLog.note ||
                mediaItems != initialLog.mediaItems ||
                selectedTags != initialLog.tags.toSet()
        }
    }

    // 저장 없이 닫을 때: 이 화면에서 새로 복사한 파일은 어디에도 참조되지 않으므로 모두 정리 대상
    fun discardAndDismiss() {
        if (sessionAddedFileNames.isNotEmpty()) {
            onDiscardMedia(sessionAddedFileNames.toList())
        }
        onDismiss()
    }

    fun requestClose() {
        if (hasUnsavedChanges) {
            showDiscardConfirm = true
        } else {
            discardAndDismiss()
        }
    }

    fun addCustomTagsFromInput() {
        val parsed = TagUtils.parseTags(customTagInput)
        if (parsed.isNotEmpty()) {
            selectedTags = selectedTags + parsed
        }
        customTagInput = ""
    }

    fun handlePickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val remaining = (MAX_MEDIA_ITEMS - mediaItems.size).coerceAtLeast(0)
        if (remaining == 0) {
            gpsFound = false
            gpsStatusMessage = "사진·동영상은 기록당 최대 ${MAX_MEDIA_ITEMS}개까지 첨부할 수 있습니다."
            return
        }
        val targetUris = uris.take(remaining)
        scope.launch {
            isAnalyzingMedia = true
            gpsStatusMessage = "사진·동영상의 GPS 위치 정보를 분석하고 있습니다..."
            gpsFound = null

            val newlyAdded = mutableListOf<MediaItem>()
            for (uri in targetUris) {
                val item = copyMedia(uri)
                if (item != null) {
                    newlyAdded.add(item)
                }
            }

            if (newlyAdded.isNotEmpty()) {
                sessionAddedFileNames = sessionAddedFileNames + newlyAdded.map { it.localFileName }
                val combinedMedia = mediaItems + newlyAdded
                mediaItems = combinedMedia
                val firstWithGps = newlyAdded.firstOrNull { it.latitude != null && it.longitude != null }

                // 첨부된 사진·동영상 전체의 촬영 날짜 범위를 기준으로 시작일·종료일(1박 2일 등) 자동 산출
                TripDurationUtils.extractDateRangeFromMedia(combinedMedia)?.let { (minD, maxD) ->
                    visitDate = minD
                    endDate = maxD
                }

                if (firstWithGps != null && firstWithGps.latitude != null && firstWithGps.longitude != null) {
                    detectedLat = firstWithGps.latitude
                    detectedLng = firstWithGps.longitude
                    val resolved = regionResolver.resolve(firstWithGps.latitude, firstWithGps.longitude)
                    if (resolved.region != null) {
                        selectedRegion = resolved.region
                        if (placeTitle.isBlank() && resolved.suggestedPlaceTitle.isNotBlank()) {
                            placeTitle = resolved.suggestedPlaceTitle
                        }
                        gpsFound = true
                        gpsStatusMessage = "GPS 자동 인식 완료: ${resolved.region.displayName}" +
                            if (resolved.fullAddress.isNotBlank()) "\n(${resolved.fullAddress})" else ""
                    } else if (!resolved.isKorea) {
                        gpsFound = false
                        gpsStatusMessage = "대한민국 외 위치의 GPS가 감지되었습니다. 국내 시/군을 직접 선택해 주세요."
                    } else {
                        gpsFound = false
                        gpsStatusMessage = "GPS 좌표에서 시/군을 확정하지 못해 직접 선택이 필요합니다."
                    }
                } else {
                    gpsFound = false
                    gpsStatusMessage = "선택한 사진·동영상에 GPS 위치 정보가 없습니다. 아래에서 시/군을 직접 선택하거나 '원본 파일 선택'을 이용해 주세요."
                }
            } else {
                gpsFound = false
                gpsStatusMessage = "미디어를 불러오지 못했습니다. 다시 시도해 주세요."
            }
            isAnalyzingMedia = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(MAX_MEDIA_ITEMS),
    ) { uris ->
        handlePickedUris(uris)
    }

    // 갤러리에서 '공유 -> PinLog'로 전달된 사진·동영상을 열자마자 자동 첨부 및 GPS·날짜 분석
    LaunchedEffect(initialSharedUris) {
        if (initialSharedUris.isNotEmpty()) {
            handlePickedUris(initialSharedUris)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        handlePickedUris(uris)
    }

    fun hasReadMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (hasReadMediaPermission()) {
            showInAppGallery = true
        } else {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
            )
        }
    }

    fun launchGalleryWithLocationPermission() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
                add(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else if (hasReadMediaPermission()) {
            showInAppGallery = true
        } else {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
            )
        }
    }

    // 스와이프로 실수 닫힘이 발생하지 않도록 전체 화면 고정 다이얼로그로 표시한다.
    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        BackHandler { requestClose() }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = if (initialLog == null) "새 여행 기록하기" else "여행 기록 수정",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    IconButton(onClick = { requestClose() }) {
                        Icon(Icons.Default.Close, contentDescription = "닫기")
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {

            // 1. 사진·동영상 업로드 및 GPS 자동 인식 카드
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "사진 · 동영상 업로드 (${mediaItems.size}/$MAX_MEDIA_ITEMS · GPS 자동 인식)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { launchGalleryWithLocationPermission() },
                            enabled = !isAnalyzingMedia,
                            modifier = Modifier.weight(1.2f),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("갤러리에서 추가")
                        }
                        OutlinedButton(
                            onClick = { documentPickerLauncher.launch(arrayOf("image/*", "video/*")) },
                            enabled = !isAnalyzingMedia,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("원본 파일")
                        }
                    }

                    if (isAnalyzingMedia) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = gpsStatusMessage ?: "분석 중...",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else if (!gpsStatusMessage.isNullOrBlank()) {
                        Surface(
                            color = when (gpsFound) {
                                true -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                false -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                null -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (gpsFound == true) Icons.Default.GpsFixed else Icons.Default.LocationOff,
                                    contentDescription = null,
                                    tint = if (gpsFound == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = gpsStatusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    if (mediaItems.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(mediaItems, key = { it.id }) { item ->
                                Box(
                                    modifier = Modifier
                                        .size(86.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    AsyncImage(
                                        model = resolveMediaFile(item.localFileName),
                                        imageLoader = mediaImageLoader,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                    if (item.mediaType == MediaType.VIDEO) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .size(26.dp)
                                                .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                                        )
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable {
                                                mediaItems = mediaItems.filterNot { it.id == item.id }
                                            },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "첨부 제거",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. 시/군 선택 (자동 채움 또는 수동 변경)
            OutlinedCard(
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRegionPicker = true },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                ) {
                    Column {
                        Text(
                            text = "지역 (시 · 군 · 섬 · 산)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = selectedRegion?.displayName ?: "시·군·섬·산을 선택해 주세요 (필수)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedRegion != null) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                        )
                    }
                    TextButton(onClick = { showRegionPicker = true }) {
                        Text(if (selectedRegion == null) "선택" else "변경")
                    }
                }
            }

            // 3. 세부 장소명 & 방문 기간 (사진 날짜 기준 자동 계산: 당일치기 / N박 M일)
            OutlinedTextField(
                value = placeTitle,
                onValueChange = { placeTitle = it },
                label = { Text("세부 장소명 (예: 경포해변, 한옥마을)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val durationLabel = TripDurationUtils.formatDurationLabel(visitDate, endDate)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "방문 날짜",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = durationLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = visitDate,
                        onValueChange = { next ->
                            visitDate = next
                            if (endDate.isBlank() || endDate < next) {
                                endDate = next
                            }
                        },
                        label = { Text("시작일") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = endDate,
                        onValueChange = { endDate = it },
                        label = { Text("종료일") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 4. 별점
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "여행 만족도",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row {
                    for (star in 1..5) {
                        IconButton(onClick = { rating = star }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (star <= rating) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = "${star}점",
                                tint = if (star <= rating) Color(0xFFF4A261) else MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }

            // 5. 태그 칩 (프리셋 10종 + 사용자 커스텀 태그 직접 입력)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "여행 테마 태그",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val customTags = remember(selectedTags) { selectedTags.filterNot { it in presetTags } }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    presetTags.forEach { tag ->
                        val selected = tag in selectedTags
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedTags = if (selected) selectedTags - tag else selectedTags + tag
                            },
                            label = { Text("#$tag") },
                        )
                    }
                    customTags.forEach { tag ->
                        FilterChip(
                            selected = true,
                            onClick = { selectedTags = selectedTags - tag },
                            label = { Text("#$tag") },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "태그 제거",
                                    modifier = Modifier.size(14.dp),
                                )
                            },
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = customTagInput,
                        onValueChange = { next ->
                            // 쉼표 입력 시 즉시 태그로 확정 (예: "올레길," → #올레길)
                            if (next.endsWith(",")) {
                                customTagInput = next
                                addCustomTagsFromInput()
                            } else {
                                customTagInput = next.take(TagUtils.MAX_TAG_LENGTH * 3)
                            }
                        },
                        label = { Text("나만의 태그 추가 (예: 올레길, 오름)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addCustomTagsFromInput() }),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { addCustomTagsFromInput() },
                        enabled = TagUtils.parseTags(customTagInput).isNotEmpty(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("추가")
                    }
                }
            }

            // 6. 메모
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("여행 기록 메모") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            // 7. 저장 버튼
            Button(
                onClick = {
                    val region = selectedRegion ?: return@Button
                    val now = System.currentTimeMillis()
                    val cleanDate = visitDate.trim().ifBlank {
                        MediaMetadataExtractor.formatEpochToDateString(now)
                    }
                    val cleanEndDate = endDate.trim().ifBlank { cleanDate }.let {
                        if (it >= cleanDate) it else cleanDate
                    }
                    // 입력창에 남아 있는 커스텀 태그도 저장에 포함
                    val finalTags = (selectedTags + TagUtils.parseTags(customTagInput)).toList()
                    // 이 화면에서 복사했지만 저장 목록에서 빠진 파일(X로 제거)은 고아 파일이므로 정리
                    val keptFiles = mediaItems.map { it.localFileName }.toSet()
                    val orphanFiles = sessionAddedFileNames.filterNot { it in keptFiles }
                    if (orphanFiles.isNotEmpty()) {
                        onDiscardMedia(orphanFiles)
                    }
                    val log = TravelLog(
                        id = initialLog?.id ?: UUID.randomUUID().toString(),
                        regionId = region.id,
                        provinceName = region.provinceName,
                        cityName = region.cityName,
                        placeTitle = placeTitle.trim(),
                        visitDate = cleanDate,
                        endDate = cleanEndDate,
                        note = note.trim(),
                        rating = rating,
                        tags = finalTags,
                        latitude = detectedLat ?: region.centerLat,
                        longitude = detectedLng ?: region.centerLng,
                        mediaItems = mediaItems,
                        createdAtMillis = initialLog?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                    )
                    onSave(log)
                },
                enabled = selectedRegion != null && !isAnalyzingMedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Icon(Icons.Default.Check, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (selectedRegion != null) {
                        "${selectedRegion!!.shortLabel} 핀에 저장하기"
                    } else {
                        "시·군·섬·산을 먼저 선택해 주세요"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("작성 취소") },
            text = { Text("작성 중인 여행 기록이 저장되지 않았습니다. 정말 닫을까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        discardAndDismiss()
                    },
                ) {
                    Text("닫기", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("계속 작성")
                }
            },
        )
    }

    if (showRegionPicker) {
        val defaultProvCode = selectedRegion?.provinceCode
            ?: detectedLat?.let { lat ->
                detectedLng?.let { lng -> catalog.findByPointOffline(lat, lng)?.provinceCode }
            }
            ?: catalog.provinces.firstOrNull()?.code
            ?: "11"

        RegionPickerDialog(
            catalog = catalog,
            selectedRegionId = selectedRegion?.id,
            defaultProvinceCode = defaultProvCode,
            detectedLat = detectedLat,
            detectedLng = detectedLng,
            onAddCustomRegion = onAddCustomRegion,
            onSelect = { region ->
                selectedRegion = region
                showRegionPicker = false
            },
            onDismiss = { showRegionPicker = false },
        )
    }

    if (showInAppGallery) {
        MediaGalleryPickerDialog(
            maxSelection = (MAX_MEDIA_ITEMS - mediaItems.size).coerceAtLeast(1),
            onDismiss = { showInAppGallery = false },
            onConfirm = { pickedUris ->
                showInAppGallery = false
                handlePickedUris(pickedUris)
            },
        )
    }
}

@Composable
private fun RegionPickerDialog(
    catalog: KoreaMapCatalog,
    selectedRegionId: String?,
    defaultProvinceCode: String,
    detectedLat: Double?,
    detectedLng: Double?,
    onAddCustomRegion: (name: String, category: RegionCategory, provinceCode: String, lat: Double?, lng: Double?) -> KoreaRegion?,
    onSelect: (KoreaRegion) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<RegionCategory?>(null) } // null = 전체
    var selectedProvinceShort by remember { mutableStateOf("전체") }
    var showAddCustomDialog by remember { mutableStateOf(false) }

    val provinceTabs = remember(catalog) {
        listOf("전체") + catalog.provinces.map { it.shortName }
    }

    val filtered = remember(query, selectedCategory, selectedProvinceShort, catalog.regions) {
        var base = catalog.searchRegions(query)
        if (selectedCategory != null) {
            base = base.filter { it.category == selectedCategory }
        }
        if (selectedProvinceShort != "전체") {
            base = base.filter { it.provinceShort == selectedProvinceShort }
        }
        base
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "시 · 군 · 섬 · 산 선택 (${filtered.size}곳)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "닫기")
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("검색 (예: 원적산, 굴업도, 강릉, 제주도)") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 카테고리 탭: 전체 / 시·군 / 섬 / 산
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("전체") },
                    )
                    RegionCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.label) },
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(provinceTabs) { tab ->
                        FilterChip(
                            selected = selectedProvinceShort == tab,
                            onClick = { selectedProvinceShort = tab },
                            label = { Text(tab) },
                        )
                    }
                }

                HorizontalDivider()

                if (filtered.isEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                    ) {
                        Text(
                            text = if (query.isNotBlank()) {
                                "'${query.trim()}' 지역이 목록에 없습니다."
                            } else {
                                "일치하는 지역이 없습니다."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { showAddCustomDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (query.isNotBlank()) "'${query.trim()}' 직접 추가하기" else "새 지역 직접 추가하기",
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                    ) {
                        items(filtered, key = { it.id }) { region ->
                            val isSelected = region.id == selectedRegionId
                            Surface(
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(region) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Surface(
                                            color = when (region.category) {
                                                RegionCategory.ISLAND -> Color(0xFF0284C7).copy(alpha = 0.16f)
                                                RegionCategory.MOUNTAIN -> Color(0xFF15803D).copy(alpha = 0.16f)
                                                RegionCategory.SI_GUN -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = region.category.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = when (region.category) {
                                                    RegionCategory.ISLAND -> Color(0xFF0369A1)
                                                    RegionCategory.MOUNTAIN -> Color(0xFF166534)
                                                    RegionCategory.SI_GUN -> MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = region.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showAddCustomDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (query.isNotBlank()) "'${query.trim()}' 직접 추가" else "목록에 없는 지역 직접 추가",
                        )
                    }
                }
            }
        }
    }

    if (showAddCustomDialog) {
        AddCustomRegionDialog(
            catalog = catalog,
            initialName = query.trim(),
            initialCategory = selectedCategory ?: inferCategoryFromName(query.trim()),
            initialProvinceCode = defaultProvinceCode,
            detectedLat = detectedLat,
            detectedLng = detectedLng,
            onDismiss = { showAddCustomDialog = false },
            onConfirm = { name, category, provCode ->
                val created = onAddCustomRegion(name, category, provCode, detectedLat, detectedLng)
                showAddCustomDialog = false
                if (created != null) {
                    onSelect(created)
                }
            },
        )
    }
}

private fun inferCategoryFromName(name: String): RegionCategory {
    val clean = name.trim()
    return when {
        clean.endsWith("산") || clean.endsWith("봉") || clean.endsWith("오름") || clean.endsWith("령") || clean.endsWith("재") ->
            RegionCategory.MOUNTAIN
        clean.endsWith("도") || clean.endsWith("섬") ->
            RegionCategory.ISLAND
        else -> RegionCategory.MOUNTAIN
    }
}

@Composable
private fun AddCustomRegionDialog(
    catalog: KoreaMapCatalog,
    initialName: String,
    initialCategory: RegionCategory,
    initialProvinceCode: String,
    detectedLat: Double?,
    detectedLng: Double?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, category: RegionCategory, provinceCode: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var category by remember { mutableStateOf(initialCategory) }
    var provinceCode by remember { mutableStateOf(initialProvinceCode) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "새 지역 직접 추가",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { next ->
                        name = next
                        val trimmed = next.trim()
                        if (trimmed.endsWith("산") || trimmed.endsWith("봉") || trimmed.endsWith("오름")) {
                            category = RegionCategory.MOUNTAIN
                        } else if (trimmed.endsWith("도") || trimmed.endsWith("섬")) {
                            category = RegionCategory.ISLAND
                        }
                    },
                    label = { Text("지역 이름 (예: 원적산, 소무의도)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "구분",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegionCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.label) },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "소속 시·도",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(catalog.provinces, key = { it.code }) { prov ->
                            FilterChip(
                                selected = provinceCode == prov.code,
                                onClick = { provinceCode = prov.code },
                                label = { Text(prov.shortName) },
                            )
                        }
                    }
                }

                Text(
                    text = if (detectedLat != null && detectedLng != null) {
                        "업로드한 사진의 GPS 위치가 지도의 핀 좌표로 자동 저장됩니다."
                    } else {
                        "사진 GPS가 없어 선택한 시·도의 대표 위치에 핀이 표시됩니다."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("취소")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = { onConfirm(name.trim(), category, provinceCode) },
                        enabled = name.trim().isNotEmpty(),
                    ) {
                        Text("추가하고 선택")
                    }
                }
            }
        }
    }
}
