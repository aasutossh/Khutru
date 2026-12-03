package app.khutru.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How the palette is chosen: wallpaper colours (Android 12+), a preset seed, or a user-picked seed. */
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

class SettingsRepository(private val context: Context) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val palette = stringPreferencesKey("palette_source")
        val seed = intPreferencesKey("seed_color")
        val amoled = booleanPreferencesKey("amoled_black")
    }

    val appearance: Flow<AppearanceSettings> = context.dataStore.data.map { p ->
        AppearanceSettings(
            themeMode = p[Keys.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            paletteSource = p[Keys.palette]?.let { runCatching { PaletteSource.valueOf(it) }.getOrNull() } ?: PaletteSource.SEED,
            seedColor = p[Keys.seed] ?: AppearanceSettings.DEFAULT_SEED,
            amoledBlack = p[Keys.amoled] ?: false,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.themeMode] = mode.name }
    suspend fun setPaletteSource(source: PaletteSource) = context.dataStore.edit { it[Keys.palette] = source.name }
    suspend fun setSeedColor(argb: Int) = context.dataStore.edit { it[Keys.seed] = argb }
    suspend fun setAmoledBlack(on: Boolean) = context.dataStore.edit { it[Keys.amoled] = on }
}
