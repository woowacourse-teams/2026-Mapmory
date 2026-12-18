package com.mapmory.shared.localization

import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal actual fun appLocaleTag(): String {
    val preferences = LocaleList.getDefault()
    return remember(LocalConfiguration.current, preferences) { preferences.toAppLocaleTag() }
}

internal actual fun currentAppLocaleTag(): String = LocaleList.getDefault().toAppLocaleTag()

private fun LocaleList.toAppLocaleTag(): String =
    selectAppLocaleTag(List(size()) { get(it).toLanguageTag() })
