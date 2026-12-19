package com.mapmory.shared.presentation.triprecord.screen

import com.mapmory.shared.presentation.components.MapmoryBackButton
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapmory.shared.LocalMapmoryTheme
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalyticsEvent
import com.mapmory.shared.presentation.map.ui.KoreaMapArtwork
import com.mapmory.shared.preview.PreviewSurface
import org.jetbrains.compose.resources.painterResource
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TripRecordTopBar(
    title: String,
    titleAlignedStart: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 12.dp),
    ) {
        if (onBackClick != null) {
            MapmoryBackButton(
                color = TripRecordPalette.current.headingText,
                onClick = onBackClick,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }
        if (title.isNotEmpty()) {
            Text(
                text = title,
                color = TripRecordPalette.current.text,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(if (titleAlignedStart) Alignment.CenterStart else Alignment.Center)
                    .then(if (titleAlignedStart) Modifier.padding(start = 48.dp) else Modifier),
            )
        }
        trailing?.let { content ->
            Box(
                modifier = Modifier.align(Alignment.CenterEnd),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun TripTagChip(
    text: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50.dp)
    val isDark = LocalMapmoryTheme.current.isDark

    Text(
        text = text,
        color = if (selected) TripMapPalette.current.tagSelectedText else TripMapPalette.current.tagText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) TripRecordPalette.current.primary else TripMapPalette.current.tagBackground,
            )
            .then(
                if (isDark) {
                    Modifier
                } else {
                    Modifier.border(1.dp, TripRecordPalette.current.border, shape)
                },
            )
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 4.dp),
    )
}

@Composable
internal fun TripIconButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = TripRecordPalette.current.surface,
    contentColor: Color = TripRecordPalette.current.text,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(containerColor)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = if (label == "•••") 20.sp else 28.sp,
            fontWeight = FontWeight.Light,
        )
    }
}

@Composable
internal fun TripRecordCreateButton(
    source: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = TripRecordPalette.current
    val createRecordDescription = stringResource(Res.string.nav_create_record)
    val analytics = LocalMapmoryAnalytics.current
    Box(
        modifier = modifier
            .padding(end = 28.dp, bottom = 33.dp)
            .size(48.dp)
            .clip(CircleShape)
            .background(palette.primary)
            .clickable {
                analytics.logEvent(
                    MapmoryAnalyticsEvent.RECORD_CREATE_STARTED,
                    mapOf("source" to source),
                )
                onClick()
            }
            .semantics { contentDescription = createRecordDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val strokeWidth = 2.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            val armLength = size.minDimension * 0.32f
            drawLine(
                color = palette.onPrimary,
                start = Offset(center.x - armLength, center.y),
                end = Offset(center.x + armLength, center.y),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = palette.onPrimary,
                start = Offset(center.x, center.y - armLength),
                end = Offset(center.x, center.y + armLength),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
internal fun TripSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = TripRecordPalette.current.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

internal val LocalGroupFeatureEnabled = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun TripBottomBar(
    selected: TripBottomTab,
    onRecordClick: () -> Unit = {},
    onMapClick: () -> Unit = {},
    onCreateClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onGroupClick: () -> Unit = {},
    backgroundColor: Color = TripRecordPalette.current.background,
    dividerColor: Color = TripRecordPalette.current.line,
    selectedIconColor: Color = TripRecordPalette.current.accent,
    selectedLabelColor: Color = TripRecordPalette.current.accent,
    unselectedColor: Color = TripRecordPalette.current.muted,
    modifier: Modifier = Modifier,
) {
    val analytics = LocalMapmoryAnalytics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(backgroundColor)
            .drawBehind {
                drawLine(
                    color = dividerColor,
                    start = Offset.Zero,
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx(),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TripBottomItem(
            tab = TripBottomTab.MAP,
            selected = selected == TripBottomTab.MAP,
            onClick = {
                analytics.emit(
                    MapmoryAnalyticsEvent.BOTTOM_NAV_CLICKED,
                    mapOf(
                        "from_tab" to selected.name.lowercase(),
                        "to_tab" to TripBottomTab.MAP.name.lowercase(),
                    ),
                )
                onMapClick()
            },
            selectedIconColor = selectedIconColor,
            selectedLabelColor = selectedLabelColor,
            unselectedColor = unselectedColor,
            modifier = Modifier.weight(1f),
        )
        TripBottomItem(
            tab = TripBottomTab.RECORD,
            selected = selected == TripBottomTab.RECORD,
            onClick = {
                analytics.emit(
                    MapmoryAnalyticsEvent.BOTTOM_NAV_CLICKED,
                    mapOf(
                        "from_tab" to selected.name.lowercase(),
                        "to_tab" to TripBottomTab.RECORD.name.lowercase(),
                    ),
                )
                onRecordClick()
            },
            selectedIconColor = selectedIconColor,
            selectedLabelColor = selectedLabelColor,
            unselectedColor = unselectedColor,
            modifier = Modifier.weight(1f),
        )
        if (LocalGroupFeatureEnabled.current) TripBottomItem(
            tab = TripBottomTab.GROUP,
            selected = selected == TripBottomTab.GROUP,
            onClick = {
                analytics.emit(
                    MapmoryAnalyticsEvent.BOTTOM_NAV_CLICKED,
                    mapOf("from_tab" to selected.name.lowercase(), "to_tab" to "group"),
                )
                onGroupClick()
            },
            selectedIconColor = selectedIconColor,
            selectedLabelColor = selectedLabelColor,
            unselectedColor = unselectedColor,
            modifier = Modifier.weight(1f),
        )
        TripBottomItem(
            tab = TripBottomTab.PROFILE,
            selected = selected == TripBottomTab.PROFILE,
            onClick = {
                analytics.emit(
                    MapmoryAnalyticsEvent.BOTTOM_NAV_CLICKED,
                    mapOf(
                        "from_tab" to selected.name.lowercase(),
                        "to_tab" to TripBottomTab.PROFILE.name.lowercase(),
                    ),
                )
                onProfileClick()
            },
            selectedIconColor = selectedIconColor,
            selectedLabelColor = selectedLabelColor,
            unselectedColor = unselectedColor,
            modifier = Modifier.weight(1f),
        )
        TripBottomItem(
            tab = TripBottomTab.SETTINGS,
            selected = selected == TripBottomTab.SETTINGS,
            onClick = {
                analytics.emit(
                    MapmoryAnalyticsEvent.BOTTOM_NAV_CLICKED,
                    mapOf(
                        "from_tab" to selected.name.lowercase(),
                        "to_tab" to TripBottomTab.SETTINGS.name.lowercase(),
                    ),
                )
                onSettingsClick()
            },
            selectedIconColor = selectedIconColor,
            selectedLabelColor = selectedLabelColor,
            unselectedColor = unselectedColor,
            modifier = Modifier.weight(1f),
        )
    }
}

internal enum class TripBottomTab(val label: StringResource) {
    MAP(Res.string.nav_map),
    RECORD(Res.string.nav_journal),
    GROUP(Res.string.nav_group),
    PROFILE(Res.string.nav_statistics),
    SETTINGS(Res.string.settings_title),
}

@Composable
private fun TripBottomItem(
    tab: TripBottomTab,
    selected: Boolean,
    onClick: () -> Unit,
    selectedIconColor: Color,
    selectedLabelColor: Color,
    unselectedColor: Color,
    modifier: Modifier = Modifier,
) {
    val iconColor = if (selected) selectedIconColor else unselectedColor
    val labelColor = if (selected) selectedLabelColor else unselectedColor
    Column(
        modifier = modifier
            .height(64.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TripBottomIcon(
            tab = tab,
            color = iconColor,
            modifier = Modifier.size(25.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(tab.label),
            color = labelColor,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun TripBottomIcon(
    tab: TripBottomTab,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (tab == TripBottomTab.SETTINGS) {
        Image(
            painter = painterResource(Res.drawable.settings_24px),
            contentDescription = null,
            colorFilter = ColorFilter.tint(color),
            modifier = modifier,
        )
        return
    }

    Canvas(modifier) {
        val stroke = Stroke(
            width = 1.7.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        when (tab) {
            TripBottomTab.MAP -> {
                val mapPath = Path().apply {
                    moveTo(size.width * 0.12f, size.height * 0.23f)
                    lineTo(size.width * 0.36f, size.height * 0.10f)
                    lineTo(size.width * 0.66f, size.height * 0.23f)
                    lineTo(size.width * 0.90f, size.height * 0.10f)
                    lineTo(size.width * 0.90f, size.height * 0.77f)
                    lineTo(size.width * 0.66f, size.height * 0.90f)
                    lineTo(size.width * 0.36f, size.height * 0.77f)
                    lineTo(size.width * 0.12f, size.height * 0.90f)
                    close()
                }
                drawPath(mapPath, color = color, style = stroke)
                drawLine(
                    color = color,
                    start = Offset(size.width * 0.36f, size.height * 0.10f),
                    end = Offset(size.width * 0.36f, size.height * 0.77f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = color,
                    start = Offset(size.width * 0.66f, size.height * 0.23f),
                    end = Offset(size.width * 0.66f, size.height * 0.90f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TripBottomTab.RECORD -> {
                listOf(0.18f, 0.47f, 0.76f).forEach { y ->
                    drawRect(
                        color = color,
                        topLeft = Offset(size.width * 0.12f, size.height * y),
                        size = Size(size.width * 0.17f, size.height * 0.17f),
                        style = stroke,
                    )
                    drawLine(
                        color = color,
                        start = Offset(size.width * 0.43f, size.height * (y + 0.085f)),
                        end = Offset(size.width * 0.90f, size.height * (y + 0.085f)),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }

            TripBottomTab.GROUP -> {
                listOf(0.30f, 0.70f).forEach { x ->
                    drawCircle(color, radius = size.width * 0.13f,
                        center = Offset(size.width * x, size.height * 0.27f), style = stroke)
                    drawArc(color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                        topLeft = Offset(size.width * (x - 0.23f), size.height * 0.52f),
                        size = Size(size.width * 0.46f, size.height * 0.58f), style = stroke)
                }
            }
            TripBottomTab.PROFILE -> {
                drawLine(
                    color = color,
                    start = Offset(size.width * 0.08f, size.height * 0.88f),
                    end = Offset(size.width * 0.92f, size.height * 0.88f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                listOf(
                    0.24f to 0.50f,
                    0.50f to 0.16f,
                    0.76f to 0.34f,
                ).forEach { (x, top) ->
                    drawLine(
                        color = color,
                        start = Offset(size.width * x, size.height * top),
                        end = Offset(size.width * x, size.height * 0.88f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }

            TripBottomTab.SETTINGS -> Unit
        }
    }
}

@Composable
internal fun TripPhotoPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    Box(modifier.clip(shape).background(TripRecordPalette.current.imagePlaceholder))
}


@Composable
fun TripMapArtwork(
    modifier: Modifier = Modifier,
) {
    KoreaMapArtwork(modifier = modifier)
}

@Preview(
    name = "여행 지도 아트워크",
    showBackground = true,
    widthDp = 412,
    heightDp = 500,
)
@Composable
fun TripMapArtworkPreview() {
    PreviewSurface { TripMapArtwork() }
}
