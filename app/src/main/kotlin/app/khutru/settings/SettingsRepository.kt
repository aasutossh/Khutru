package app.khutru.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.khutru.core.calendar.CalendarMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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
        const val DEFAULT_SEED: Int = 0xFF4B57C8.toInt() // Indigo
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
        val activeTag = stringPreferencesKey("active_tag")
        val defaultAccount = stringPreferencesKey("default_account")
        val sharedInTotals = androidx.datastore.preferences.core.stringSetPreferencesKey("shared_in_totals")
        val pendingInvite = stringPreferencesKey("pending_invite")
        val onboarded = booleanPreferencesKey("onboarded")
        val featuresOff = androidx.datastore.preferences.core.stringSetPreferencesKey("features_off")
        val autoEmi = androidx.datastore.preferences.core.stringSetPreferencesKey("auto_emi_loans")
        val hintsOff = androidx.datastore.preferences.core.stringSetPreferencesKey("builtin_hints_off")
        val homeLayout = stringPreferencesKey("home_layout")
        val addSteps = stringPreferencesKey("add_steps")
        val gettingStartedHidden = booleanPreferencesKey("getting_started_hidden")
        val pinHash = stringPreferencesKey("pin_hash")
        val pinSalt = stringPreferencesKey("pin_salt")
        val pinLength = androidx.datastore.preferences.core.intPreferencesKey("pin_length")
        val pinBiometric = booleanPreferencesKey("pin_biometric")
        val pinFails = androidx.datastore.preferences.core.intPreferencesKey("pin_fails")
        // A pause after wrong tries is timed on the uptime clock, which the user cannot set: its length, when it began
        // (elapsedRealtime) and the boot it began in. After a reboot the pause starts over.
        val pinWait = androidx.datastore.preferences.core.longPreferencesKey("pin_wait_ms")
        val pinWaitFrom = androidx.datastore.preferences.core.longPreferencesKey("pin_wait_from")
        val pinWaitBoot = androidx.datastore.preferences.core.intPreferencesKey("pin_wait_boot")
        val salary = stringPreferencesKey("salary_profile")
        val sync = stringPreferencesKey("sync_state")
        val smsPatterns = stringPreferencesKey("sms_user_patterns")
        val reminder = intPreferencesKey("daily_reminder_minute")
    }

    /** Daily "Did you add today's spending?" reminder: minute of the day (20:00 by default), or [REMINDER_OFF]. */
    val reminderMinute: Flow<Int> = context.dataStore.data.map { it[Keys.reminder] ?: DEFAULT_REMINDER }.distinctUntilChanged()
    suspend fun setReminderMinute(minute: Int) = context.dataStore.edit { it[Keys.reminder] = minute }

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
    /** Built-in SMS recognitions (RemarkHints.Builtin names) the user switched off. */
    val builtinHintsOff: kotlinx.coroutines.flow.Flow<Set<String>> = context.dataStore.data.map { it[Keys.hintsOff] ?: emptySet() }
    suspend fun setBuiltinHint(name: String, on: Boolean) = context.dataStore.edit {
        val now = it[Keys.hintsOff] ?: emptySet()
        it[Keys.hintsOff] = if (on) now - name else now + name
    }

    /** Loans whose EMI, recognised in a bank SMS, is recorded without asking. */
    val autoEmiLoans: kotlinx.coroutines.flow.Flow<Set<String>> = context.dataStore.data.map { it[Keys.autoEmi] ?: emptySet() }
    suspend fun setAutoEmi(loanId: String, on: Boolean) = context.dataStore.edit {
        val now = it[Keys.autoEmi] ?: emptySet()
        it[Keys.autoEmi] = if (on) now + loanId else now - loanId
    }

    suspend fun setNepaliLanguage(on: Boolean) = context.dataStore.edit { it[Keys.nepali] = on }
    /** The app's language and its digits in one write: the screen rebuilds on the change, so a second write could be cut off. */
    suspend fun setLanguage(nepali: Boolean) = context.dataStore.edit { it[Keys.nepali] = nepali; it[Keys.devanagari] = nepali }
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
            it[Keys.pinFails] = 0; it.remove(Keys.pinWait)
        }
    }
    suspend fun clearPin() = context.dataStore.edit {
        it.remove(Keys.pinHash); it.remove(Keys.pinSalt); it.remove(Keys.pinLength); it.remove(Keys.pinBiometric)
        it.remove(Keys.pinFails); it.remove(Keys.pinWait)
    }
    suspend fun setPinBiometric(on: Boolean) = context.dataStore.edit { it[Keys.pinBiometric] = on }

    /**
     * Checks [pin]. Every 5 wrong tries in a row lock PIN entry for a while (30 s, then 1, 2, 4… minutes, at most an
     * hour); the count survives restarts so closing the app does not reset it, and changing the phone's clock does
     * not shorten a pause. [elapsed] and [boot] are the uptime clock and boot number (parameters for tests).
     */
    /** Android's boot counter; changes on every reboot (0 where unavailable). */
    private fun bootCount(): Int =
        runCatching { android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT) }.getOrDefault(0)

    suspend fun checkPin(pin: String, elapsed: Long = android.os.SystemClock.elapsedRealtime(), boot: Int = bootCount()): PinCheck {
        val p = context.dataStore.data.first()
        val wait = p[Keys.pinWait] ?: 0
        if (wait > 0) {
            val from = p[Keys.pinWaitFrom] ?: 0
            if (p[Keys.pinWaitBoot] != boot || elapsed < from) {
                // Rebooted since the pause began: the uptime clock restarted, so the pause starts over.
                context.dataStore.edit { it[Keys.pinWaitFrom] = elapsed; it[Keys.pinWaitBoot] = boot }
                return PinCheck(false, waitMs = wait)
            }
            val left = wait - (elapsed - from)
            if (left > 0) return PinCheck(false, waitMs = left)
            context.dataStore.edit { it.remove(Keys.pinWait) }
        }
        val hash = p[Keys.pinHash] ?: return PinCheck(false)
        val salt = p[Keys.pinSalt] ?: return PinCheck(false)
        if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHasher.matches(pin, salt, hash) }) {
            context.dataStore.edit { it[Keys.pinFails] = 0 }
            return PinCheck(true)
        }
        val fails = (p[Keys.pinFails] ?: 0) + 1
        val pause = if (fails % PIN_TRIES == 0) minOf(60 * 60_000L, 30_000L shl (fails / PIN_TRIES - 1).coerceAtMost(7)) else 0L
        context.dataStore.edit {
            it[Keys.pinFails] = fails
            if (pause > 0) { it[Keys.pinWait] = pause; it[Keys.pinWaitFrom] = elapsed; it[Keys.pinWaitBoot] = boot }
        }
        return PinCheck(false, waitMs = pause, triesLeft = PIN_TRIES - fails % PIN_TRIES)
    }
    /** Tag added to every new entry while set (e.g. during a trip). */
    val activeTagId: Flow<String?> = context.dataStore.data.map { it[Keys.activeTag] }
    suspend fun setActiveTagId(id: String?) = context.dataStore.edit { if (id == null) it.remove(Keys.activeTag) else it[Keys.activeTag] = id }

    /** The account this phone's person uses most: picked first for new entries and listed first everywhere. */
    val defaultAccountId: Flow<String?> = context.dataStore.data.map { it[Keys.defaultAccount] }
    suspend fun setDefaultAccountId(id: String?) = context.dataStore.edit { if (id == null) it.remove(Keys.defaultAccount) else it[Keys.defaultAccount] = id }

    /** Accounts family members shared with me that I still count in my own totals (by default theirs are left out). */
    val sharedInTotals: Flow<Set<String>> = context.dataStore.data.map { it[Keys.sharedInTotals].orEmpty() }
    suspend fun setSharedInTotals(id: String, on: Boolean) = context.dataStore.edit {
        val now = it[Keys.sharedInTotals].orEmpty()
        it[Keys.sharedInTotals] = if (on) now + id else now - id
    }

    /** First-run setup done (or skipped because the phone already had accounts). */
    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[Keys.onboarded] ?: false }
    suspend fun setOnboarded() = context.dataStore.edit { it[Keys.onboarded] = true }

    val features: Flow<Features> = context.dataStore.data.map { p ->
        Features(p[Keys.featuresOff].orEmpty().mapNotNull { n -> Feature.entries.firstOrNull { it.name == n } }.toSet())
    }
    suspend fun setFeature(f: Feature, on: Boolean) = context.dataStore.edit {
        val now = it[Keys.featuresOff].orEmpty()
        it[Keys.featuresOff] = if (on) now - f.name else now + f.name
    }

    /** Home's widgets in order, each with on/off ("FLOW:1,BUDGETS:0,…"); null until the user edits Home. */
    val homeLayout: Flow<String?> = context.dataStore.data.map { it[Keys.homeLayout] }
    suspend fun setHomeLayout(layout: String) = context.dataStore.edit { it[Keys.homeLayout] = layout }

    /** The questions a new entry asks, step by step ("TITLE,CATEGORY,AMOUNT|1|1", see ui.txn.AddSteps); null = defaults. */
    val addSteps: Flow<String?> = context.dataStore.data.map { it[Keys.addSteps] }
    suspend fun setAddSteps(steps: String) = context.dataStore.edit { it[Keys.addSteps] = steps }

    /** Home's "Getting started" checklist, once the user has closed it. */
    val gettingStartedHidden: Flow<Boolean> = context.dataStore.data.map { it[Keys.gettingStartedHidden] ?: false }
    suspend fun setGettingStartedHidden() = context.dataStore.edit { it[Keys.gettingStartedHidden] = true }

    /** Family invite code read from a pasted invite, kept until the user has signed in and joined. */
    val pendingInvite: Flow<String?> = context.dataStore.data.map { it[Keys.pendingInvite] }
    suspend fun setPendingInvite(code: String?) = context.dataStore.edit { if (code == null) it.remove(Keys.pendingInvite) else it[Keys.pendingInvite] = code }

    suspend fun setAppLock(on: Boolean) = context.dataStore.edit { it[Keys.appLock] = on }
    suspend fun setHideInRecents(on: Boolean) = context.dataStore.edit { it[Keys.secure] = on }

    /** Salary profile as JSON (see app.khutru.data.SalaryProfile); null until set up. */
    val salaryJson: Flow<String?> = context.dataStore.data.map { it[Keys.salary] }
    suspend fun setSalaryJson(json: String) = context.dataStore.edit { it[Keys.salary] = json }

    /** Sync connection and session as JSON (see app.khutru.sync.SyncState). App data is excluded from Android backup. */
    val syncJson: Flow<String?> = context.dataStore.data.map { it[Keys.sync] }
    suspend fun setSyncJson(json: String?) = context.dataStore.edit { if (json == null) it.remove(Keys.sync) else it[Keys.sync] = json }

    /** Bank SMS formats the user taught ("Teach this SMS"), as a PatternFile JSON (see app.khutru.capture.SmsPatternStore). */
    val smsPatternsJson: Flow<String?> = context.dataStore.data.map { it[Keys.smsPatterns] }.distinctUntilChanged()
    /** Read-modify-write in one DataStore transaction, so two quick edits never lose one. */
    suspend fun updateSmsPatternsJson(transform: (String?) -> String?) = context.dataStore.edit {
        val next = transform(it[Keys.smsPatterns])
        if (next == null) it.remove(Keys.smsPatterns) else it[Keys.smsPatterns] = next
    }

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
const val REMINDER_OFF = -1
const val DEFAULT_REMINDER = 20 * 60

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

