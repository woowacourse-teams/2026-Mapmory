package com.mapmory.shared.localization

import androidx.compose.runtime.Composable

@Composable
internal expect fun appLocaleTag(): String

internal expect fun currentAppLocaleTag(): String

internal fun selectAppLocaleTag(preferences: List<String>): String =
    preferences.firstNotNullOfOrNull(::supportedAppLocaleTag)
        ?: withRegion("en", localeRegion(preferences.firstOrNull().orEmpty()))

private fun supportedAppLocaleTag(tag: String): String? {
    val subtags = tag.replace('_', '-').split('-')
    val language = subtags.first().lowercase()
    val script = subtags.getOrNull(1)?.takeIf { it.length == 4 && it.all(Char::isLetter) }
    val region = localeRegion(tag)
    return when (language) {
        "en", "ko", "ja", "es", "de" -> withRegion(language, region)
        "zh" -> {
            val simplified = if (script != null) {
                script.equals("Hans", ignoreCase = true)
            } else {
                region !in setOf("HK", "MO", "TW")
            }
            if (simplified) withRegion("zh-Hans", region) else null
        }
        else -> null
    }
}

internal fun localeRegion(tag: String): String = tag.replace('_', '-')
    .split('-')
    .drop(1)
    .takeWhile { it.length > 1 }
    .firstOrNull {
        (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit))
    }
    ?.uppercase()
    .orEmpty()

internal fun withRegion(languageTag: String, region: String): String =
    if (region.isEmpty()) languageTag else "$languageTag-$region"
