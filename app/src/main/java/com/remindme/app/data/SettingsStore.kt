package com.remindme.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.remindme.app.ui.AppTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(private val ctx: Context) {
    private val themeKey = stringPreferencesKey("theme")
    private val h24Key = booleanPreferencesKey("use_24h")
    private val snoozeKey = intPreferencesKey("snooze_minutes")

    val theme: Flow<AppTheme> = ctx.dataStore.data.map { p ->
        runCatching { AppTheme.valueOf(p[themeKey] ?: AppTheme.LIGHT.name) }
            .getOrDefault(AppTheme.LIGHT)
    }

    val is24h: Flow<Boolean> = ctx.dataStore.data.map { it[h24Key] ?: false }

    val snoozeMinutes: Flow<Int> = ctx.dataStore.data.map {
        (it[snoozeKey] ?: 5).coerceIn(1, 180)
    }

    suspend fun setTheme(t: AppTheme) {
        ctx.dataStore.edit { it[themeKey] = t.name }
    }

    suspend fun set24h(v: Boolean) {
        ctx.dataStore.edit { it[h24Key] = v }
    }

    suspend fun setSnoozeMinutes(minutes: Int) {
        ctx.dataStore.edit { it[snoozeKey] = minutes.coerceIn(1, 180) }
    }
}
