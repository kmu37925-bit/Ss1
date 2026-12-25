package com.dayflow.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.AppTheme
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.dayflowSettings by preferencesDataStore("dayflow_settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val languageKey = stringPreferencesKey("language")
    private val themeKey = stringPreferencesKey("theme")

    private val preferences = context.dayflowSettings.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val language: Flow<AppLanguage> = preferences.map { values ->
        values[languageKey]?.let { value -> AppLanguage.entries.firstOrNull { it.name == value } } ?: AppLanguage.AR
    }

    val theme: Flow<AppTheme> = preferences.map { values ->
        values[themeKey]?.let { value -> AppTheme.entries.firstOrNull { it.name == value } } ?: AppTheme.SYSTEM
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dayflowSettings.edit { it[languageKey] = language.name }
    }

    suspend fun setTheme(theme: AppTheme) {
        context.dayflowSettings.edit { it[themeKey] = theme.name }
    }
}
