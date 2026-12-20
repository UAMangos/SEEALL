package com.invisible.app.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.invisible.app.ui.screens.RadioStation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.invisibleDataStore: DataStore<Preferences> by preferencesDataStore(name = "invisible_prefs")

object SettingsRepository {

    private val OPENCELLID_API_KEY = stringPreferencesKey("opencellid_api_key")
    private val BUTTON_STYLE = stringPreferencesKey("button_style")

    /** Дизайн кнопок главного экрана: "3d" (объёмные, по умолчанию) или "neon" (светящиеся плитки). */
    fun buttonStyle(context: Context): Flow<String> =
        context.applicationContext.invisibleDataStore.data.map { prefs -> prefs[BUTTON_STYLE] ?: "3d" }

    suspend fun setButtonStyle(context: Context, style: String) {
        context.applicationContext.invisibleDataStore.edit { prefs -> prefs[BUTTON_STYLE] = style }
    }

    private val COMPASS_MODE = stringPreferencesKey("compass_mode")

    /** Режимы Compass: arrow (по умолчанию) и aurora. */
    private val COMPASS_MODES = setOf("arrow", "aurora")

    /** Последний режим; удалённые и неизвестные значения читаются как "arrow". */
    fun compassMode(context: Context): Flow<String> =
        context.applicationContext.invisibleDataStore.data
            .map { prefs -> prefs[COMPASS_MODE]?.takeIf { it in COMPASS_MODES } ?: "arrow" }
            .catch { emit("arrow") }

    suspend fun setCompassMode(context: Context, mode: String) {
        context.applicationContext.invisibleDataStore.edit { prefs ->
            prefs[COMPASS_MODE] = if (mode in COMPASS_MODES) mode else "arrow"
        }
    }

    /** Включена ли заставка [id]. Пока пользователь ничего не менял, действует значение по умолчанию. */
    fun isScreensaverEnabled(context: Context, id: String): Flow<Boolean> {
        val key = booleanPreferencesKey("saver_$id")
        val default = Screensavers.all.firstOrNull { it.id == id }?.enabledByDefault ?: false
        return context.applicationContext.invisibleDataStore.data.map { prefs -> prefs[key] ?: default }
    }

    /** Идентификаторы всех включённых заставок в порядке списка. Пусто, если пользователь выключил все. */
    fun enabledScreensavers(context: Context): Flow<List<String>> =
        context.applicationContext.invisibleDataStore.data.map { prefs ->
            Screensavers.all
                .filter { prefs[booleanPreferencesKey("saver_${it.id}")] ?: it.enabledByDefault }
                .map { it.id }
        }

    suspend fun setScreensaverEnabled(context: Context, id: String, enabled: Boolean) {
        val key = booleanPreferencesKey("saver_$id")
        context.applicationContext.invisibleDataStore.edit { prefs -> prefs[key] = enabled }
    }

    private val PULSE_ENABLED = booleanPreferencesKey("saver_pulse")

    /** Движутся ли заставки в такт музыке (по умолчанию нет). */
    fun isPulseEnabled(context: Context): Flow<Boolean> =
        context.applicationContext.invisibleDataStore.data.map { prefs -> prefs[PULSE_ENABLED] ?: false }

    suspend fun setPulseEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.invisibleDataStore.edit { prefs -> prefs[PULSE_ENABLED] = enabled }
    }

    // ─── «♥ Свои» радиостанции из Radio Browser ───

    private val RADIO_FAVORITES = stringPreferencesKey("radio_favorites")

    /** Любимые станции (♥), сохраняются в DataStore как JSON-массив. */
    fun radioFavorites(context: Context): Flow<List<RadioStation>> =
        context.applicationContext.invisibleDataStore.data
            .map { prefs -> RadioStation.jsonToArray(prefs[RADIO_FAVORITES]) }
            .catch { emit(emptyList()) }

    suspend fun saveRadioFavorites(context: Context, stations: List<RadioStation>) {
        context.applicationContext.invisibleDataStore.edit { prefs ->
            if (stations.isEmpty()) prefs.remove(RADIO_FAVORITES)
            else prefs[RADIO_FAVORITES] = RadioStation.arrayToJson(stations)
        }
    }

    /**
     * Добавить или убрать из «♥ Своих» по id; возвращает новый список.
     * Чтение и запись выполняются в одной транзакции [edit], поэтому быстрые двойные нажатия не теряют переключение.
     */
    suspend fun toggleFavorite(context: Context, station: RadioStation): List<RadioStation> {
        var updated = emptyList<RadioStation>()
        context.applicationContext.invisibleDataStore.edit { prefs ->
            val current = RadioStation.jsonToArray(prefs[RADIO_FAVORITES])
            updated = if (current.any { it.id == station.id }) {
                current.filterNot { it.id == station.id }
            } else {
                current + station
            }
            if (updated.isEmpty()) prefs.remove(RADIO_FAVORITES)
            else prefs[RADIO_FAVORITES] = RadioStation.arrayToJson(updated)
        }
        return updated
    }

    suspend fun isFavorite(context: Context, station: RadioStation): Boolean =
        radioFavorites(context).first().any { it.id == station.id }

    suspend fun getOpenCellIdKey(context: Context): String? =
        context.applicationContext.invisibleDataStore.data.first()[OPENCELLID_API_KEY]

    suspend fun saveOpenCellIdKey(context: Context, key: String) {
        context.applicationContext.invisibleDataStore.edit { prefs ->
            if (key.isBlank()) prefs.remove(OPENCELLID_API_KEY) else prefs[OPENCELLID_API_KEY] = key.trim()
        }
    }
}
