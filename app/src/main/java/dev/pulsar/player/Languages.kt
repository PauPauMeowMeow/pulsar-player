package dev.pulsar.player

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

internal val languageNames = linkedMapOf(
    "en" to "English",
    "ru" to "Русский",
    "de" to "Deutsch",
    "es" to "Español"
)

internal fun effectiveLanguage(selection: String, systemTag: String): String {
    val code = Locale.forLanguageTag(selection.ifEmpty { systemTag }.replace('_', '-')).language
    return code.takeIf { it in languageNames } ?: "en"
}

class Languages(private val app: Application) {
    private val prefs = app.getSharedPreferences("pulsar_language", Context.MODE_PRIVATE)
    private val mutableSelection = MutableStateFlow(readSelection())
    private val mutableEffective = MutableStateFlow(calculateEffective(mutableSelection.value))
    val selection: StateFlow<String> = mutableSelection
    val effective: StateFlow<String> = mutableEffective

    @Volatile
    private var localized = makeContext(mutableEffective.value)

    fun refresh() {
        publish(readSelection(), force = true)
    }

    fun select(tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            app.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            prefs.edit().putString("selection", tag).apply()
        }
        publish(tag, force = true)
    }

    @Synchronized
    private fun publish(tag: String, force: Boolean = false) {
        val code = calculateEffective(tag)
        if (force || code != mutableEffective.value) localized = makeContext(code)
        mutableSelection.value = tag
        mutableEffective.value = code
    }

    fun wrapActivityContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val configuration = Configuration(base.resources.configuration)
        val locale = Locale.forLanguageTag(mutableEffective.value)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        return base.createConfigurationContext(configuration)
    }

    fun localizedContext(): Context = localized

    private fun makeContext(code: String): Context {
        val configuration = Configuration(app.resources.configuration)
        val locale = Locale.forLanguageTag(code)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        return app.createConfigurationContext(configuration)
    }

    fun string(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)

    fun quantity(@PluralsRes id: Int, count: Int, vararg args: Any): String =
        localized.resources.getQuantityString(id, count, *args)

    fun systemPrimaryTag(): String {
        if (Build.VERSION.SDK_INT >= 33) {
            return app.getSystemService(LocaleManager::class.java).systemLocales.get(0)?.toLanguageTag().orEmpty()
        }
        return Resources.getSystem().configuration.locales.get(0)?.toLanguageTag().orEmpty()
    }

    private fun calculateEffective(selected: String): String = effectiveLanguage(selected, systemPrimaryTag())

    private fun readSelection(): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = app.getSystemService(LocaleManager::class.java).applicationLocales
            return (if (locales.isEmpty) null else locales.get(0))?.language.orEmpty().takeIf { it in languageNames } ?: ""
        }
        return prefs.getString("selection", "").orEmpty().takeIf { it in languageNames } ?: ""
    }
}

internal fun Context.localizedString(@StringRes id: Int, vararg args: Any): String =
    (applicationContext as PulsarApp).languages.string(id, *args)
