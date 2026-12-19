package com.mapmory.shared.localization

import androidx.compose.runtime.Composable
import java.util.Locale

@Composable
internal actual fun appLocaleTag(): String = currentAppLocaleTag()

internal actual fun currentAppLocaleTag(): String =
    selectAppLocaleTag(listOf(Locale.getDefault().toLanguageTag()))
