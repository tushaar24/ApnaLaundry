package com.dailyworks.apnalaundry.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/** The app's languages: English + 10 Indian languages (same list as the Android app). */
enum class AppLanguage(val code: String, val native: String, val english: String) {
    EN("en", "English", "English"),
    HI("hi", "हिन्दी", "Hindi"),
    MR("mr", "मराठी", "Marathi"),
    GU("gu", "ગુજરાતી", "Gujarati"),
    BN("bn", "বাংলা", "Bengali"),
    TA("ta", "தமிழ்", "Tamil"),
    TE("te", "తెలుగు", "Telugu"),
    KN("kn", "ಕನ್ನಡ", "Kannada"),
    ML("ml", "മലയാളം", "Malayalam"),
    PA("pa", "ਪੰਜਾਬੀ", "Punjabi"),
    OR("or", "ଓଡ଼ିଆ", "Odia");

    companion object {
        fun of(code: String?): AppLanguage? = entries.firstOrNull { it.code == code }
    }
}

/**
 * The language the app speaks. Screen text is written in English and wrapped in [tr]; each
 * language's catalogue (composeResources/files/i18n/<code>.json — the same files as the
 * Android app's assets/i18n, English → translation) supplies the words, and a text it lacks
 * shows in English. Placeholders are named: tr("Picked up · {name}", "name" to nm).
 *
 * The UI collects [current] at the root and redraws everything when the language changes.
 */
object I18n {
    private val _current = MutableStateFlow(AppLanguage.EN)
    val current: StateFlow<AppLanguage> = _current
    val language: AppLanguage get() = _current.value

    private var table: Map<String, String> = emptyMap()

    /** Switches to [lang] with its catalogue ([catalogueJson] = the file's text; null for English). */
    fun use(lang: AppLanguage, catalogueJson: String?) {
        table = if (lang == AppLanguage.EN || catalogueJson == null) emptyMap()
        else runCatching { Json.decodeFromString<Map<String, String>>(catalogueJson) }.getOrDefault(emptyMap())
        _current.value = lang
    }

    private var forceEnglish = false

    /** [block]'s text in English whatever the app's language (the bill document). UI thread only. */
    fun <T> english(block: () -> T): T {
        val prev = forceEnglish
        forceEnglish = true
        try { return block() } finally { forceEnglish = prev }
    }

    fun tr(src: String, args: Array<out Pair<String, Any?>>): String {
        val t = if (forceEnglish) src else table[src] ?: src
        if (args.isEmpty()) return t
        var out = t
        for ((k, v) in args) out = out.replace("{$k}", v?.toString().orEmpty())
        return out
    }
}

/** Screen text in the app's language ([src] is the English text). */
fun tr(src: String, vararg args: Pair<String, Any?>): String = I18n.tr(src, args)

/** Marks an English text shown later through tr(variable). */
fun i18n(src: String): String = src
