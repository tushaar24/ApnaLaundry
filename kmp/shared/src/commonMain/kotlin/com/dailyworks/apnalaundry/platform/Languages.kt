package com.dailyworks.apnalaundry.platform

import com.dailyworks.apnalaundry.core.AppLanguage
import com.dailyworks.apnalaundry.core.I18n
import com.dailyworks.apnalaundry.data.Prefs
import com.dailyworks.apnalaundry.resources.Res
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.koin.compose.Di

/** The app's language: loads a word list (composeResources/files/i18n) and remembers the choice. */
object Languages {
    private val scope = MainScope()

    /** Whether the person has picked a language on this phone (Android's I18n.chosen). */
    fun chosen(): Boolean = Di.get<Prefs>().current.language != null

    suspend fun load(lang: AppLanguage) {
        val text = if (lang == AppLanguage.EN) null
        else runCatching { Res.readBytes("files/i18n/${lang.code}.json").decodeToString() }.getOrNull()
        I18n.use(lang, text)
    }

    /** Saves [lang] and switches the app to it (the screens redraw in it). */
    fun switchTo(lang: AppLanguage) {
        Di.get<Prefs>().edit { it.copy(language = lang.code) }
        scope.launch { load(lang) }
    }
}
