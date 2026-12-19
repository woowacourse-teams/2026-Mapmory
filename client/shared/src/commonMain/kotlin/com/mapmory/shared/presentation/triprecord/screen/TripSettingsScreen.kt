package com.mapmory.shared.presentation.triprecord.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapmory.shared.LocalMapmoryTheme
import com.mapmory.shared.LocalTeamDevice
import com.mapmory.shared.PrivacyPolicy
import com.mapmory.shared.TeamDeviceState
import com.mapmory.shared.TeamDeviceTapCounter
import com.mapmory.shared.analytics.LocalMapmoryAnalytics
import com.mapmory.shared.analytics.MapmoryAnalyticsEvent
import com.mapmory.shared.data.settings.MapmoryThemePalette
import com.mapmory.shared.developer.MapmoryDeveloperToolsInfo
import com.mapmory.shared.domain.model.ServiceFeedbackCategory
import com.mapmory.shared.presentation.feedback.ServiceFeedbackDialog
import com.mapmory.shared.presentation.feedback.currentServiceFeedbackPlatform
import com.mapmory.shared.presentation.privacy.PrivacyPolicyContent
import kotlinx.coroutines.delay
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TripSettingsScreen(
    onMapClick: () -> Unit,
    onRecordClick: () -> Unit,
    onProfileClick: () -> Unit,
    onGroupClick: () -> Unit = {},
    onSettingsClick: () -> Unit,
    developerToolsInfo: MapmoryDeveloperToolsInfo?,
    onOpenDeveloperTools: () -> Unit,
    onSubmitFeedback: suspend (ServiceFeedbackCategory, String) -> Result<Unit>,
    modifier: Modifier = Modifier,
    accountContent: @Composable () -> Unit = {},
) {
    var showFeedback by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    val theme = LocalMapmoryTheme.current
    val analytics = LocalMapmoryAnalytics.current
    val teamDevice = LocalTeamDevice.current

    TripRecordBackground(modifier = modifier, backgroundColor = TripRecordPalette.current.pageBackground) {
        Column(
            Modifier
                .fillMaxSize()
                .background(TripRecordPalette.current.pageBackground),
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                Column(Modifier.padding(vertical = 18.dp)) {
                    Text(
                        text = "SETTINGS",
                        color = TripRecordPalette.current.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = stringResource(Res.string.settings_title),
                        color = TripRecordPalette.current.headingText,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                accountContent()

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TripRecordPalette.current.surface)
                        .border(1.dp, TripRecordPalette.current.border, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.settings_appearance),
                        color = TripRecordPalette.current.bodyText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().selectableGroup().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeOption(
                            label = stringResource(Res.string.settings_light),
                            selected = !theme.isDark,
                            onClick = {
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.THEME_CHANGED,
                                    mapOf("theme" to "light"),
                                )
                                theme.onThemeChange(false)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        ThemeOption(
                            label = stringResource(Res.string.settings_dark),
                            selected = theme.isDark,
                            onClick = {
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.THEME_CHANGED,
                                    mapOf("theme" to "dark"),
                                )
                                theme.onThemeChange(true)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                            .height(1.dp)
                            .background(TripRecordPalette.current.line),
                    )
                    Text(
                        text = stringResource(Res.string.settings_color_theme),
                        color = TripRecordPalette.current.bodyText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().selectableGroup().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeOption(
                            label = stringResource(Res.string.settings_mapmory_green),
                            selected = theme.palette == MapmoryThemePalette.MAPMORY_GREEN,
                            indicatorColor = tripRecordColors(theme.isDark, MapmoryThemePalette.MAPMORY_GREEN).primary,
                            onClick = {
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.THEME_CHANGED,
                                    mapOf("theme" to MapmoryThemePalette.MAPMORY_GREEN.storageValue),
                                )
                                theme.onPaletteChange(MapmoryThemePalette.MAPMORY_GREEN)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        ThemeOption(
                            label = stringResource(Res.string.settings_ocean_blue),
                            selected = theme.palette == MapmoryThemePalette.OCEAN_BLUE,
                            indicatorColor = tripRecordColors(theme.isDark, MapmoryThemePalette.OCEAN_BLUE).primary,
                            onClick = {
                                analytics.logEvent(
                                    MapmoryAnalyticsEvent.THEME_CHANGED,
                                    mapOf("theme" to MapmoryThemePalette.OCEAN_BLUE.storageValue),
                                )
                                theme.onPaletteChange(MapmoryThemePalette.OCEAN_BLUE)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                NotificationSettingsSection()
                Spacer(Modifier.height(12.dp))
                SettingsAction(
                    title = stringResource(Res.string.feedback_title),
                    description = stringResource(Res.string.settings_feedback_description),
                    onClick = { showFeedback = true },
                )
                if (PrivacyPolicy.URL.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    SettingsAction(
                        title = stringResource(Res.string.settings_privacy_title),
                        description = stringResource(Res.string.settings_privacy_description),
                        onClick = {
                            analytics.logEvent(MapmoryAnalyticsEvent.PRIVACY_POLICY_OPENED)
                            showPrivacyPolicy = true
                        },
                    )
                }
                if (developerToolsInfo != null) {
                    Spacer(Modifier.height(12.dp))
                    SettingsAction(
                        title = stringResource(Res.string.settings_developer_tools),
                        description = stringResource(Res.string.settings_developer_description),
                        onClick = onOpenDeveloperTools,
                    )
                }
                if (teamDevice.appVersion.isNotBlank()) {
                    AppVersionRow(teamDevice, Modifier.padding(top = 20.dp, bottom = 24.dp))
                }
            }

            TripBottomBar(
                selected = TripBottomTab.SETTINGS,
                onMapClick = onMapClick,
                onRecordClick = onRecordClick,
                onProfileClick = onProfileClick,
                onSettingsClick = onSettingsClick,
                onGroupClick = onGroupClick,
                backgroundColor = TripRecordPalette.current.pageBackground,
                dividerColor = TripRecordPalette.current.navigationDivider,
                selectedIconColor = TripRecordPalette.current.primary,
                selectedLabelColor = TripRecordPalette.current.navigationSelectedLabel,
                unselectedColor = TripRecordPalette.current.navigationUnselected,
            )
        }
    }

    if (showFeedback) {
        ServiceFeedbackDialog(
            platform = currentServiceFeedbackPlatform(),
            onDismiss = { showFeedback = false },
            onSubmit = onSubmitFeedback,
        )
    }

    if (showPrivacyPolicy) {
        Dialog(
            onDismissRequest = { showPrivacyPolicy = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(TripRecordPalette.current.pageBackground),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(TripRecordPalette.current.surface)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showPrivacyPolicy = false }) {
                        Text(stringResource(Res.string.common_close), color = TripRecordPalette.current.primary)
                    }
                    Text(
                        text = stringResource(Res.string.settings_privacy_title),
                        color = TripRecordPalette.current.headingText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                PrivacyPolicyContent(
                    url = PrivacyPolicy.URL,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SettingsAction(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(TripRecordPalette.current.surface)
            .border(1.dp, TripRecordPalette.current.border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
    ) {
        Text(
            text = title,
            color = TripRecordPalette.current.bodyText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = description,
            color = TripRecordPalette.current.secondaryText,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}

@Composable
private fun ThemeOption(
    label: String,
    selected: Boolean,
    indicatorColor: Color? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) TripRecordPalette.current.primarySoft else TripRecordPalette.current.surface)
            .border(
                width = 1.dp,
                color = if (selected) TripRecordPalette.current.primary else TripRecordPalette.current.border,
                shape = shape,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        indicatorColor?.let { color ->
            Box(
                Modifier
                    .padding(bottom = 6.dp)
                    .size(18.dp)
                    .background(color, CircleShape),
            )
        }
        Text(
            text = label,
            color = if (selected) TripRecordPalette.current.primary else TripRecordPalette.current.bodyText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AppVersionRow(teamDevice: TeamDeviceState, modifier: Modifier = Modifier) {
    val tapCounter = remember { TeamDeviceTapCounter() }
    var notice by remember { mutableStateOf<StringResource?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(TeamDeviceNoticeMillis)
            notice = null
        }
    }
    Column(modifier) {
        Text(
            text = stringResource(Res.string.settings_app_version, teamDevice.appVersion),
            color = TripRecordPalette.current.secondaryText,
            fontSize = 11.sp,
            modifier = Modifier.clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                role = Role.Button,
            ) {
                if (tapCounter.tap()) {
                    val enabled = !teamDevice.isTeamDevice
                    teamDevice.onTeamDeviceChange(enabled)
                    notice = if (enabled) Res.string.settings_team_enabled else Res.string.settings_team_disabled
                }
            },
        )
        notice?.let { message ->
            Text(
                text = stringResource(message),
                color = TripRecordPalette.current.contentOnMedia,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .background(TripRecordPalette.current.mediaScrim, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

private const val TeamDeviceNoticeMillis = 2_000L
