package app.khutru

import android.app.Application
import app.khutru.capture.CaptureRepository
import app.khutru.data.AccountRepository
import app.khutru.data.BudgetRepository
import app.khutru.data.CategoryRepository
import app.khutru.data.LoanRepository
import app.khutru.data.SalaryRepository
import app.khutru.data.BackupManager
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
import kotlinx.coroutines.launch

class KhutruApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch {
            container.categories.seedDefaultsIfNeeded()
            container.recurring.generateDue()
        }
        DueWorker.schedule(this)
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
    val capture = CaptureRepository(db)
    val recurring = RecurringRepository(db, session, txns)
    val budgets = BudgetRepository(db, session, settings)
    val loans = LoanRepository(db, session, accounts, txns)
    val backup = BackupManager(db)
    val salary = SalaryRepository(db, settings, accounts, txns)
    val cashew = CashewImporter(app, db, accounts, categories, txns, settings, session)
}
