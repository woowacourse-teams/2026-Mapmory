package com.mapmory.shared.presentation.map.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.mapmory.shared.presentation.map.data.GeneratedKoreaDistrictMapData
import com.mapmory.shared.presentation.map.data.GeneratedKoreaMapData
import com.mapmory.shared.presentation.map.data.OverviewDistrictData
import com.mapmory.shared.presentation.map.domain.GeoPoint
import com.mapmory.shared.presentation.map.domain.ProvincePolygon
import com.mapmory.shared.presentation.triprecord.screen.TripRecordPalette
import com.mapmory.shared.preview.PreviewSurface
import com.mapmory.shared.preview.previewVisitedRegions
import com.mapmory.shared.presentation.triprecord.screen.TripKoreaMapPalette
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun KoreaMapArtwork(
    regions: List<ProvincePolygon> = GeneratedKoreaMapData.provinces,
    visitedRegionCodes: Set<String> = emptySet(),
    showRegionLabels: Boolean = false,
    isProvinceOverview: Boolean = false,
    searchFocusRegionCode: String? = null,
    searchFocusRequest: Int = 0,
    currentLocation: GeoPoint? = null,
    currentLocationFocusRequest: Int = 0,
    onRegionClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val bounds = remember(regions) { KoreaBounds.from(regions) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val coroutineScope = rememberCoroutineScope()
    val currentOnRegionClick by rememberUpdatedState(onRegionClick)
    val textMeasurer = rememberTextMeasurer()
    val searchFocusPulse = rememberMapSearchFocusPulse(searchFocusRegionCode)
    var zoom by rememberSaveable(regions, isProvinceOverview) {
        mutableStateOf(if (isProvinceOverview) 1.5f else 1f)
    }
    val mapColors = TripKoreaMapPalette.current
    val searchFocusColor = TripRecordPalette.current.primary
    val baseLabelFontSize = when {
        isProvinceOverview -> 6f
        regions.size >= 35 -> 8f
        regions.size >= 25 -> 9f
        else -> 11f
    }
    val labelStyle = TextStyle(
        color = if (isProvinceOverview) mapColors.provinceLabelText else mapColors.labelText,
        fontSize = (baseLabelFontSize * koreaMapLabelZoomScale(zoom)).sp,
        fontWeight = FontWeight.Bold,
    )
    val overviewDistrictLabelStyle = labelStyle.copy(
        color = mapColors.districtOverviewLabelText,
    )
    val visitedOverviewLabelColor = mapColors.visitedOverviewLabelText
    val labelHitPadding = with(LocalDensity.current) {
        (if (isProvinceOverview) 4.dp else 12.dp).toPx()
    }
    val daeguOverviewLabelOffset = with(LocalDensity.current) { 8.dp.toPx() }
    val hasDokdoRegion = remember(regions) {
        regions.any { it.code == DokdoProvinceCode || it.code == DokdoDistrictCode }
    }
    // Re-entering from the editor must not first draw a map without cached details.
    var overviewData by remember {
        mutableStateOf(GeneratedKoreaDistrictMapData.cachedOverviewData)
    }
    var overviewDistricts by remember {
        mutableStateOf(GeneratedKoreaDistrictMapData.cachedOverviewDistricts)
    }
    var overviewProvinces by remember {
        mutableStateOf(GeneratedKoreaDistrictMapData.cachedOverviewProvinces)
    }
    var overviewLoadFailed by remember { mutableStateOf(false) }
    var overviewLoadAttempt by remember { mutableStateOf(0) }
    LaunchedEffect(isProvinceOverview, overviewLoadAttempt) {
        if (isProvinceOverview && overviewProvinces == null) {
            overviewLoadFailed = false
            try {
                overviewData = GeneratedKoreaDistrictMapData.overviewData()
                overviewDistricts = GeneratedKoreaDistrictMapData.overviewDistricts()
                overviewProvinces = GeneratedKoreaDistrictMapData.overviewProvinces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                overviewLoadFailed = true
            }
        }
    }
    val displayedRegions = if (isProvinceOverview) overviewProvinces.orEmpty() else regions
    val projection = remember(bounds, viewportSize) {
        KoreaProjection.from(bounds, viewportSize)
    }
    val overviewDistrictOutlinePath = remember(overviewData, projection, isProvinceOverview) {
        if (!isProvinceOverview || !projection.isValid || overviewData == null) {
            null
        } else {
            Path().apply {
                overviewData?.lines.orEmpty().forEach { line -> addProjectedLine(line, projection) }
            }
        }
    }
    val dokdoTapRadius = with(LocalDensity.current) { 18.dp.toPx() }
    val labelHorizontalPadding = with(LocalDensity.current) { 4.dp.toPx() }
    val labelVerticalPadding = with(LocalDensity.current) { 2.dp.toPx() }
    val labelCornerRadius = with(LocalDensity.current) { 6.dp.toPx() }
    val labelBorderWidth = with(LocalDensity.current) { 0.8.dp.toPx() }
    // Small island shapes reappear on zoom, so keep Dokdo selectable at overview scale.
    val dokdoTapCenter = remember(hasDokdoRegion, projection) {
        if (!hasDokdoRegion) {
            null
        } else {
            projection.project(DokdoMapPoint)
        }
    }
    val preparedRegions = remember(displayedRegions, projection, isProvinceOverview) {
        if (!projection.isValid) {
            emptyList()
        } else {
            displayedRegions.sortedForMapRendering().map { region ->
                val (dokdoRings, provinceRings) = if (isProvinceOverview && region.code == DokdoProvinceCode) {
                    val (islands, mainland) = region.rings.partition(List<GeoPoint>::isDokdoIslandRing)
                    // The district source omits Dokdo; retain its existing dedicated fill and outline.
                    islands.ifEmpty {
                        GeneratedKoreaMapData.provinces.single { it.code == DokdoProvinceCode }
                            .rings.filter(List<GeoPoint>::isDokdoIslandRing)
                    } to mainland
                } else {
                    emptyList<List<GeoPoint>>() to region.rings
                }
                val (visibleRings, smallIslandRings) = if (isProvinceOverview) {
                    provinceRings.partition { projectedRingArea(it, projection) >= OverviewIslandAreaThreshold }
                } else {
                    provinceRings to emptyList()
                }
                PreparedKoreaRegion(
                    region = region,
                    fillPath = Path().apply {
                        visibleRings.forEach { ring ->
                            addProjectedRing(ring, projection)
                        }
                    },
                    outlinePath = Path().apply {
                        region.copy(rings = visibleRings).outerEdges().forEach { edge ->
                            val start = projection.project(edge.start)
                            val end = projection.project(edge.end)
                            moveTo(start.x, start.y)
                            lineTo(end.x, end.y)
                        }
                    },
                    outlineRingPaths = visibleRings.map { ring ->
                        Path().apply { addProjectedRing(ring, projection) }
                    },
                    smallIslandPath = if (smallIslandRings.isEmpty()) {
                        null
                    } else {
                        Path().apply { smallIslandRings.forEach { addProjectedRing(it, projection) } }
                    },
                    dokdoPath = dokdoRings.takeIf { it.isNotEmpty() }?.let { rings ->
                        Path().apply { rings.forEach { addProjectedRing(it, projection) } }
                    },
                )
            }
        }
    }
    val preparedVisitedDistricts = remember(
        overviewDistricts, overviewData, preparedRegions, projection, isProvinceOverview, visitedRegionCodes,
    ) {
        if (!isProvinceOverview || !projection.isValid) {
            emptyList()
        } else {
            overviewDistricts.orEmpty()
                .filter { it.code in visitedRegionCodes }
                .mapNotNull { district ->
                    val provinceCode = overviewData?.labels?.firstOrNull { it.code == district.code }?.provinceCode
                    val province = preparedRegions.firstOrNull { it.region.code == provinceCode }
                        ?: return@mapNotNull null
                    val fillPath = Path().apply {
                        district.rings.forEach { ring -> addProjectedRing(ring, projection) }
                    }
                    PreparedKoreaDistrictFill(
                        fillPath = fillPath,
                        clipPath = province.fillPath,
                        smallIslandClipPath = province.smallIslandPath,
                    )
                }
        }
    }
    var pan by rememberSaveable(regions, stateSaver = MapPanSaver) { mutableStateOf(Offset.Zero) }
    var lastLocationFocusRequest by rememberSaveable { mutableStateOf(0) }
    var lastSearchFocusRequest by rememberSaveable { mutableStateOf(0) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(currentLocation, currentLocationFocusRequest, projection, viewportSize) {
        if (currentLocation == null || currentLocationFocusRequest == 0 ||
            currentLocationFocusRequest == lastLocationFocusRequest || !projection.isValid
        ) return@LaunchedEffect
        val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
        val target = projection.project(currentLocation)
        pan = projection.clampPan(
            pan = (center - target) * zoom,
            zoom = zoom,
            viewportSize = viewportSize,
        )
        lastLocationFocusRequest = currentLocationFocusRequest
    }
    LaunchedEffect(
        searchFocusRegionCode,
        searchFocusRequest,
        displayedRegions,
        projection,
        viewportSize,
        isProvinceOverview,
    ) {
        if (searchFocusRequest == 0 || searchFocusRequest == lastSearchFocusRequest || !projection.isValid) {
            return@LaunchedEffect
        }
        val point = displayedRegions.firstOrNull { it.code == searchFocusRegionCode }?.labelPoint()
            ?: return@LaunchedEffect
        val targetZoom = if (isProvinceOverview) ProvinceSearchFocusZoom else DistrictSearchFocusZoom
        val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
        zoom = targetZoom
        pan = projection.clampPan(
            pan = (center - projection.project(point)) * targetZoom,
            zoom = targetZoom,
            viewportSize = viewportSize,
        )
        lastSearchFocusRequest = searchFocusRequest
    }
    val backgroundColor = TripRecordPalette.current.pageBackground
    val visitedFillColor = mapColors.visitedFill
    val unvisitedFillColor = mapColors.unvisitedFill
    val visitedOutlineColor = mapColors.visitedOutline
    val unvisitedOutlineColor = mapColors.unvisitedOutline
    val overviewDistrictOutlineColor = mapColors.overviewDistrictOutline
    val overviewProvinceOutlineColor = mapColors.overviewProvinceOutline
    val preparedLabels = remember(
        displayedRegions,
        projection,
        labelStyle,
        overviewDistrictLabelStyle,
        visitedOverviewLabelColor,
        showRegionLabels,
        isProvinceOverview,
        overviewData,
        visitedRegionCodes,
        daeguOverviewLabelOffset,
    ) {
        if (!showRegionLabels || !projection.isValid) {
            emptyList()
        } else if (isProvinceOverview) {
            val districtLabels = overviewData?.labels.orEmpty()
                .filterNot { it.provinceCode in MetropolitanCityLabels }
                .map { label ->
                    PreparedKoreaLabel(
                        code = label.code,
                        center = projection.project(label.point),
                        layout = textMeasurer.measure(
                            label.name,
                            overviewDistrictLabelStyle.copy(
                                color = if (label.code in visitedRegionCodes) {
                                    visitedOverviewLabelColor
                                } else {
                                    overviewDistrictLabelStyle.color
                                },
                            ),
                        ),
                    )
                }
            val cityLabels = displayedRegions.mapNotNull { region ->
                val name = MetropolitanCityLabels[region.code] ?: return@mapNotNull null
                val labelPoint = region.labelPoint() ?: return@mapNotNull null
                PreparedKoreaLabel(
                    code = region.code,
                    center = projection.project(labelPoint) + Offset(
                        x = 0f,
                        y = if (region.code == DaeguProvinceCode) daeguOverviewLabelOffset else 0f,
                    ),
                    layout = textMeasurer.measure(
                        name,
                        labelStyle.copy(
                            color = if (region.code in visitedRegionCodes) {
                                visitedOverviewLabelColor
                            } else {
                                labelStyle.color
                            },
                        ),
                    ),
                )
            }
            districtLabels + cityLabels
        } else {
            regions.mapNotNull { region ->
                val labelPoint = region.labelPoint() ?: return@mapNotNull null
                PreparedKoreaLabel(
                    code = region.code,
                    center = projection.project(labelPoint),
                    layout = textMeasurer.measure(
                        region.name,
                        if (region.code in visitedRegionCodes) {
                            labelStyle.copy(color = visitedOverviewLabelColor)
                        } else {
                            labelStyle
                        },
                    ),
                )
            }
        }
    }

    if (isProvinceOverview && overviewProvinces == null) {
        KoreaMapStatusMessage(
            message = if (overviewLoadFailed) stringResource(Res.string.map_artwork_failed) else stringResource(Res.string.map_artwork_loading),
            actionLabel = if (overviewLoadFailed) stringResource(Res.string.common_retry) else null,
            onAction = { overviewLoadAttempt++ },
            modifier = modifier,
        )
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .onSizeChanged { viewportSize = it }
                .pointerInput(viewportSize, projection) {
                    detectTransformGestures(
                        panZoomLock = true,
                    ) { centroid, panChange, zoomChange, _ ->
                        // Read state directly: several pointer events may arrive before recomposition.
                        val next = transformKoreaMapGesture(
                            MapTransform(zoom, pan), centroid, panChange, zoomChange, viewportSize,
                        )
                        zoom = next.zoom
                        val boundedPan = projection.clampPan(next.pan, next.zoom, viewportSize)
                        pan = resistKoreaMapOverscroll(next.pan, boundedPan)
                    }
                }
                // Observe release without consuming input so taps and the standard pinch detector still work.
                .pointerInput(viewportSize, projection) {
                    try {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            settleJob?.cancel()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                            } while (event.changes.any { it.pressed })
                            val target = projection.clampPan(pan, zoom, viewportSize)
                            if (target != pan) {
                                settleJob = coroutineScope.launch {
                                    Animatable(pan, Offset.VectorConverter).animateTo(target, tween(180)) {
                                        pan = value
                                    }
                                }
                            }
                        }
                    } finally {
                        settleJob?.cancel()
                    }
                }
                    .pointerInput(
                        viewportSize,
                        projection,
                        displayedRegions,
                        overviewDistricts,
                        isProvinceOverview,
                        showRegionLabels,
                        preparedLabels,
                        dokdoTapCenter,
                        dokdoTapRadius,
                    ) {
                    detectTapGestures { position ->
                        val transform = MapTransform(zoom, pan)
                        val mapPoint = projection.unproject(position, transform, viewportSize)
                        val dokdoScreenCenter = dokdoTapCenter?.let { tapCenter ->
                            transformMapPoint(tapCenter, transform, viewportSize)
                        }
                        val tappedDokdo = dokdoScreenCenter?.let { markerCenter ->
                            val delta = position - markerCenter
                            delta.x * delta.x + delta.y * delta.y <= dokdoTapRadius * dokdoTapRadius
                        } == true
                        val labelRegion = if (showRegionLabels) {
                            preparedLabels.mapNotNull { label ->
                                val labelCenter = transformMapPoint(label.center, transform, viewportSize)
                                val horizontalDistance = abs(position.x - labelCenter.x)
                                val verticalDistance = abs(position.y - labelCenter.y)
                                if (horizontalDistance <= label.layout.size.width / 2f + labelHitPadding &&
                                    verticalDistance <= label.layout.size.height / 2f + labelHitPadding
                                ) {
                                    label.code to (horizontalDistance * horizontalDistance + verticalDistance * verticalDistance)
                                } else {
                                    null
                                }
                            }.minByOrNull { it.second }?.first
                        } else {
                            null
                        }
                        if (tappedDokdo) {
                            currentOnRegionClick(DokdoDistrictCode)
                        } else if (labelRegion != null) {
                            currentOnRegionClick(labelRegion)
                        } else {
                            val region = displayedRegions.regionAt(mapPoint)
                            val district = if (isProvinceOverview) overviewDistricts.orEmpty().regionAt(mapPoint) else null
                            val selectedCode = selectedKoreaMapRegionCode(region?.code, district?.code, isProvinceOverview)
                            selectedCode?.let(currentOnRegionClick)
                        }
                    }
                },
        ) {
            if (!projection.isValid) return@Canvas
            val transform = MapTransform(zoom, pan)
            val outlineWidth = max(0.8f, size.minDimension * 0.003f)
            val center = Offset(size.width / 2f, size.height / 2f)

            withTransform({
                translate(transform.pan.x, transform.pan.y)
                scale(transform.zoom, transform.zoom, pivot = center)
            }) {
                preparedRegions.forEach { prepared ->
                    val isVisited = prepared.region.code in visitedRegionCodes
                    val isSearchFocused = prepared.region.code == searchFocusRegionCode
                    val fillColor = if (isVisited) visitedFillColor else unvisitedFillColor
                    drawPath(path = prepared.fillPath, color = fillColor)
                    if (transform.zoom >= OverviewIslandRevealZoom) {
                        prepared.smallIslandPath?.let { islandPath ->
                            drawPath(path = islandPath, color = fillColor)
                        }
                    }
                    prepared.dokdoPath?.let { dokdoPath ->
                        val dokdoFillColor = if (DokdoDistrictCode in visitedRegionCodes) {
                            visitedFillColor
                        } else {
                            unvisitedFillColor
                        }
                        drawPath(path = dokdoPath, color = dokdoFillColor)
                    }
                }

                preparedVisitedDistricts.forEach { district ->
                    // Use the province silhouette only to apply the same small-island visibility mask.
                    clipPath(district.clipPath) {
                        drawPath(path = district.fillPath, color = visitedFillColor)
                    }
                    if (transform.zoom >= OverviewIslandRevealZoom) {
                        district.smallIslandClipPath?.let { islands ->
                            clipPath(islands) {
                                drawPath(path = district.fillPath, color = visitedFillColor)
                            }
                        }
                    }
                }

                overviewDistrictOutlinePath?.let { path ->
                    drawPath(
                        path = path,
                        color = overviewDistrictOutlineColor,
                        style = Stroke(width = max(0.45f, outlineWidth * 0.48f) / transform.zoom),
                    )
                }

                preparedRegions.forEach { prepared ->
                    val isVisited = prepared.region.code in visitedRegionCodes
                    val isSearchFocused = prepared.region.code == searchFocusRegionCode
                    val outlineColor = when {
                        isSearchFocused -> searchFocusColor.copy(alpha = 0.30f)
                        isProvinceOverview -> overviewProvinceOutlineColor
                        isVisited -> visitedOutlineColor
                        else -> unvisitedOutlineColor
                    }
                    drawPath(
                        path = prepared.outlinePath,
                        color = outlineColor,
                        style = Stroke(width = (if (isSearchFocused) outlineWidth * 2.5f else outlineWidth) / transform.zoom),
                    )
                    if (transform.zoom >= OverviewIslandRevealZoom) {
                        prepared.smallIslandPath?.let { islandPath ->
                            drawPath(
                                path = islandPath,
                                color = outlineColor,
                                style = Stroke(width = outlineWidth / transform.zoom),
                            )
                        }
                    }
                    prepared.dokdoPath?.let { dokdoPath ->
                        val dokdoOutlineColor = if (DokdoDistrictCode in visitedRegionCodes) {
                            visitedOutlineColor
                        } else {
                            unvisitedOutlineColor
                        }
                        val displayedDokdoOutlineColor = if (isProvinceOverview) {
                            overviewProvinceOutlineColor
                        } else {
                            dokdoOutlineColor
                        }
                        drawPath(
                            path = dokdoPath,
                            color = displayedDokdoOutlineColor,
                            style = Stroke(width = outlineWidth / transform.zoom),
                        )
                    }
                }
            }

            // Keep region labels readable with the same background at every map depth.
            preparedLabels.forEach { label ->
                val labelCenter = transformMapPoint(label.center, transform, viewportSize)
                val labelBounds = androidx.compose.ui.geometry.Rect(
                    left = labelCenter.x - label.layout.size.width / 2f - labelHorizontalPadding,
                    top = labelCenter.y - label.layout.size.height / 2f - labelVerticalPadding,
                    right = labelCenter.x + label.layout.size.width / 2f + labelHorizontalPadding,
                    bottom = labelCenter.y + label.layout.size.height / 2f + labelVerticalPadding,
                )
                drawRoundRect(
                    color = mapColors.labelBackground,
                    topLeft = labelBounds.topLeft,
                    size = androidx.compose.ui.geometry.Size(labelBounds.width, labelBounds.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(labelCornerRadius),
                )
                drawRoundRect(
                    color = mapColors.labelBorder,
                    topLeft = labelBounds.topLeft,
                    size = androidx.compose.ui.geometry.Size(labelBounds.width, labelBounds.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(labelCornerRadius),
                    style = Stroke(width = labelBorderWidth),
                )
                drawText(
                    textLayoutResult = label.layout,
                    topLeft = labelCenter - Offset(label.layout.size.width / 2f, label.layout.size.height / 2f),
                )
            }

            currentLocation?.let { point ->
                val locationCenter = transformMapPoint(projection.project(point), transform, viewportSize)
                drawCircle(Color.White, radius = 9.dp.toPx(), center = locationCenter)
                drawCircle(Color(0xFF2F80ED), radius = 6.dp.toPx(), center = locationCenter)
            }

        }

        Canvas(Modifier.fillMaxSize()) {
            val focusedCode = searchFocusRegionCode ?: return@Canvas
            val focusedRegion = preparedRegions.firstOrNull { it.region.code == focusedCode } ?: return@Canvas
            if (!projection.isValid) return@Canvas

            val transform = MapTransform(zoom, pan)
            val center = Offset(size.width / 2f, size.height / 2f)
            val outlineWidth = max(0.8f, size.minDimension * 0.003f)
            withTransform({
                translate(transform.pan.x, transform.pan.y)
                scale(transform.zoom, transform.zoom, pivot = center)
            }) {
                focusedRegion.outlineRingPaths.forEach { path ->
                    drawMapSearchFocusPulse(
                        path = path,
                        pulse = searchFocusPulse.value,
                        color = searchFocusColor,
                        outlineWidth = outlineWidth * 2.5f / transform.zoom,
                        canvasScale = transform.zoom,
                    )
                }
                if (transform.zoom >= OverviewIslandRevealZoom) {
                    focusedRegion.smallIslandPath?.let { path ->
                        drawMapSearchFocusPulse(
                            path = path,
                            pulse = searchFocusPulse.value,
                            color = searchFocusColor,
                            outlineWidth = outlineWidth * 2.5f / transform.zoom,
                            canvasScale = transform.zoom,
                        )
                    }
                }
            }
        }
    }
}

internal data class MapTransform(
    val zoom: Float,
    val pan: Offset,
)

internal fun koreaMapLabelZoomScale(zoom: Float): Float {
    val progress = ((zoom - MinZoom) / (MaxZoom - MinZoom)).coerceIn(0f, 1f)
    return 1f + progress * MaxLabelZoomScaleIncrease
}

internal fun transformKoreaMapGesture(
    current: MapTransform,
    centroid: Offset,
    panChange: Offset,
    zoomChange: Float,
    viewportSize: IntSize,
): MapTransform {
    val nextZoom = (current.zoom * zoomChange).coerceIn(MinZoom, MaxZoom)
    val effectiveScale = nextZoom / current.zoom
    val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
    val anchor = centroid - center
    return MapTransform(
        zoom = nextZoom,
        pan = anchor - (anchor - current.pan) * effectiveScale + panChange,
    )
}

internal fun resistKoreaMapOverscroll(requested: Offset, bounded: Offset): Offset =
    bounded + (requested - bounded) * 0.2f

private data class PreparedKoreaRegion(
    val region: ProvincePolygon,
    val fillPath: Path,
    val outlinePath: Path,
    val outlineRingPaths: List<Path>,
    val smallIslandPath: Path?,
    val dokdoPath: Path?,
)

private data class PreparedKoreaDistrictFill(
    val fillPath: Path,
    val clipPath: Path,
    val smallIslandClipPath: Path?,
)

internal fun List<ProvincePolygon>.sortedForMapRendering(): List<ProvincePolygon> =
    sortedByDescending(ProvincePolygon::area)

private data class PreparedKoreaLabel(
    val code: String,
    val center: Offset,
    val layout: androidx.compose.ui.text.TextLayoutResult,
)

private const val MinZoom = 1f
private const val MaxZoom = 18f
private const val MaxLabelZoomScaleIncrease = 1.2f
private const val ProvinceSearchFocusZoom = 2.2f
private const val DistrictSearchFocusZoom = 2.8f
private const val PanSlackFraction = 0.1f
private const val BoundaryEpsilon = 0.000001f
private const val OverviewIslandAreaThreshold = 20f
private const val OverviewIslandRevealZoom = 1.8f
private const val DaeguProvinceCode = "KR-27"
private const val DokdoProvinceCode = "KR-47"
private const val DokdoDistrictCode = "47940"
private const val DokdoRingRadius = 0.05f
private val MetropolitanCityLabels = mapOf(
    "KR-11" to "서울특별시",
    "KR-26" to "부산광역시",
    DaeguProvinceCode to "대구광역시",
    "KR-28" to "인천광역시",
    "KR-29" to "광주광역시",
    "KR-30" to "대전광역시",
    "KR-31" to "울산광역시",
    "KR-50" to "세종특별자치시",
    "KR-49" to "제주특별자치도",
)
private val DokdoMapPoint = GeoPoint(longitude = 131.86941f, latitude = 37.24006f)

private fun List<GeoPoint>.isDokdoIslandRing(): Boolean = isNotEmpty() && all { point ->
    abs(point.longitude - DokdoMapPoint.longitude) <= DokdoRingRadius &&
        abs(point.latitude - DokdoMapPoint.latitude) <= DokdoRingRadius
}

private fun projectedRingArea(ring: List<GeoPoint>, projection: KoreaProjection): Float {
    if (ring.size < 3) return 0f
    var twiceArea = 0.0
    ring.forEachIndexed { index, point ->
        val current = projection.project(point)
        val next = projection.project(ring[(index + 1) % ring.size])
        twiceArea += current.x.toDouble() * next.y - next.x.toDouble() * current.y
    }
    return (abs(twiceArea) / 2.0).toFloat()
}

@Composable
fun KoreaMapStatusMessage(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TripRecordPalette.current.pageBackground),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = message, color = TripRecordPalette.current.headingText)
            actionLabel?.let {
                Button(onClick = onAction) { Text(it) }
            }
        }
    }
}

@Preview(
    name = "대한민국 지도 아트워크",
    showBackground = true,
    widthDp = 412,
    heightDp = 500,
)
@Composable
fun KoreaMapArtworkPreview() {
    PreviewSurface {
        KoreaMapArtwork(
            visitedRegionCodes = previewVisitedRegions,
            showRegionLabels = true,
        )
    }
}

@Preview(
    name = "지도 상태 메시지",
    showBackground = true,
    widthDp = 412,
    heightDp = 300,
)
@Composable
fun KoreaMapStatusMessagePreview() {
    KoreaMapStatusMessage(
        message = "시·군·구 지도를 불러오는 중...",
        actionLabel = stringResource(Res.string.common_retry),
    )
}

private data class KoreaProjection(
    private val bounds: KoreaBounds,
    private val longitudeFactor: Float,
    private val scale: Float,
    private val left: Float,
    private val top: Float,
    private val mapWidth: Float,
    private val mapHeight: Float,
    val isValid: Boolean,
) {
    fun project(point: GeoPoint): Offset = Offset(
        x = left + (point.longitude - bounds.minLongitude) * longitudeFactor * scale,
        y = top + (bounds.maxLatitude - point.latitude) * scale,
    )

    fun unproject(point: Offset, transform: MapTransform, viewportSize: IntSize): GeoPoint {
        val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
        val base = center + (point - center - transform.pan) / transform.zoom
        return GeoPoint(
            longitude = bounds.minLongitude + (base.x - left) / (longitudeFactor * scale),
            latitude = bounds.maxLatitude - (base.y - top) / scale,
        )
    }

    fun clampPan(pan: Offset, zoom: Float, viewportSize: IntSize): Offset = clampKoreaMapPan(
        pan = pan,
        zoom = zoom,
        viewportSize = viewportSize,
        mapLeft = left,
        mapTop = top,
        mapWidth = mapWidth,
        mapHeight = mapHeight,
    )

    companion object {
        fun from(
            bounds: KoreaBounds,
            viewportSize: IntSize,
        ): KoreaProjection {
            val longitudeSpan = bounds.maxLongitude - bounds.minLongitude
            val latitudeSpan = bounds.maxLatitude - bounds.minLatitude
            if (viewportSize.width <= 0 || viewportSize.height <= 0 || longitudeSpan <= 0f || latitudeSpan <= 0f) {
                return KoreaProjection(bounds, 1f, 0f, 0f, 0f, 0f, 0f, false)
            }

            // Longitude degrees are physically shorter than latitude degrees in Korea.
            // Applying the center-latitude factor keeps province silhouettes from
            // looking stretched horizontally while retaining the source coordinates.
            val referenceLatitudeRadians =
                (bounds.minLatitude + bounds.maxLatitude) / 2f * PI.toFloat() / 180f
            val longitudeFactor = cos(referenceLatitudeRadians).coerceAtLeast(0.1f)
            val projectedLongitudeSpan = longitudeSpan * longitudeFactor
            val width = viewportSize.width.toFloat()
            val height = viewportSize.height.toFloat()
            val horizontalPadding = width * 0.045f
            val verticalPadding = height * 0.06f
            val scale = min(
                (width - horizontalPadding * 2f) / projectedLongitudeSpan,
                (height - verticalPadding * 2f) / latitudeSpan,
            )
            val mapWidth = projectedLongitudeSpan * scale
            val mapHeight = latitudeSpan * scale
            val left = (width - mapWidth) / 2f
            val top = ((height - mapHeight) / 2f - height * 0.07f)
                .coerceAtLeast(verticalPadding)
            return KoreaProjection(bounds, longitudeFactor, scale, left, top, mapWidth, mapHeight, true)
        }
    }
}

private fun Path.addProjectedRing(ring: List<GeoPoint>, projection: KoreaProjection) {
    if (ring.size < 3) return
    ring.forEachIndexed { index, point ->
        val screen = projection.project(point)
        if (index == 0) moveTo(screen.x, screen.y) else lineTo(screen.x, screen.y)
    }
    close()
}

private fun Path.addProjectedLine(line: List<GeoPoint>, projection: KoreaProjection) {
    if (line.size < 2) return
    line.forEachIndexed { index, point ->
        val screen = projection.project(point)
        if (index == 0) moveTo(screen.x, screen.y) else lineTo(screen.x, screen.y)
    }
}

private fun transformMapPoint(
    base: Offset,
    transform: MapTransform,
    viewportSize: IntSize,
): Offset {
    val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
    return center + (base - center) * transform.zoom + transform.pan
}

internal fun clampKoreaMapPan(
    pan: Offset,
    zoom: Float,
    viewportSize: IntSize,
    mapLeft: Float,
    mapTop: Float,
    mapWidth: Float,
    mapHeight: Float,
): Offset {
    if (viewportSize.width <= 0 || viewportSize.height <= 0 || zoom <= 0f) return pan

    val centerX = viewportSize.width / 2f
    val centerY = viewportSize.height / 2f
    val transformedLeft = centerX + (mapLeft - centerX) * zoom
    val transformedRight = centerX + (mapLeft + mapWidth - centerX) * zoom
    val transformedTop = centerY + (mapTop - centerY) * zoom
    val transformedBottom = centerY + (mapTop + mapHeight - centerY) * zoom

    return Offset(
        x = clampMapAxis(
            value = pan.x,
            leading = transformedLeft,
            trailing = transformedRight,
            viewportSize = viewportSize.width.toFloat(),
            slack = viewportSize.width * PanSlackFraction,
        ),
        y = clampMapAxis(
            value = pan.y,
            leading = transformedTop,
            trailing = transformedBottom,
            viewportSize = viewportSize.height.toFloat(),
            slack = viewportSize.height * PanSlackFraction,
        ),
    )
}

private fun clampMapAxis(
    value: Float,
    leading: Float,
    trailing: Float,
    viewportSize: Float,
    slack: Float,
): Float {
    if (trailing - leading <= viewportSize) {
        // Match the large-map bounds continuously when its size crosses the viewport size.
        val centeredPan = viewportSize / 2f - (leading + trailing) / 2f
        return value.coerceIn(centeredPan - slack, centeredPan + slack)
    }
    return value.coerceIn(viewportSize - trailing - slack, -leading + slack)
}

internal fun List<ProvincePolygon>.regionAt(point: GeoPoint): ProvincePolygon? =
    filter { region -> region.rings.any { pointInRing(point, it) } }
        .minByOrNull(ProvincePolygon::area)

private fun pointInRing(point: GeoPoint, ring: List<GeoPoint>): Boolean {
    if (ring.size < 3) return false

    var inside = false
    var previous = ring.last()
    ring.forEach { current ->
        if (pointOnSegment(point, previous, current)) return true
        val crossesY = (current.latitude > point.latitude) != (previous.latitude > point.latitude)
        if (crossesY) {
            val intersectionLongitude =
                (previous.longitude - current.longitude) *
                    (point.latitude - current.latitude) /
                    (previous.latitude - current.latitude) + current.longitude
            if (point.longitude < intersectionLongitude) inside = !inside
        }
        previous = current
    }
    return inside
}

private fun pointOnSegment(point: GeoPoint, start: GeoPoint, end: GeoPoint): Boolean {
    val cross = (point.latitude - start.latitude) * (end.longitude - start.longitude) -
        (point.longitude - start.longitude) * (end.latitude - start.latitude)
    if (kotlin.math.abs(cross) > BoundaryEpsilon) return false
    return point.longitude in minOf(start.longitude, end.longitude)..maxOf(start.longitude, end.longitude) &&
        point.latitude in minOf(start.latitude, end.latitude)..maxOf(start.latitude, end.latitude)
}

private data class KoreaBounds(
    val minLongitude: Float,
    val maxLongitude: Float,
    val minLatitude: Float,
    val maxLatitude: Float,
) {
    companion object {
        fun from(provinces: List<ProvincePolygon>): KoreaBounds {
            val points = provinces.flatMap { province -> province.rings.flatten() }
            return KoreaBounds(
                minLongitude = points.minOf(GeoPoint::longitude),
                maxLongitude = points.maxOf(GeoPoint::longitude),
                minLatitude = points.minOf(GeoPoint::latitude),
                maxLatitude = points.maxOf(GeoPoint::latitude),
            )
        }
    }
}

private fun ProvincePolygon.labelPoint(): GeoPoint? {
    val largestRing = rings.maxByOrNull { abs(it.signedAreaTwice()) } ?: return null
    val centroid = largestRing.areaAndCentroid()?.let { (_, longitude, latitude) ->
        GeoPoint(longitude.toFloat(), latitude.toFloat())
    }
    if (centroid != null && pointInRing(centroid, largestRing)) return centroid

    val minLongitude = largestRing.minOf(GeoPoint::longitude)
    val maxLongitude = largestRing.maxOf(GeoPoint::longitude)
    val minLatitude = largestRing.minOf(GeoPoint::latitude)
    val maxLatitude = largestRing.maxOf(GeoPoint::latitude)
    val boundsCenter = GeoPoint(
        longitude = (minLongitude + maxLongitude) / 2f,
        latitude = (minLatitude + maxLatitude) / 2f,
    )
    if (pointInRing(boundsCenter, largestRing)) return boundsCenter

    // Concave regions can reject both common representatives. Keep the label on the
    // largest boundary rather than placing it in a different island or in the sea.
    return largestRing.firstOrNull()
}

private fun ProvincePolygon.area(): Double = rings.sumOf { abs(it.signedAreaTwice()) }

private fun List<GeoPoint>.areaAndCentroid(): Triple<Double, Double, Double>? {
    val signedArea = signedAreaTwice()
    if (abs(signedArea) < 0.000001) return null

    var longitude = 0.0
    var latitude = 0.0
    forEachIndexed { index, point ->
        val next = this[(index + 1) % size]
        val cross = point.longitude.toDouble() * next.latitude -
            next.longitude.toDouble() * point.latitude
        longitude += (point.longitude + next.longitude) * cross
        latitude += (point.latitude + next.latitude) * cross
    }
    return Triple(
        abs(signedArea),
        longitude / (3.0 * signedArea),
        latitude / (3.0 * signedArea),
    )
}

private fun List<GeoPoint>.signedAreaTwice(): Double {
    if (size < 3) return 0.0
    return indices.sumOf { index ->
        val point = this[index]
        val next = this[(index + 1) % size]
        point.longitude.toDouble() * next.latitude - next.longitude.toDouble() * point.latitude
    }
}

private data class GeoEdge(
    val start: GeoPoint,
    val end: GeoPoint,
)

private fun ProvincePolygon.outerEdges(): List<GeoEdge> {
    val counts = mutableMapOf<GeoEdge, Int>()
    rings.forEach { ring ->
        val edges = ring.zipWithNext { start, end -> GeoEdge(start, end) }.toMutableList()
        if (ring.size > 2 && ring.first() != ring.last()) edges += GeoEdge(ring.last(), ring.first())
        edges.filter { it.start != it.end }.forEach { edge ->
            val normalized = edge.normalized()
            counts[normalized] = (counts[normalized] ?: 0) + 1
        }
    }
    return counts.filterValues { it == 1 }.keys.toList()
}

private fun GeoEdge.normalized(): GeoEdge = if (
    start.longitude < end.longitude ||
    (start.longitude == end.longitude && start.latitude <= end.latitude)
) {
    this
} else {
    GeoEdge(end, start)
}

private val MapPanSaver = listSaver<Offset, Float>(
    save = { listOf(it.x, it.y) },
    restore = { Offset(it[0], it[1]) },
)

internal fun selectedKoreaMapRegionCode(regionCode: String?, districtCode: String?, isProvinceOverview: Boolean): String? =
    if (isProvinceOverview && regionCode !in MetropolitanCityLabels) districtCode ?: regionCode else regionCode
