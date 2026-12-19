@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER", "CANNOT_OVERRIDE_INVISIBLE_MEMBER")

package com.mapmory.shared.localization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import org.jetbrains.compose.resources.ComposeEnvironment
import org.jetbrains.compose.resources.DefaultComposeEnvironment
import org.jetbrains.compose.resources.LanguageQualifier
import org.jetbrains.compose.resources.LocalComposeEnvironment
import org.jetbrains.compose.resources.RegionQualifier
import org.jetbrains.compose.resources.ResourceEnvironment
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString as composeGetString
import org.jetbrains.compose.resources.getSystemResourceEnvironment

// Compose Resources 1.11.1 uses one OS locale and exposes no public locale override.
// Keep the dependency on its internal provider and environment constructor here.
private object AppComposeEnvironment : ComposeEnvironment {
    @Composable
    override fun rememberEnvironment(): ResourceEnvironment {
        val tag = appLocaleTag()
        val environment = DefaultComposeEnvironment.rememberEnvironment()
        return remember(tag, environment) { environment.withAppLocale(tag) }
    }
}

internal fun appResourceEnvironment(): ProvidedValue<*> =
    LocalComposeEnvironment provides AppComposeEnvironment

internal suspend fun getString(resource: StringResource, vararg formatArgs: Any): String {
    val environment = getSystemResourceEnvironment().withAppLocale(currentAppLocaleTag())
    return if (formatArgs.isEmpty()) {
        composeGetString(environment, resource)
    } else {
        composeGetString(environment, resource, *formatArgs)
    }
}

private fun ResourceEnvironment.withAppLocale(tag: String): ResourceEnvironment =
    ResourceEnvironment(
        language = LanguageQualifier(tag.substringBefore('-')),
        region = RegionQualifier(localeRegion(tag)),
        theme = theme,
        density = density,
    )
