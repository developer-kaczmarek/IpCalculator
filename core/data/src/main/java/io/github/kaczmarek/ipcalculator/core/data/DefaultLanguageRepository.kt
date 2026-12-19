package io.github.kaczmarek.ipcalculator.core.data

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import io.github.kaczmarek.ipcalculator.core.model.Language
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

internal class DefaultLanguageRepository(
    private val context: Context,
) : LanguageRepository {

    private val languageUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun observeLanguage(): Flow<Language> = callbackFlow {
        val sendLanguage = {
            trySend(getSelectedLanguage())
        }

        sendLanguage()

        val listener = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                sendLanguage()
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                // No-op
            }
        }

        context.registerComponentCallbacks(listener)

        launch {
            languageUpdates.collect { sendLanguage() }
        }

        awaitClose {
            context.unregisterComponentCallbacks(listener)
        }
    }.distinctUntilChanged()

    override fun getSelectedLanguage(): Language {
        val appLocales = AppCompatDelegate.getApplicationLocales().toLocales()
        val systemLocales = ConfigurationCompat.getLocales(Resources.getSystem().configuration).toLocales()

        return (appLocales + systemLocales).firstNotNullOfOrNull { locale ->
            Language.entries.find { it.code == locale.language }
        } ?: Language.English
    }

    override fun updateLanguageConfiguration(language: Language) {
        val locales = LocaleListCompat.forLanguageTags(language.code)
        AppCompatDelegate.setApplicationLocales(locales)
        languageUpdates.tryEmit(Unit)
    }

    private fun LocaleListCompat.toLocales(): List<Locale> {
        return (0 until size()).mapNotNull(::get)
    }
}