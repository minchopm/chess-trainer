package com.artesoft.brasspawn.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocaleMatchingTest {
    private val tables = listOf("en", "en-US", "eu-ES", "fa", "fa-AF", "fa-IR", "fil", "he",
        "nb", "zh-Hans", "zh-Hant", "zh-Hant-HK")

    @Test fun regionAndScriptStaySpecificWhenAvailable() {
        for ((language, expected) in mapOf("fa-AF" to "fa-AF", "fa-IR" to "fa-IR", "fa-TJ" to "fa",
            "zh-HK" to "zh-Hant-HK", "zh-Hant-HK" to "zh-Hant-HK", "zh-Hans-HK" to "zh-Hans",
            "zh-TW" to "zh-Hant", "en-GB" to "en")) {
            assertEquals(language, expected, Strings.matchLocale(Locale.forLanguageTag(language), tables))
        }
    }

    @Test fun baseLanguagesAndLegacyDeviceTagsFindTheirTranslation() {
        for ((language, expected) in mapOf("eu" to "eu-ES", "eu-FR" to "eu-ES",
            "tl-PH" to "fil", "iw-IL" to "he", "nn-NO" to "nb")) {
            assertEquals(language, expected, Strings.matchLocale(Locale.forLanguageTag(language), tables))
        }
        assertNull(Strings.matchLocale(Locale.forLanguageTag("ga-IE"), tables))
    }
}
