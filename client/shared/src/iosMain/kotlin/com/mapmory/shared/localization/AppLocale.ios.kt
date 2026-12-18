package com.mapmory.shared.localization

import androidx.compose.runtime.Composable
import platform.Foundation.NSBundle
import platform.Foundation.NSLocale
import platform.Foundation.countryCode
import platform.Foundation.currentLocale

@Composable
internal actual fun appLocaleTag(): String = currentAppLocaleTag()

internal actual fun currentAppLocaleTag(): String {
    val bundle = NSBundle.mainBundle
    val appLanguage = bundle.preferredLocalizations.firstOrNull() as? String
        ?: bundle.developmentLocalization
        ?: "en"
    // The main bundle chooses the app language, including per-app preferences.
    // iOS has a separate Region setting for formatting.
    return withRegion(appLanguage, NSLocale.currentLocale.countryCode.orEmpty())
}
