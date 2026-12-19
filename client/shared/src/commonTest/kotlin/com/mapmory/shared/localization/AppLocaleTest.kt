package com.mapmory.shared.localization

import kotlin.test.Test
import kotlin.test.assertEquals

class AppLocaleTest {
    @Test
    fun selectsTheFirstSupportedLanguage() {
        assertEquals("ko-KR", selectAppLocaleTag(listOf("fr-FR", "ko-KR", "de-DE")))
        assertEquals("es-MX", selectAppLocaleTag(listOf("es-MX", "de-DE")))
    }

    @Test
    fun supportsSimplifiedChineseAndSkipsTraditionalChinese() {
        assertEquals("zh-Hans", selectAppLocaleTag(listOf("zh-Hans")))
        assertEquals("zh-Hans-CN", selectAppLocaleTag(listOf("zh-CN")))
        assertEquals("zh-Hans-SG", selectAppLocaleTag(listOf("zh-SG")))
        assertEquals("de-DE", selectAppLocaleTag(listOf("zh-Hant-TW", "de-DE")))
        assertEquals("en-HK", selectAppLocaleTag(listOf("zh-HK")))
        assertEquals("en-CN", selectAppLocaleTag(listOf("zh-Hant-CN")))
        assertEquals("zh-Hans-TW", selectAppLocaleTag(listOf("zh-Hans-TW")))
    }

    @Test
    fun usesEnglishWhenNoPreferredLanguageIsSupported() {
        assertEquals("en", selectAppLocaleTag(emptyList()))
        assertEquals("en-CA", selectAppLocaleTag(listOf("fr-CA", "it-IT")))
    }
}
