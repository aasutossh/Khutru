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
data class SecuritySettings(
    val appLock: Boolean = false, val hideInRecents: Boolean = false,
    /** Lock with a Khutru PIN instead of the phone's lock; [pinLength] digits. */
    val pinLength: Int = 0,
    /** With a Khutru PIN, a fingerprint/face also unlocks. */
    val pinBiometric: Boolean = false,
) { val usesPin get() = pinLength > 0 }

/** Result of a PIN check: [waitMs] > 0 means too many wrong tries, try again after that long. */
data class PinCheck(val ok: Boolean, val waitMs: Long = 0, val triesLeft: Int = 0)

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
        val pinHash = stringPreferencesKey("pin_hash")
        val pinSalt = stringPreferencesKey("pin_salt")
        val pinLength = androidx.datastore.preferences.core.intPreferencesKey("pin_length")
        val pinBiometric = booleanPreferencesKey("pin_biometric")
        val pinFails = androidx.datastore.preferences.core.intPreferencesKey("pin_fails")
        val pinLockedUntil = androidx.datastore.preferences.core.longPreferencesKey("pin_locked_until")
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
        SecuritySettings(appLock = p[Keys.appLock] ?: false, hideInRecents = p[Keys.secure] ?: false,
            pinLength = if (p[Keys.pinHash] != null) p[Keys.pinLength] ?: 0 else 0, pinBiometric = p[Keys.pinBiometric] ?: false)
    }

    /** Sets (or replaces) the Khutru PIN; stored only as a salted PBKDF2 hash. */
    suspend fun setPin(pin: String) {
        val salt = PinHasher.newSalt()
        val hash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHasher.hash(pin, salt) }
        context.dataStore.edit {
            it[Keys.pinSalt] = salt; it[Keys.pinHash] = hash; it[Keys.pinLength] = pin.length
            it[Keys.pinFails] = 0; it.remove(Keys.pinLockedUntil)
        }
    }
    suspend fun clearPin() = context.dataStore.edit {
        it.remove(Keys.pinHash); it.remove(Keys.pinSalt); it.remove(Keys.pinLength); it.remove(Keys.pinBiometric)
        it.remove(Keys.pinFails); it.remove(Keys.pinLockedUntil)
    }
    suspend fun setPinBiometric(on: Boolean) = context.dataStore.edit { it[Keys.pinBiometric] = on }
    /** Clears the wrong-try count after another way of unlocking (fingerprint or the phone's lock) succeeded. */
    suspend fun resetPinTries() = context.dataStore.edit { it[Keys.pinFails] = 0; it.remove(Keys.pinLockedUntil) }

    /**
     * Checks [pin]. Every 5 wrong tries in a row lock PIN entry for a while (30 s, then 1, 2, 4… minutes, at most an
     * hour); the count survives restarts so closing the app does not reset it.
     */
    suspend fun checkPin(pin: String, now: Long = System.currentTimeMillis()): PinCheck {
        val p = context.dataStore.data.first()
        val until = p[Keys.pinLockedUntil] ?: 0
        if (until > now) return PinCheck(false, waitMs = until - now)
        val hash = p[Keys.pinHash] ?: return PinCheck(false)
        val salt = p[Keys.pinSalt] ?: return PinCheck(false)
        if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHasher.matches(pin, salt, hash) }) { resetPinTries(); return PinCheck(true) }
        val fails = (p[Keys.pinFails] ?: 0) + 1
        val wait = if (fails % PIN_TRIES == 0) minOf(60 * 60_000L, 30_000L shl (fails / PIN_TRIES - 1).coerceAtMost(7)) else 0L
        context.dataStore.edit { it[Keys.pinFails] = fails; if (wait > 0) it[Keys.pinLockedUntil] = now + wait }
        return PinCheck(false, waitMs = wait, triesLeft = PIN_TRIES - fails % PIN_TRIES)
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

private const val PIN_TRIES = 5

/** Salted PBKDF2-HMAC-SHA256 for the Khutru PIN; the PIN itself is never stored. */
object PinHasher {
    private const val ITERATIONS = 120_000
    fun newSalt(): String = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
    fun hash(pin: String, salt: String): String {
        val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), android.util.Base64.decode(salt, android.util.Base64.NO_WRAP), ITERATIONS, 256)
        val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return android.util.Base64.encodeToString(key, android.util.Base64.NO_WRAP)
    }
    fun matches(pin: String, salt: String, hash: String): Boolean =
        java.security.MessageDigest.isEqual(hash(pin, salt).toByteArray(), hash.toByteArray())
}
