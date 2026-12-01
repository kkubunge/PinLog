package com.kkubunge.pinlog.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kkubunge.pinlog.model.KoreaProvince
import com.kkubunge.pinlog.model.LatLngPoint
import com.kkubunge.pinlog.model.RegionCategory
import com.kkubunge.pinlog.model.RegionSummary
import com.kkubunge.pinlog.ui.theme.CoralPin
import com.kkubunge.pinlog.ui.theme.DeepTeal
import com.kkubunge.pinlog.ui.theme.MintVisited
import kotlin.math.cos
import kotlin.math.roundToInt

private const val MAP_MIN_LNG = 124.55
private const val MAP_MAX_LNG = 132.00
private const val MAP_MIN_LAT = 33.00
private const val MAP_MAX_LAT = 38.72
private val COS_REF_LAT = cos(Math.toRadians(35.8))

private val provinceFillPaletteLight = mapOf(
    "11" to Color(0xFFFFF1E6),
    "21" to Color(0xFFEBF5F0),
    "22" to Color(0xFFF7EFE5),
    "23" to Color(0xFFEEF4F8),
    "24" to Color(0xFFFDF2E9),
    "25" to Color(0xFFF2F5EA),
    "26" to Color(0xFFEBF3F7),
    "29" to Color(0xFFF4F1FA),
    "31" to Color(0xFFF6F2E7),
    "32" to Color(0xFFEAF3E6),
    "33" to Color(0xFFF8F4E6),
    "34" to Color(0xFFF5EFE3),
    "35" to Color(0xFFEDF5EC),
    "36" to Color(0xFFF6F0E4),
    "37" to Color(0xFFF2EFE8),
    "38" to Color(0xFFEBF2EE),
    "39" to Color(0xFFFDF1E4),
)

private val provinceFillPaletteDark = mapOf(
    "11" to Color(0xFF2D3C4A),
    "21" to Color(0xFF253944),
    "22" to Color(0xFF2C3B46),
    "23" to Color(0xFF243644),
    "24" to Color(0xFF2D3A46),
    "25" to Color(0xFF273945),
    "26" to Color(0xFF243846),
    "29" to Color(0xFF2A3948),
    "31" to Color(0xFF273845),
    "32" to Color(0xFF23383F),
    "33" to Color(0xFF2B3B45),
    "34" to Color(0xFF283743),
    "35" to Color(0xFF243942),
    "36" to Color(0xFF2A3842),
    "37" to Color(0xFF263744),
    "38" to Color(0xFF233742),
    "39" to Color(0xFF2E3C47),
)

private fun geoToNormalized(lat: Double, lng: Double): Pair<Float, Float> {
    val u = ((lng - MAP_MIN_LNG) / (MAP_MAX_LNG - MAP_MIN_LNG)).toFloat()
    val v = ((MAP_MAX_LAT - lat) / (MAP_MAX_LAT - MAP_MIN_LAT)).toFloat()
    return u to v
}

/**
 * 대한민국 일러스트 벡터 지도 + 시/군 단위 통합 Pin 마커 뷰.
 */
@Composable
fun KoreaIllustratedMap(
    provinces: List<KoreaProvince>,
    summaries: List<RegionSummary>,
    selectedRegionId: String?,
    colorVisitedRegions: Boolean,
    showPinLabels: Boolean,
    darkTheme: Boolean = false,
    onPinClick: (RegionSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f) }
    val seaGradient = if (darkTheme) {
        listOf(Color(0xFF0E1B26), Color(0xFF132534), Color(0xFF10202D))
    } else {
        listOf(Color(0xFFDCEEF5), Color(0xFFCDE5EF), Color(0xFFD5EAF1))
    }
    val provincePalette = if (darkTheme) provinceFillPaletteDark else provinceFillPaletteLight
    val defaultLandFill = if (darkTheme) Color(0xFF263744) else Color(0xFFF6F2E8)
    val landShadowColor = if (darkTheme) Color(0xFF070F16).copy(alpha = 0.55f) else Color(0xFF9ABCCB).copy(alpha = 0.45f)
    val provinceBorderColor = if (darkTheme) Color(0xFF4F6D80) else Color(0xFF7D99A7)
    val gridColor = if (darkTheme) Color(0xFF47697E).copy(alpha = 0.25f) else Color(0xFF8DB4C4).copy(alpha = 0.25f)
    val seaLabelColor = if (darkTheme) Color(0xFF7CA4BC).copy(alpha = 0.50f) else Color(0xFF5D899C).copy(alpha = 0.55f)
    val provinceLabelColor = if (darkTheme) Color(0xFFAAC3D1).copy(alpha = 0.72f) else Color(0xFF607683).copy(alpha = 0.65f)

    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .background(Brush.verticalGradient(colors = seaGradient)),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        // 기본 1.0x에서 한반도 전체가 여유 있게 들어오도록 기준 사각형 계산
        val geoAspect = (((MAP_MAX_LNG - MAP_MIN_LNG) * COS_REF_LAT) / (MAP_MAX_LAT - MAP_MIN_LAT)).toFloat()
        val pad = 0.90f
        val (baseW, baseH) = if (widthPx / heightPx > geoAspect) {
            val h = heightPx * pad
            (h * geoAspect) to h
        } else {
            val w = widthPx * pad
            w to (w / geoAspect)
        }
        val baseLeft = (widthPx - baseW) / 2f
        val baseTop = (heightPx - baseH) / 2f

        var zoom by remember { mutableFloatStateOf(1.0f) }
        var panX by remember { mutableFloatStateOf(0f) }
        var panY by remember { mutableFloatStateOf(0f) }

        fun toScreen(lat: Double, lng: Double): Offset {
            val (u, v) = geoToNormalized(lat, lng)
            val bx = baseLeft + u * baseW
            val by = baseTop + v * baseH
            val cx = widthPx / 2f
            val cy = heightPx / 2f
            return Offset(
                x = cx + (bx - cx) * zoom + panX,
                y = cy + (by - cy) * zoom + panY,
            )
        }

        // 1. 일러스트 벡터 지도 캔버스 (바다 격자 + 그림자 + 17개 시·도 + 방문 시·군 색칠)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(widthPx, heightPx) {
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        val newZoom = (zoom * gestureZoom).coerceIn(0.85f, 6.5f)
                        val zoomFactor = newZoom / zoom
                        val cx = widthPx / 2f
                        val cy = heightPx / 2f

                        val nextPanX = (centroid.x - cx) * (1f - zoomFactor) + panX * zoomFactor + pan.x
                        val nextPanY = (centroid.y - cy) * (1f - zoomFactor) + panY * zoomFactor + pan.y

                        val maxPanX = widthPx * 0.65f * newZoom
                        val maxPanY = heightPx * 0.65f * newZoom
                        zoom = newZoom
                        panX = nextPanX.coerceIn(-maxPanX, maxPanX)
                        panY = nextPanY.coerceIn(-maxPanY, maxPanY)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            if (zoom > 2.2f) {
                                zoom = 1.0f
                                panX = 0f
                                panY = 0f
                            } else {
                                val newZoom = (zoom * 1.9f).coerceAtMost(5.0f)
                                val factor = newZoom / zoom
                                val cx = widthPx / 2f
                                val cy = heightPx / 2f
                                panX = (tapOffset.x - cx) * (1f - factor) + panX * factor
                                panY = (tapOffset.y - cy) * (1f - factor) + panY * factor
                                zoom = newZoom
                            }
                        },
                    )
                },
        ) {
            // 은은한 아틀라스 위·경선 격자
            for (lng in 125..132) {
                val p1 = toScreen(MAP_MAX_LAT, lng.toDouble())
                val p2 = toScreen(MAP_MIN_LAT, lng.toDouble())
                drawLine(gridColor, p1, p2, strokeWidth = 1.2f, pathEffect = dashEffect)
            }
            for (lat in 33..38) {
                val p1 = toScreen(lat.toDouble(), MAP_MIN_LNG)
                val p2 = toScreen(lat.toDouble(), MAP_MAX_LNG)
                drawLine(gridColor, p1, p2, strokeWidth = 1.2f, pathEffect = dashEffect)
            }

            // 1단계: 육지 입체 그림자
            val shadowOffset = Offset(4.dp.toPx(), 5.dp.toPx())
            provinces.forEach { province ->
                province.polygons.forEach { ring ->
                    val path = buildRingPath(ring, ::toScreen, shadowOffset)
                    drawPath(path, color = landShadowColor)
                }
            }

            // 2단계: 시·도 일러스트 면 채우기
            provinces.forEach { province ->
                val fill = provincePalette[province.code] ?: defaultLandFill
                province.polygons.forEach { ring ->
                    val path = buildRingPath(ring, ::toScreen)
                    drawPath(path, color = fill)
                }
            }

            // 3단계: 방문한 시·군 영역 색칠 (단, #캠핑·#골프 전용 마커 지역은 음영 제외)
            if (colorVisitedRegions) {
                summaries.forEach { summary ->
                    val shape = resolveMarkerShape(summary)
                    if (shape == MapMarkerShape.CAMPING || shape == MapMarkerShape.GOLF) {
                        return@forEach
                    }
                    val isSelected = summary.region.id == selectedRegionId
                    val regionColor = when {
                        isSelected -> CoralPin.copy(alpha = 0.52f)
                        summary.visitCount >= 3 -> MintVisited.copy(alpha = if (darkTheme) 0.52f else 0.56f)
                        else -> MintVisited.copy(alpha = if (darkTheme) 0.38f else 0.36f)
                    }
                    val borderColor = if (isSelected) CoralPin else DeepTeal.copy(alpha = 0.65f)
                    summary.region.polygons.forEach { ring ->
                        val path = buildRingPath(ring, ::toScreen)
                        drawPath(path, color = regionColor)
                        drawPath(
                            path,
                            color = borderColor,
                            style = Stroke(width = if (isSelected) 2.2f else 1.2f, join = StrokeJoin.Round),
                        )
                    }
                }
            }

            // 4단계: 시·도 경계선 및 해안선 테두리
            provinces.forEach { province ->
                province.polygons.forEach { ring ->
                    val path = buildRingPath(ring, ::toScreen)
                    drawPath(
                        path,
                        color = provinceBorderColor,
                        style = Stroke(
                            width = (1.3f * (0.85f + zoom * 0.15f)).coerceAtMost(2.5f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }

            // 5단계: 우측 상단 미니 나침반 로즈 장식
            drawCompassRose(
                center = Offset(size.width - 36.dp.toPx(), 78.dp.toPx()),
                radius = 16.dp.toPx(),
            )
        }

        // 2. 은은한 바다 & 도 이름 워터마크 라벨
        SeaLabel(
            text = "동 해",
            offset = toScreen(37.25, 130.05),
            widthPx = widthPx,
            heightPx = heightPx,
            color = seaLabelColor,
        )
        SeaLabel(
            text = "서 해",
            offset = toScreen(35.85, 125.45),
            widthPx = widthPx,
            heightPx = heightPx,
            color = seaLabelColor,
        )
        SeaLabel(
            text = "남 해",
            offset = toScreen(33.90, 128.45),
            widthPx = widthPx,
            heightPx = heightPx,
            color = seaLabelColor,
        )

        // 시·도 약칭 라벨 (해당 도의 대표 중심)
        provinces.forEach { province ->
            // 광역시(부산/대구/광주/대전/울산/인천/세종)는 적당히 확대되었거나 겹침이 적을 때 표시
            val isMetro = province.code in setOf("11", "21", "22", "23", "24", "25", "26", "29")
            if (!isMetro || zoom >= 1.35f || province.code == "11") {
                val pos = toScreen(province.centerLat, province.centerLng)
                if (pos.x in -40f..(widthPx + 40f) && pos.y in -40f..(heightPx + 40f)) {
                    Text(
                        text = province.shortName,
                        fontSize = if (isMetro) 10.sp else 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = provinceLabelColor,
                        modifier = Modifier.offset {
                            IntOffset(
                                x = (pos.x - 14.dp.toPx()).roundToInt(),
                                y = (pos.y - 8.dp.toPx()).roundToInt(),
                            )
                        },
                    )
                }
            }
        }

        // 3-1. 하단 레이어: 핀 라벨만 먼저 렌더링 (핀과 겹칠 때 항상 핀이 라벨 위로 올라오도록 분리)
        summaries.forEach { summary ->
            val pos = toScreen(summary.region.centerLat, summary.region.centerLng)
            if (pos.x in -60f..(widthPx + 60f) && pos.y in -60f..(heightPx + 60f)) {
                val isSelected = summary.region.id == selectedRegionId
                val shouldShowLabel = showPinLabels || isSelected || zoom >= 1.5f
                if (shouldShowLabel) {
                    RegionPinLabel(
                        summary = summary,
                        isSelected = isSelected,
                        darkTheme = darkTheme,
                        screenPos = pos,
                        onClick = { onPinClick(summary) },
                    )
                }
            }
        }

        // 3-2. 상단 레이어: 물방울 핀 본체만 라벨보다 높은 zIndex로 렌더링
        summaries.forEach { summary ->
            val pos = toScreen(summary.region.centerLat, summary.region.centerLng)
            if (pos.x in -60f..(widthPx + 60f) && pos.y in -60f..(heightPx + 60f)) {
                val isSelected = summary.region.id == selectedRegionId
                RegionPinHead(
                    summary = summary,
                    isSelected = isSelected,
                    darkTheme = darkTheme,
                    screenPos = pos,
                    onClick = { onPinClick(summary) },
                )
            }
        }

        // 4. 빈 지도 안내 배지 (기록이 아직 없을 때)
        if (summaries.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 88.dp, bottom = 20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = CoralPin,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "오른쪽 + 버튼으로 GPS가 담긴 사진·동영상을 올리면 시/군 핀이 자동으로 찍혀요!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // 5. 우측 상단 줌/전체맞춤 컨트롤
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 12.dp),
        ) {
            MapZoomButton(
                icon = Icons.Default.Add,
                contentDescription = "지도 확대",
                onClick = { zoom = (zoom * 1.35f).coerceAtMost(6.5f) },
            )
            MapZoomButton(
                icon = Icons.Default.Remove,
                contentDescription = "지도 축소",
                onClick = { zoom = (zoom / 1.35f).coerceAtLeast(0.85f) },
            )
            MapZoomButton(
                icon = Icons.Default.CenterFocusStrong,
                contentDescription = "대한민국 전체 보기",
                onClick = {
                    zoom = 1.0f
                    panX = 0f
                    panY = 0f
                },
            )
        }
    }
}

private fun buildRingPath(
    ring: List<LatLngPoint>,
    toScreen: (Double, Double) -> Offset,
    shift: Offset = Offset.Zero,
): Path {
    val path = Path()
    if (ring.isEmpty()) return path
    val first = toScreen(ring[0].lat, ring[0].lng) + shift
    path.moveTo(first.x, first.y)
    for (i in 1 until ring.size) {
        val pt = toScreen(ring[i].lat, ring[i].lng) + shift
        path.lineTo(pt.x, pt.y)
    }
    path.close()
    return path
}

private fun DrawScope.drawCompassRose(center: Offset, radius: Float) {
    val ringColor = Color(0xFF6B8B9C).copy(alpha = 0.45f)
    drawCircle(color = ringColor, radius = radius, center = center, style = Stroke(width = 1.4f))
    drawLine(
        color = CoralPin.copy(alpha = 0.75f),
        start = center,
        end = Offset(center.x, center.y - radius * 0.9f),
        strokeWidth = 2.4f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ringColor,
        start = center,
        end = Offset(center.x, center.y + radius * 0.85f),
        strokeWidth = 1.6f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ringColor,
        start = Offset(center.x - radius * 0.75f, center.y),
        end = Offset(center.x + radius * 0.75f, center.y),
        strokeWidth = 1.4f,
        cap = StrokeCap.Round,
    )
}

@Composable
private fun SeaLabel(
    text: String,
    offset: Offset,
    widthPx: Float,
    heightPx: Float,
    color: Color,
) {
    if (offset.x in 0f..widthPx && offset.y in 0f..heightPx) {
        val density = LocalDensity.current
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 3.sp,
            color = color,
            modifier = Modifier.offset {
                with(density) {
                    IntOffset(
                        x = (offset.x - 16.dp.toPx()).roundToInt(),
                        y = (offset.y - 8.dp.toPx()).roundToInt(),
                    )
                }
            },
        )
    }
}

private val visitPinPalette = listOf(
    Color(0xFFE64833), // 1회: 빨강
    Color(0xFFF59E0B), // 2회: + 주황/골드
    Color(0xFF10B981), // 3회: + 에메랄드 민트
    Color(0xFF3B82F6), // 4회: + 코발트 블루
    Color(0xFF8B5CF6), // 5회+: + 로열 퍼플
)

private enum class MapMarkerShape {
    PIN,
    MOUNTAIN,
    ISLAND,
    CAMPING,
    GOLF,
}

private fun resolveMarkerShape(summary: RegionSummary): MapMarkerShape {
    val latestTags = summary.logs.firstOrNull()?.tags.orEmpty()
    if (latestTags.any { it.contains("골프") }) return MapMarkerShape.GOLF
    if (latestTags.any { it.contains("캠핑") }) return MapMarkerShape.CAMPING

    val allTags = summary.logs.flatMap { it.tags }
    if (allTags.any { it.contains("골프") }) return MapMarkerShape.GOLF
    if (allTags.any { it.contains("캠핑") }) return MapMarkerShape.CAMPING

    return when (summary.region.category) {
        RegionCategory.ISLAND -> MapMarkerShape.ISLAND
        RegionCategory.MOUNTAIN -> MapMarkerShape.MOUNTAIN
        RegionCategory.SI_GUN -> MapMarkerShape.PIN
    }
}

@Composable
private fun RegionPinLabel(
    summary: RegionSummary,
    isSelected: Boolean,
    darkTheme: Boolean,
    screenPos: Offset,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val containerWidthDp = 108.dp
    val boxHalfWidthPx = with(density) { (containerWidthDp / 2f).toPx() }
    val topOffsetPx = with(density) { 2.dp.toPx() }

    val labelBg = when {
        isSelected -> DeepTeal
        darkTheme -> Color(0xFF1A2936).copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.92f)
    }
    val labelBorder = when {
        isSelected -> Color.White
        darkTheme -> Color(0xFF476378)
        else -> Color(0xFFD5CFC4)
    }
    val labelTextColor = when {
        isSelected -> Color.White
        darkTheme -> Color(0xFFEAF2F8)
        else -> Color(0xFF1F2A33)
    }
    val markerShape = remember(summary) { resolveMarkerShape(summary) }
    val isCampingOrGolf = markerShape == MapMarkerShape.CAMPING || markerShape == MapMarkerShape.GOLF
    val baseName = if (isCampingOrGolf) {
        summary.logs
            .firstOrNull { it.placeTitle.isNotBlank() }
            ?.placeTitle
            ?.trim()
            ?: summary.region.shortLabel
    } else {
        summary.region.shortLabel
    }
    val labelText = if (summary.visitCount > 1) {
        "$baseName · ${summary.visitCount}"
    } else {
        baseName
    }

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .zIndex(if (isSelected) 4f else 2f)
            .offset {
                IntOffset(
                    x = (screenPos.x - boxHalfWidthPx).roundToInt(),
                    y = (screenPos.y + topOffsetPx).roundToInt(),
                )
            }
            .size(width = containerWidthDp, height = 22.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Surface(
            color = labelBg,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(0.8.dp, labelBorder),
            shadowElevation = 1.5.dp,
        ) {
            Text(
                text = labelText,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = labelTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun RegionPinHead(
    summary: RegionSummary,
    isSelected: Boolean,
    darkTheme: Boolean,
    screenPos: Offset,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val scale by animateFloatAsState(targetValue = if (isSelected) 1.26f else 1.0f, label = "pinScale")
    val markerShape = remember(summary) { resolveMarkerShape(summary) }

    val markerWidthDp = when (markerShape) {
        MapMarkerShape.PIN -> 19.dp * scale
        MapMarkerShape.MOUNTAIN -> 25.dp * scale
        MapMarkerShape.ISLAND -> 27.dp * scale
        MapMarkerShape.CAMPING -> 26.dp * scale
        MapMarkerShape.GOLF -> 25.dp * scale
    }
    val markerHeightDp = when (markerShape) {
        MapMarkerShape.PIN -> 25.dp * scale
        MapMarkerShape.MOUNTAIN -> 21.dp * scale
        MapMarkerShape.ISLAND -> 26.dp * scale
        MapMarkerShape.CAMPING -> 23.dp * scale
        MapMarkerShape.GOLF -> 26.dp * scale
    }
    val touchWidthDp = 34.dp
    val boxHalfWidthPx = with(density) { (touchWidthDp / 2f).toPx() }
    val tipYOffsetPx = with(density) { (markerHeightDp + 2.dp).toPx() }

    val colorTier = summary.visitCount.coerceIn(1, 5)
    val activeColors = visitPinPalette.take(colorTier)

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .zIndex(if (isSelected) 20f else 10f)
            .offset {
                IntOffset(
                    x = (screenPos.x - boxHalfWidthPx).roundToInt(),
                    y = (screenPos.y - tipYOffsetPx).roundToInt(),
                )
            }
            .size(width = touchWidthDp, height = markerHeightDp + 4.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        // 테마·카테고리별 모양(핀포인트 / 산 / 야자수 섬 / 캠핑 텐트 / 골프 깃발) + 방문 횟수별 1~5색 채색
        Canvas(
            modifier = Modifier.size(width = markerWidthDp, height = markerHeightDp + 3.dp),
        ) {
            val w = size.width
            val h = size.height - 3.dp.toPx()
            val cx = w / 2f

            // 바닥 타원 그림자
            val shadowW = if (markerShape == MapMarkerShape.PIN) w * 0.52f else w * 0.72f
            drawOval(
                color = Color.Black.copy(alpha = if (darkTheme) 0.42f else 0.22f),
                topLeft = Offset(cx - shadowW / 2f, h - 1.2.dp.toPx()),
                size = Size(shadowW, 3.6.dp.toPx()),
            )

            val shapePath = when (markerShape) {
                MapMarkerShape.PIN -> Path().apply {
                    // 클래식 물방울 핀포인트
                    moveTo(cx, h)
                    cubicTo(cx - w * 0.08f, h * 0.72f, w * 0.04f, h * 0.56f, w * 0.04f, h * 0.36f)
                    cubicTo(w * 0.04f, h * 0.14f, w * 0.24f, h * 0.02f, cx, h * 0.02f)
                    cubicTo(w * 0.76f, h * 0.02f, w * 0.96f, h * 0.14f, w * 0.96f, h * 0.36f)
                    cubicTo(w * 0.96f, h * 0.56f, cx + w * 0.08f, h * 0.72f, cx, h)
                    close()
                }

                MapMarkerShape.MOUNTAIN -> Path().apply {
                    // 쌍봉우리 산 실루엣
                    moveTo(w * 0.06f, h * 0.92f)
                    lineTo(w * 0.39f, h * 0.12f)
                    lineTo(w * 0.61f, h * 0.60f)
                    lineTo(w * 0.74f, h * 0.34f)
                    lineTo(w * 0.95f, h * 0.92f)
                    close()
                }

                MapMarkerShape.ISLAND -> Path().apply {
                    // 바다 위로 볼록 솟은 모래섬 언덕
                    moveTo(w * 0.12f, h * 0.83f)
                    cubicTo(w * 0.16f, h * 0.62f, w * 0.34f, h * 0.56f, cx, h * 0.56f)
                    cubicTo(w * 0.66f, h * 0.56f, w * 0.84f, h * 0.62f, w * 0.88f, h * 0.83f)
                    close()
                }

                MapMarkerShape.CAMPING -> Path().apply {
                    // A-프레임 캠핑 텐트 본체
                    moveTo(w * 0.08f, h * 0.92f)
                    lineTo(cx, h * 0.16f)
                    lineTo(w * 0.92f, h * 0.92f)
                    close()
                }

                MapMarkerShape.GOLF -> Path().apply {
                    // 골프 깃발 삼각형 본체 (방문 횟수 1~5색으로 채색)
                    moveTo(w * 0.42f, h * 0.08f)
                    lineTo(w * 0.90f, h * 0.27f)
                    lineTo(w * 0.42f, h * 0.46f)
                    close()
                }
            }

            // 골프장일 때는 그린 잔디 언덕과 깃대를 먼저 그린다
            if (markerShape == MapMarkerShape.GOLF) {
                // 초록 골프 그린 언덕
                drawOval(
                    color = Color.White,
                    topLeft = Offset(w * 0.06f, h * 0.68f),
                    size = Size(w * 0.88f, h * 0.28f),
                )
                drawOval(
                    color = Color(0xFF16A34A),
                    topLeft = Offset(w * 0.10f, h * 0.71f),
                    size = Size(w * 0.80f, h * 0.22f),
                )
                // 홀컵
                drawOval(
                    color = Color(0xFF0F291E),
                    topLeft = Offset(w * 0.33f, h * 0.78f),
                    size = Size(w * 0.18f, h * 0.08f),
                )
                // 깃대 (흰색 테두리 + 다크 폴)
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.42f, h * 0.82f),
                    end = Offset(w * 0.42f, h * 0.08f),
                    strokeWidth = 3.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(w * 0.42f, h * 0.82f),
                    end = Offset(w * 0.42f, h * 0.08f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 캠핑장일 때는 텐트 꼭대기 교차 폴대(X)를 먼저 그린다
            if (markerShape == MapMarkerShape.CAMPING) {
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.09f, h * 0.04f),
                    end = Offset(cx + w * 0.09f, h * 0.26f),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx + w * 0.09f, h * 0.04f),
                    end = Offset(cx - w * 0.09f, h * 0.26f),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFF78350F),
                    start = Offset(cx - w * 0.09f, h * 0.04f),
                    end = Offset(cx + w * 0.09f, h * 0.26f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFF78350F),
                    start = Offset(cx + w * 0.09f, h * 0.04f),
                    end = Offset(cx - w * 0.09f, h * 0.26f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 본체 내부를 방문 횟수(1~5)만큼의 컬러 밴드로 균등 채색
            clipPath(shapePath) {
                val bandWidth = w / activeColors.size.toFloat()
                activeColors.forEachIndexed { idx, bandColor ->
                    drawRect(
                        color = bandColor,
                        topLeft = Offset(idx * bandWidth, 0f),
                        size = Size(bandWidth + 0.6f, h),
                    )
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.16f),
                        ),
                        startY = 0f,
                        endY = h,
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                )
            }

            // 선택 강조 외곽 링 + 깔끔한 흰색 테두리
            if (isSelected) {
                drawPath(
                    path = shapePath,
                    color = DeepTeal.copy(alpha = 0.88f),
                    style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round),
                )
            }
            drawPath(
                path = shapePath,
                color = Color.White.copy(alpha = 0.96f),
                style = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round),
            )

            // 모양별 포인트 디테일
            when (markerShape) {
                MapMarkerShape.PIN -> {
                    drawCircle(
                        color = Color.White,
                        radius = w * 0.16f,
                        center = Offset(cx, h * 0.36f),
                    )
                }

                MapMarkerShape.MOUNTAIN -> {
                    val snowCap = Path().apply {
                        moveTo(w * 0.39f, h * 0.14f)
                        lineTo(w * 0.29f, h * 0.38f)
                        lineTo(w * 0.35f, h * 0.34f)
                        lineTo(w * 0.39f, h * 0.40f)
                        lineTo(w * 0.43f, h * 0.34f)
                        lineTo(w * 0.48f, h * 0.38f)
                        close()
                    }
                    drawPath(snowCap, color = Color.White.copy(alpha = 0.92f))
                }

                MapMarkerShape.ISLAND -> {
                    val crownX = w * 0.46f
                    val crownY = h * 0.28f

                    val trunkPath = Path().apply {
                        moveTo(w * 0.45f, h * 0.62f)
                        quadraticTo(w * 0.40f, h * 0.45f, crownX - w * 0.03f, crownY)
                        lineTo(crownX + w * 0.04f, crownY)
                        quadraticTo(w * 0.48f, h * 0.45f, w * 0.54f, h * 0.62f)
                        close()
                    }
                    drawPath(
                        path = trunkPath,
                        color = Color.White,
                        style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round),
                    )
                    drawPath(path = trunkPath, color = Color(0xFF9A5B25))

                    val palmLeaves = listOf(
                        Path().apply {
                            moveTo(crownX, crownY)
                            quadraticTo(w * 0.28f, h * 0.06f, w * 0.12f, h * 0.20f)
                            quadraticTo(w * 0.30f, h * 0.22f, crownX, crownY + h * 0.04f)
                            close()
                        },
                        Path().apply {
                            moveTo(crownX, crownY + h * 0.02f)
                            quadraticTo(w * 0.24f, h * 0.26f, w * 0.14f, h * 0.45f)
                            quadraticTo(w * 0.32f, h * 0.36f, crownX + w * 0.01f, crownY + h * 0.06f)
                            close()
                        },
                        Path().apply {
                            moveTo(crownX, crownY)
                            quadraticTo(w * 0.66f, h * 0.04f, w * 0.86f, h * 0.18f)
                            quadraticTo(w * 0.66f, h * 0.22f, crownX, crownY + h * 0.04f)
                            close()
                        },
                        Path().apply {
                            moveTo(crownX, crownY + h * 0.02f)
                            quadraticTo(w * 0.72f, h * 0.24f, w * 0.84f, h * 0.42f)
                            quadraticTo(w * 0.64f, h * 0.35f, crownX - w * 0.01f, crownY + h * 0.06f)
                            close()
                        },
                    )
                    palmLeaves.forEach { leaf ->
                        drawPath(
                            path = leaf,
                            color = Color.White,
                            style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round),
                        )
                        drawPath(path = leaf, color = Color(0xFF16A34A))
                    }

                    val wavePath = Path().apply {
                        moveTo(w * 0.04f, h * 0.89f)
                        quadraticTo(w * 0.19f, h * 0.80f, w * 0.34f, h * 0.89f)
                        quadraticTo(w * 0.50f, h * 0.98f, w * 0.66f, h * 0.89f)
                        quadraticTo(w * 0.81f, h * 0.80f, w * 0.96f, h * 0.89f)
                    }
                    drawPath(
                        path = wavePath,
                        color = Color.White,
                        style = Stroke(width = 3.0.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = wavePath,
                        color = Color(0xFF0284C7),
                        style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                MapMarkerShape.CAMPING -> {
                    // 텐트 중앙 출입구 삼각형
                    val doorPath = Path().apply {
                        moveTo(w * 0.34f, h * 0.92f)
                        lineTo(cx, h * 0.50f)
                        lineTo(w * 0.66f, h * 0.92f)
                        close()
                    }
                    drawPath(doorPath, color = Color(0xFF1E293B).copy(alpha = 0.85f))
                    drawPath(
                        path = doorPath,
                        color = Color.White.copy(alpha = 0.85f),
                        style = Stroke(width = 0.9.dp.toPx(), join = StrokeJoin.Round),
                    )
                }

                MapMarkerShape.GOLF -> {
                    // 그린 위 하얀 골프공
                    drawCircle(
                        color = Color(0xFF334155),
                        radius = w * 0.105f,
                        center = Offset(w * 0.69f, h * 0.77f),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = w * 0.085f,
                        center = Offset(w * 0.69f, h * 0.77f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MapZoomButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
        modifier = Modifier
            .size(36.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
