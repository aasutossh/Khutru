package app.khutru.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.khutru.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A newer Khutru on the project's GitHub releases. */
data class AppRelease(val version: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val done: Long) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    data class Failed(val message: String, val release: AppRelease?) : UpdateState
}

/**
 * Updates from the project's GitHub releases: the latest release's .apk, if its version is newer than this one.
 * Android installs it only when it carries this app's own signature, so a file signed by anyone else is refused.
 * The release notes may hold "sha256: <hex>", checked against the download before install.
 */
class AppUpdater(private val context: Context) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    private val prefs by lazy { context.getSharedPreferences("updates", Context.MODE_PRIVATE) }

    /** Updates only for release builds that name a repo: debug builds are signed differently and can't take them. */
    val enabled: Boolean get() = !BuildConfig.TEST_TOOLS && BuildConfig.UPDATE_REPO.isNotBlank()

    /** Checks at most every [everyMs] (unless forced); quiet on failure unless forced. */
    suspend fun check(force: Boolean = false, everyMs: Long = 6 * 3_600_000L) {
        if (!enabled) return
        val s = _state.value
        if (s is UpdateState.Downloading || s is UpdateState.Installing || s is UpdateState.Checking) return
        val now = System.currentTimeMillis()
        val last = withContext(Dispatchers.IO) { prefs.getLong("checked_at", 0) }
        if (!force && now - last < everyMs) {
            // Still offer what the last check found.
            latestSaved()?.let { if (isNewer(it.version, BuildConfig.VERSION_NAME)) _state.value = UpdateState.Available(it) }
            return
        }
        if (force) _state.value = UpdateState.Checking
        val r = runCatching { fetchLatest() }
        r.onSuccess { rel ->
            prefs.edit().putLong("checked_at", now).apply()
            save(rel)
            _state.value = if (rel != null && isNewer(rel.version, BuildConfig.VERSION_NAME)) UpdateState.Available(rel)
                else if (force) UpdateState.UpToDate else UpdateState.Idle
        }.onFailure { if (force) _state.value = UpdateState.Failed("Couldn't check for updates. Check the internet and try again.", null) }
    }

    private suspend fun fetchLatest(): AppRelease? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            parseRelease(resp.body.string())
        }
    }

    /** Downloads the release and hands it to Android's installer. */
    suspend fun install(rel: AppRelease) {
        val s = _state.value
        if (s is UpdateState.Downloading || s is UpdateState.Installing) return
        _state.value = UpdateState.Downloading(rel, 0)
        val file = runCatching { download(rel) }.getOrElse {
            _state.value = UpdateState.Failed(it.message?.takeIf { m -> m.startsWith("The download") } ?: "The download stopped. Try again.", rel)
            return
        }
        _state.value = UpdateState.Installing(rel)
        runCatching { withContext(Dispatchers.IO) { startInstall(file) } }.onFailure {
            _state.value = UpdateState.Failed("Couldn't start the install. Try again.", rel)
        }
    }

    private suspend fun download(rel: AppRelease): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "khutru-${rel.version}.apk")
        val md = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { resp ->
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            resp.body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (done - shown > 128 * 1024) { shown = done; _state.value = UpdateState.Downloading(rel, done) }
                    }
                }
            }
        }
        if (rel.size > 0 && out.length() != rel.size) { out.delete(); error("The download was incomplete. Try again.") }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (rel.sha256 != null && !hex.equals(rel.sha256, ignoreCase = true)) { out.delete(); error("The download doesn't match the release. Try again later.") }
        out
    }

    private fun startInstall(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            // Skips Android's confirm screen where it allows (Khutru installed the app it updates); asks otherwise.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input -> session.openWrite("khutru.apk", 0, file.length()).use { out -> input.copyTo(out); session.fsync(out) } }
            val intent = Intent(context, UpdateStatusReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    internal fun installFinished(status: Int, message: String?) {
        val rel = (_state.value as? UpdateState.Installing)?.release
        if (status == PackageInstaller.STATUS_SUCCESS) return // Android stops this app to replace it; UpdatedReceiver says so
        _state.value = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) rel?.let { UpdateState.Available(it) } ?: UpdateState.Idle
            else UpdateState.Failed(
                if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
                    "This update is signed differently from the Khutru on this phone, so Android refused it."
                else "Android couldn't install the update${message?.let { ": $it" } ?: "."}", rel)
    }

    private fun save(rel: AppRelease?) {
        prefs.edit().apply {
            if (rel == null) remove("rel_version")
            else putString("rel_version", rel.version).putString("rel_notes", rel.notes).putString("rel_url", rel.apkUrl)
                .putLong("rel_size", rel.size).putString("rel_sha", rel.sha256)
        }.apply()
    }

    private fun latestSaved(): AppRelease? {
        val v = prefs.getString("rel_version", null) ?: return null
        return AppRelease(v, prefs.getString("rel_notes", "").orEmpty(), prefs.getString("rel_url", null) ?: return null,
            prefs.getLong("rel_size", 0), prefs.getString("rel_sha", null))
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val shaLine = Regex("""sha256:\s*([0-9a-fA-F]{64})""")

        /** The release's version and its .apk; null when it is a draft, a pre-release, or has no .apk. */
        fun parseRelease(body: String): AppRelease? {
            val o = json.parseToJsonElement(body).jsonObject
            if (o["draft"]?.jsonPrimitive?.content == "true" || o["prerelease"]?.jsonPrimitive?.content == "true") return null
            val tag = o["tag_name"]?.jsonPrimitive?.content ?: return null
            val version = tag.trim().removePrefix("v").removePrefix("V")
            if (parseVersion(version) == null) return null
            val notes = o["body"]?.jsonPrimitive?.content.orEmpty()
            val apk = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true } ?: return null
            val url = apk["browser_download_url"]?.jsonPrimitive?.content ?: return null
            if (!url.startsWith("https://github.com/") && !url.startsWith("https://objects.githubusercontent.com/")) return null
            return AppRelease(version, notes.replace(shaLine, "").trim(), url, apk["size"]?.jsonPrimitive?.longOrNull ?: 0,
                shaLine.find(notes)?.groupValues?.get(1)?.lowercase())
        }

        fun parseVersion(v: String): List<Int>? = v.trim().split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() }

        /** True when [candidate] is a higher version than [current] ("0.3.22" > "0.3.21", "0.4" > "0.3.99"). */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = parseVersion(candidate) ?: return false
            val b = parseVersion(current.substringBefore('-')) ?: return true
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

/**
 * After an update Android leaves the person on the launcher with Khutru closed: a notification says it worked and
 * opens the app. Release builds only (debug installs from a computer would show it on every run).
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || BuildConfig.TEST_TOOLS) return
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context,
                android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val pending = goAsync()
        val khutru = context.applicationContext as app.khutru.KhutruApp
        khutru.container.appScope.launch {
            try {
                // The app's language is set by the first screen; this runs before any, so read it here.
                app.khutru.ui.i18n.Lang.nepali = khutru.container.settings.display.first().nepaliLanguage
                val t = app.khutru.ui.i18n.t("Khutru is updated to {0}", BuildConfig.VERSION_NAME)
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                nm.createNotificationChannel(android.app.NotificationChannel("updates", app.khutru.ui.i18n.t("App updates"),
                    android.app.NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(context, 7301, context.packageManager.getLaunchIntentForPackage(context.packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val n = androidx.core.app.NotificationCompat.Builder(context, "updates")
                    .setSmallIcon(app.khutru.R.drawable.ic_stat_khutru)
                    .setContentTitle(t)
                    .setContentText(app.khutru.ui.i18n.t("Tap to open Khutru. Your entries are as you left them."))
                    .setContentIntent(open).setAutoCancel(true).build()
                try { androidx.core.app.NotificationManagerCompat.from(context).notify(7301, n) } catch (_: SecurityException) { }
            } finally { pending.finish() }
        }
    }
}

/** Android's answer to an update install: asks the user when it must, else reports back to the updater. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val app = context.applicationContext as? app.khutru.KhutruApp ?: return
        app.container.updater.installFinished(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
