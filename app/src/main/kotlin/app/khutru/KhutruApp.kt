package app.khutru

import android.app.Application
import app.khutru.capture.CaptureRepository
import app.khutru.capture.SmsPatternStore
import app.khutru.data.AccountRepository
import app.khutru.data.OwedRepository
import app.khutru.data.BudgetRepository
import app.khutru.data.CategoryRepository
import app.khutru.data.GoalRepository
import app.khutru.data.LoanRepository
import app.khutru.data.SalaryRepository
import app.khutru.data.ReconcileRepository
import app.khutru.data.RuleRepository
import app.khutru.data.TagRepository
import app.khutru.data.FamilyRepository
import app.khutru.data.ReceiptRepository
import app.khutru.data.TemplateRepository
import app.khutru.data.BackupManager
import app.khutru.data.AppUpdater
import app.khutru.data.CashewImporter
import app.khutru.data.RecurringRepository
import app.khutru.data.Session
import app.khutru.data.TxnRepository
import app.khutru.data.db.KhutruDatabase
import app.khutru.settings.SettingsRepository
import app.khutru.work.DueWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.room.InvalidationTracker
import app.khutru.sync.SyncRepository
import app.khutru.data.PeopleRepository
import app.khutru.work.SyncWorker

class KhutruApp : Application() {
    private var widgetJob: kotlinx.coroutines.Job? = null
    /** Redraws the home-screen widget once a burst of writes settles. */
    fun refreshWidget() {
        widgetJob?.cancel()
        widgetJob = container.appScope.launch { kotlinx.coroutines.delay(400); app.khutru.widget.BalanceWidget.refresh(this@KhutruApp) }
    }

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        startupMark("app onCreate")
        container = AppContainer(this)
        val started = System.nanoTime()
        fun at() = "${(System.nanoTime() - started) / 1_000_000} ms after start"
        container.appScope.launch {
            perf("start: seed categories, ${at()}") { container.categories.seedDefaultsIfNeeded() }
            perf("start: ensure Me, ${at()}") { container.people.ensureMe() }
            perf("start: generate due, ${at()}") { container.recurring.generateDue() }
        }
        // Built-in SMS recognitions the user switched off (Rules → Built-in recognition) apply to every message read.
        container.appScope.launch {
            container.settings.builtinHintsOff.collect { app.khutru.core.sms.RemarkHints.disabled = it }
        }
        // The widget hides the amount when privacy mode or the app lock is on: redraw when they change.
        container.appScope.launch {
            kotlinx.coroutines.flow.combine(container.settings.display, container.settings.security) { d, s -> Triple(d.privacyMode, d.homeCurrency, s.appLock) }
                // Skip the first value: at start nothing changed, and the query would compete with the first screen.
                .distinctUntilChanged().drop(1).collect { refreshWidget() }
        }
        DueWorker.schedule(this)
        // Books the daily reminder if none is booked (KEEP); the settings screen moves it when the time changes.
        container.appScope.launch {
            app.khutru.work.ReminderWorker.schedule(this@KhutruApp, container.settings.reminderMinute.first(), replace = false)
        }
        SyncWorker.schedule(this)
        // Local edits schedule a sync shortly after; writes made by sync itself are ignored.
        container.db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(
            // Every synced table: a change to any of them (a share, a person, a goal) reaches the server soon.
            app.khutru.sync.SyncEngine.TABLES.map { it.name }.toTypedArray(),
        ) {
            override fun onInvalidated(tables: Set<String>) {
                if ("txn" in tables || "account" in tables) refreshWidget()
                if (container.sync.running) return
                container.appScope.launch { if (container.sync.state.first().signedIn) SyncWorker.soon(this@KhutruApp) }
            }
        })
    }
}

/** Manual dependency container; keeps the build free of DI frameworks. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(app)
    val db = KhutruDatabase.build(app)
    val session = Session(settings)
    val accounts = AccountRepository(db, session)
    val categories = CategoryRepository(db, session, settings)
    val txns = TxnRepository(db, session)
    val people = PeopleRepository(db, session, txns)
    val smsPatterns = SmsPatternStore(settings)
    val capture = CaptureRepository(db, settings.smsPatternsJson)
    val recurring = RecurringRepository(db, session, txns)
    val budgets = BudgetRepository(db, session, settings)
    val loans = LoanRepository(db, session, accounts, txns)
    val goals = GoalRepository(db, session)
    val owed = OwedRepository(db, session, txns)
    val backup = BackupManager(db, smsPatterns)
    val salary = SalaryRepository(db, settings, accounts, txns)
    val reconcile = ReconcileRepository(db, session, capture, txns)
    val rules = RuleRepository(db, session)
    val templates = TemplateRepository(db, session)
    val tags = TagRepository(db, session, settings)
    val cashew = CashewImporter(app, db, accounts, categories, txns, settings, session, recurring)
    val receipts = ReceiptRepository(app, db, session)
    val sync = SyncRepository(settings, session, db, receipts::fileFor)
    val family = FamilyRepository(db, sync, session)
    /** Made on first use, so start-up doesn't pay for its HTTP client. */
    val updater by lazy { AppUpdater(app) }
}
