package com.mapmory.shared.localization

import platform.Foundation.NSBundle

internal fun localizedPlatformString(key: String, argument: String? = null): String {
    val text = NSBundle.mainBundle.localizedStringForKey(key, value = null, table = null)
    return if (argument == null) text else text.replace("{value}", argument)
}
