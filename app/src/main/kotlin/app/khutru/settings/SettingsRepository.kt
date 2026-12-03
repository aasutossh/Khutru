package app.khutru.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.khutru.core.calendar.CalendarMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How the palette is chosen: wallpaper colours (Android 12+) or a seed colour. */
enum class PaletteSource { DYNAMIC, SEED }

data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val paletteSource: PaletteSource = PaletteSource.SEED,
    val seedColor: Int = DEFAULT_SEED,
    val amoledBlack: Boolean = false,
) {
    companion object {
        /** Terracotta, the colour of a clay khutruke. */
        const val DEFAULT_SEED: Int = 0xFFC8642D.toInt()
    }
}

/** How dates and amounts are shown. */
data class DisplaySettings(
    val calendar: CalendarMode = CalendarMode.BS,
    val nepaliLanguage: Boolean = false,
    val devanagariDigits: Boolean = false,
    val homeCurrency: String = "NPR",
    val privacyMode: Boolean = false,
)

/** [appLock]: fingerprint/face or the phone's PIN when opening the app. [hideInRecents]: blank preview and no screenshots. */
data class SecuritySettings(val appLock: Boolean = false, val hideInRecents: Boolean = false)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val palette = stringPreferencesKey("palette_source")
        val seed = intPreferencesKey("seed_color")
        val amoled = booleanPreferencesKey("amoled_black")
        val calendar = stringPreferencesKey("calendar_mode")
        val nepali = booleanPreferencesKey("nepali_language")
        val devanagari = booleanPreferencesKey("devanagari_digits")
        val homeCurrency = stringPreferencesKey("home_currency")
        val privacy = booleanPreferencesKey("privacy_mode")
        val localUserId = stringPreferencesKey("local_user_id")
        val seeded = booleanPreferencesKey("defaults_seeded")
        val appLock = booleanPreferencesKey("app_lock")
        val secure = booleanPreferencesKey("hide_in_recents")
        val salary = stringPreferencesKey("salary_profile")
        val sync = stringPreferencesKey("sync_state")
    }

    val appearance: Flow<AppearanceSettings> = context.dataStore.data.map { p ->
        AppearanceSettings(
            themeMode = p[Keys.themeMode].enumOr(ThemeMode.SYSTEM),
            paletteSource = p[Keys.palette].enumOr(PaletteSource.SEED),
            seedColor = p[Keys.seed] ?: AppearanceSettings.DEFAULT_SEED,
            amoledBlack = p[Keys.amoled] ?: false,
        )
    }

    val display: Flow<DisplaySettings> = context.dataStore.data.map { p ->
        DisplaySettings(
            calendar = p[Keys.calendar].enumOr(CalendarMode.BS),
            nepaliLanguage = p[Keys.nepali] ?: false,
            devanagariDigits = p[Keys.devanagari] ?: false,
            homeCurrency = p[Keys.homeCurrency] ?: "NPR",
            privacyMode = p[Keys.privacy] ?: false,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.themeMode] = mode.name }
    suspend fun setPaletteSource(source: PaletteSource) = context.dataStore.edit { it[Keys.palette] = source.name }
    suspend fun setSeedColor(argb: Int) = context.dataStore.edit { it[Keys.seed] = argb }
    suspend fun setAmoledBlack(on: Boolean) = context.dataStore.edit { it[Keys.amoled] = on }
    suspend fun setCalendar(mode: CalendarMode) = context.dataStore.edit { it[Keys.calendar] = mode.name }
    suspend fun setNepaliLanguage(on: Boolean) = context.dataStore.edit { it[Keys.nepali] = on }
    suspend fun setDevanagariDigits(on: Boolean) = context.dataStore.edit { it[Keys.devanagari] = on }
    suspend fun setHomeCurrency(code: String) = context.dataStore.edit { it[Keys.homeCurrency] = code }
    suspend fun setPrivacyMode(on: Boolean) = context.dataStore.edit { it[Keys.privacy] = on }

    val security: Flow<SecuritySettings> = context.dataStore.data.map { p ->
        SecuritySettings(appLock = p[Keys.appLock] ?: false, hideInRecents = p[Keys.secure] ?: false)
    }
    suspend fun setAppLock(on: Boolean) = context.dataStore.edit { it[Keys.appLock] = on }
    suspend fun setHideInRecents(on: Boolean) = context.dataStore.edit { it[Keys.secure] = on }

    /** Salary profile as JSON (see app.khutru.data.SalaryProfile); null until set up. */
    val salaryJson: Flow<String?> = context.dataStore.data.map { it[Keys.salary] }
    suspend fun setSalaryJson(json: String) = context.dataStore.edit { it[Keys.salary] = json }

    /** Sync connection and session as JSON (see app.khutru.sync.SyncState). App data is excluded from Android backup. */
    val syncJson: Flow<String?> = context.dataStore.data.map { it[Keys.sync] }
    suspend fun setSyncJson(json: String?) = context.dataStore.edit { if (json == null) it.remove(Keys.sync) else it[Keys.sync] = json }

    /** Replaces the install's local user id (after signing in, the server user id takes over). */
    suspend fun setLocalUserId(id: String) = context.dataStore.edit { it[Keys.localUserId] = id }

    /** Stable id for this install when no server account is signed in. */
    suspend fun localUserId(): String {
        val existing = context.dataStore.data.first()[Keys.localUserId]
        if (existing != null) return existing
        val id = UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.localUserId] = id }
        return id
    }

    suspend fun defaultsSeeded(): Boolean = context.dataStore.data.first()[Keys.seeded] ?: false
    suspend fun markDefaultsSeeded() = context.dataStore.edit { it[Keys.seeded] = true }
}

private inline fun <reified E : Enum<E>> String?.enumOr(default: E): E =
    this?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
