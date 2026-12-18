package app.khutru.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.imePadding
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.khutru.ui.accounts.AccountDetailScreen
import app.khutru.ui.accounts.EditAccountScreen
import app.khutru.ui.budgets.BudgetsScreen
import app.khutru.ui.budgets.EditBudgetScreen
import app.khutru.ui.capture.InboxScreen
import app.khutru.ui.home.HomeScreen
import app.khutru.ui.loans.EditLoanScreen
import app.khutru.ui.loans.LoanDetailScreen
import app.khutru.ui.loans.LoansScreen
import app.khutru.ui.recurring.EditRecurringScreen
import app.khutru.ui.recurring.RecurringListScreen
import app.khutru.ui.more.MoreScreen
import app.khutru.ui.reports.ReportsScreen
import app.khutru.ui.settings.AppearanceScreen
import app.khutru.ui.settings.BackupScreen
import app.khutru.ui.settings.CashewImportScreen
import app.khutru.ui.settings.CategoriesScreen
import app.khutru.ui.settings.SecurityScreen
import app.khutru.ui.settings.SalaryScreen
import app.khutru.ui.settings.SyncScreen
import app.khutru.ui.settings.PeopleScreen
import app.khutru.ui.reports.ForecastScreen
import app.khutru.ui.txn.ActivityScreen
import app.khutru.ui.txn.EditTxnScreen

/** Route strings. Optional args use query parameters. */
object Routes {
    const val HOME = "home"
    const val ACTIVITY = "activity"
    const val REPORTS = "reports"
    const val MORE = "more"
    const val EDIT_TXN = "txn/edit?id={id}&accountId={accountId}&inboxId={inboxId}&payTo={payTo}&amount={amount}&loanId={loanId}&recurringId={recurringId}&occurrence={occurrence}&type={type}&scan={scan}"
    /** Launcher shortcuts and the Quick Settings tile: a new expense, income or transfer, or a receipt scan first. */
    const val ADD_EXPENSE = "txn/edit?type=EXPENSE"
    const val ADD_INCOME = "txn/edit?type=INCOME"
    const val ADD_TRANSFER = "txn/edit?type=TRANSFER"
    const val SCAN_RECEIPT = "txn/edit?scan=1"
    const val INBOX = "inbox"
    /** More → Bank SMS: taught and built-in message formats. */
    const val BANK_SMS = "sms/formats"
    const val TEACH_SMS = "sms/teach?sender={sender}&body={body}"
    /** Teach a pasted message: asks for the text and the sender first. */
    const val TEACH_SMS_PASTE = "sms/teach"
    fun teachSms(sender: String, body: String) = "sms/teach?sender=" + android.net.Uri.encode(sender) + "&body=" + android.net.Uri.encode(body)
    const val RECURRING = "recurring"
    const val BUDGETS = "budgets"
    const val LOANS = "loans"
    const val EDIT_LOAN = "loan/edit?id={id}"
    const val LOAN = "loan/{id}"
    fun editLoan(id: String?) = "loan/edit" + (id?.let { "?id=$it" } ?: "")
    fun loan(id: String) = "loan/$id"
    const val GOALS = "goals"
    const val EDIT_GOAL = "goal/edit?id={id}"
    const val GOAL = "goal/{id}"
    fun editGoal(id: String?) = "goal/edit" + (id?.let { "?id=$it" } ?: "")
    fun goal(id: String) = "goal/$id"
    const val OWED = "owed"
    const val OWED_PERSON = "owed/{key}?ccy={ccy}"
    fun owedPerson(key: String, currency: String) = "owed/${android.net.Uri.encode(key)}?ccy=$currency"
    const val EDIT_BUDGET = "budget/edit?id={id}"
    fun editBudget(id: String?) = "budget/edit" + (id?.let { "?id=$it" } ?: "")
    const val BUDGET = "budget/view/{id}"
    fun budget(id: String) = "budget/view/$id"
    const val EDIT_RECURRING = "recurring/edit?id={id}"
    fun editRecurring(id: String?) = "recurring/edit" + (id?.let { "?id=$it" } ?: "")
    const val EDIT_ACCOUNT = "account/edit?id={id}"
    const val ACCOUNT = "account/{id}"
    const val RECONCILE = "account/{id}/reconcile"
    fun reconcile(id: String) = "account/$id/reconcile"
    const val APPEARANCE = "settings/appearance"
    const val BACKUP = "settings/backup"
    const val CASHEW = "settings/cashew"
    const val UPDATES = "settings/updates"
    const val CATEGORIES = "settings/categories"
    const val SECURITY = "settings/security"
    const val ADD_STEPS = "settings/add-steps"
    const val NOTIFICATIONS = "settings/notifications"
    const val FORECAST = "forecast"
    const val SALARY = "salary"
    /** Salary screen; open = "record" or "bonus" opens that dialog straight away (from the entry editor's Income tab). */
    const val SALARY_PATTERN = "salary?open={open}"
    fun salary(open: String) = "salary?open=$open"
    const val SYNC = "settings/sync"
    const val PEOPLE = "settings/people"
    const val RULES = "rules"
    const val EDIT_RULE = "rule/edit?id={id}&contains={contains}"
    fun editRule(id: String?, contains: String? = null) = "rule/edit?" + listOfNotNull(id?.let { "id=$it" },
        contains?.let { "contains=" + android.net.Uri.encode(it) }).joinToString("&")
    const val QUICK = "quick-entries"
    const val TAGS = "tags"
    const val YEAR = "year-review"
    const val FAMILY = "family"
    const val JOIN = "family/join"
    const val FEATURES = "features"
    const val SETTINGS = "settings"
    const val FOCUS = "report/{kind}/{id}"
    fun focus(kind: String, id: String) = "report/$kind/$id"
    const val TAG = "tag/{id}"
    fun tag(id: String) = "tag/$id"
    /** The entries behind a report figure; [from]/[to] epoch ms inclusive. [exact] = the category alone, without its subcategories. */
    /** [f]: more filters already on (ActivityFilter.encode), e.g. carried from Reports. */
    const val ENTRIES = "entries?title={title}&from={from}&to={to}&type={type}&cat={cat}&person={person}&account={account}&exact={exact}&f={f}"
    fun entries(title: String, from: Long? = null, to: Long? = null, type: String? = null, cat: String? = null, person: String? = null,
                account: String? = null, exact: Boolean = false) =
        "entries?" + listOfNotNull("title=" + android.net.Uri.encode(title), from?.let { "from=$it" }, to?.let { "to=$it" },
            type?.let { "type=$it" }, cat?.let { "cat=" + android.net.Uri.encode(it) }, person?.let { "person=" + android.net.Uri.encode(it) },
            account?.let { "account=" + android.net.Uri.encode(it) }, if (exact) "exact=1" else null).joinToString("&")

    /** [payTo] opens a transfer into that account (e.g. paying a card bill), prefilled with [amount] in minor units. */
    fun editTxn(id: String? = null, accountId: String? = null, inboxId: String? = null, payTo: String? = null, amount: Long? = null, loanId: String? = null,
                recurringId: String? = null, occurrence: java.time.LocalDate? = null) =
        "txn/edit?" + listOfNotNull(id?.let { "id=$it" }, accountId?.let { "accountId=$it" }, inboxId?.let { "inboxId=$it" },
            payTo?.let { "payTo=$it" }, amount?.let { "amount=$it" }, loanId?.let { "loanId=$it" },
            recurringId?.let { "recurringId=$it" }, occurrence?.let { "occurrence=${it.toEpochDay()}" }).joinToString("&")
    fun editAccount(id: String? = null) = "account/edit" + (id?.let { "?id=$it" } ?: "")
    fun account(id: String) = "account/$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", Icons.Filled.Home),
    Tab(Routes.ACTIVITY, "Activity", Icons.AutoMirrored.Filled.ReceiptLong),
    Tab(Routes.REPORTS, "Reports", Icons.Filled.Insights),
    Tab(Routes.MORE, "More", Icons.Filled.MoreHoriz),
)

@Composable
fun KhutruNav(
    onTogglePrivacy: () -> Unit,
    openRoute: String? = null,
    onRouteOpened: () -> Unit = {},
    nav: NavHostController = rememberNavController(),
) {
    // Debug builds accept any route, so screens can be opened directly when testing; release keeps the short list.
    fun opens(r: String) = r in setOf(Routes.INBOX, Routes.RECURRING, Routes.editTxn(), Routes.CASHEW, Routes.ADD_EXPENSE, Routes.ADD_INCOME,
        Routes.ADD_TRANSFER, Routes.SCAN_RECEIPT, Routes.JOIN, Routes.SYNC, Routes.UPDATES) || app.khutru.BuildConfig.TEST_TOOLS
    // Opened straight onto a page (a setup choice, a join link, a notification): Home stays blank under it and the page
    // appears without a slide, so Home never flashes first. Home draws again once the page is fully in front.
    var holdHome by remember { mutableStateOf(openRoute != null && tabs.none { it.route == openRoute } && opens(openRoute)) }
    // Wait for the page itself to be on screen, alone: before the first navigation the list can be empty of Home too.
    val heldFor = remember { openRoute }
    if (holdHome) androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.withTimeoutOrNull(3_000) {
            nav.visibleEntries.first { es -> es.any { it.destination.route == heldFor } && es.none { it.destination.route == Routes.HOME } }
        }
        holdHome = false
    }
    // Deep link from a notification. Only known top-level routes are accepted.
    androidx.compose.runtime.LaunchedEffect(openRoute) {
        if (openRoute != null) {
            if (opens(openRoute)) {
                val ok = runCatching { if (tabs.any { it.route == openRoute }) nav.switchTab(openRoute) else nav.navigate(openRoute) { launchSingleTop = true } }
                if (ok.isFailure) holdHome = false
            }
            else if (openRoute == Routes.HOME) nav.popBackStack(Routes.HOME, inclusive = false)
            onRouteOpened()
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val onTab = tabs.any { it.route == route }

    // The bottom bar and the Add button float over the screens and slide away on detail screens. Tab screens always
    // keep room for the bar, so nothing under it changes size (or jumps) when it hides or comes back.
    Scaffold { inner ->
        // No top padding: each tab screen's TopAppBar already makes room for the status bar.
        val tabPadding = PaddingValues(bottom = inner.calculateBottomPadding() + NavBarHeight)
        // Tapping anywhere that is not a field or button drops focus, which also hides the keyboard.
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { focusManager.clearFocus() }) }) {
        // Account pickers offer "+ Account": the Add account page, then back to where it was tapped.
        androidx.compose.runtime.CompositionLocalProvider(app.khutru.ui.txn.LocalAddAccount provides { nav.navigate(Routes.editAccount()) }) {
        NavHost(
            nav, startDestination = Routes.HOME,
            // The entry editor fades in quickly instead of sliding: + should feel instant, with the questions on top.
            enterTransition = {
                if (holdHome) androidx.compose.animation.EnterTransition.None
                else if (initialState.isTab() && targetState.isTab()) fadeIn(tween(180))
                else if (targetState.destination.route == Routes.EDIT_TXN) fadeIn(tween(120))
                else slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 6 } + fadeIn(tween(220))
            },
            exitTransition = {
                if (holdHome) androidx.compose.animation.ExitTransition.None
                else if (initialState.isTab() && targetState.isTab()) fadeOut(tween(120))
                else if (targetState.destination.route == Routes.EDIT_TXN) fadeOut(tween(120))
                else slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 10 } + fadeOut(tween(200))
            },
            popEnterTransition = {
                if (initialState.isTab() && targetState.isTab()) fadeIn(tween(180))
                else slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 10 } + fadeIn(tween(220))
            },
            popExitTransition = {
                if (initialState.isTab() && targetState.isTab()) fadeOut(tween(120))
                else slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 6 } + fadeOut(tween(180))
            },
        ) {
            composable(Routes.HOME) {
                if (!holdHome) HomeScreen(
                    onAddAccount = { nav.navigate(Routes.editAccount()) },
                    onOpenAccount = { nav.navigate(Routes.account(it)) },
                    onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) },
                    onSeeAllActivity = { nav.switchTab(Routes.ACTIVITY) },
                    onTogglePrivacy = onTogglePrivacy,
                    contentPadding = tabPadding,
                    onOpenInbox = { nav.navigate(Routes.INBOX) },
                    onOpenBudgets = { nav.navigate(Routes.BUDGETS) },
                    onOpenSalary = { nav.navigate(Routes.SALARY) },
                    onOpenBudget = { nav.navigate(Routes.budget(it)) },
                    onOpenFocus = { k, id -> nav.navigate(Routes.focus(k, id)) },
                    onOpenReports = { nav.switchTab(Routes.REPORTS) },
                    onAddEntry = { nav.navigate(Routes.editTxn()) },
                    onOpenTag = { nav.navigate(Routes.tag(it)) },
                    onOpenBills = { nav.navigate(Routes.RECURRING) },
                    onOpenSync = { nav.navigate(Routes.SYNC) },
                    onOpenUpdates = { nav.navigate(Routes.UPDATES) },
                    onOpenEntries = { nav.navigate(it) },
                    onOpenGoals = { nav.navigate(Routes.GOALS) },
                    onOpenGoal = { nav.navigate(Routes.goal(it)) },
                )
            }
            composable(Routes.ACTIVITY) { ActivityScreen(onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) }, contentPadding = tabPadding) }
            composable(Routes.REPORTS) { ReportsScreen(contentPadding = tabPadding, onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) }, onOpenTag = { nav.navigate(Routes.tag(it)) }, onOpenYear = { nav.navigate(Routes.YEAR) },
                onOpenFocus = { k, id -> nav.navigate(Routes.focus(k, id)) }, onOpenEntries = { nav.navigate(it) }) }
            composable(Routes.ENTRIES, arguments = listOf("title", "from", "to", "type", "cat", "person", "account", "exact", "f").map { name ->
                navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }
            }) {
                app.khutru.ui.reports.EntriesScreen(onBack = { nav.popBackStack() }, onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) })
            }
            composable(Routes.MORE) { MoreScreen(onNavigate = { nav.navigate(it) }, contentPadding = tabPadding) }
            composable(
                Routes.EDIT_TXN,
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("accountId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("inboxId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("payTo") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("amount") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("loanId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("recurringId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("occurrence") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("type") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("scan") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { EditTxnScreen(onDone = { nav.popBackStack() },
                onEditSteps = { nav.navigate(Routes.ADD_STEPS) }) }
            composable(Routes.ADD_STEPS) { app.khutru.ui.settings.AddStepsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.NOTIFICATIONS) { app.khutru.ui.settings.NotificationsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.EDIT_ACCOUNT, arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                EditAccountScreen(onDone = { nav.popBackStack() })
            }
            composable(Routes.ACCOUNT, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                AccountDetailScreen(
                    onBack = { nav.popBackStack() },
                    onEdit = { nav.navigate(Routes.editAccount(it)) },
                    onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) },
                    onPayBill = { card, amount -> nav.navigate(Routes.editTxn(payTo = card, amount = amount)) },
                    onReconcile = { nav.navigate(Routes.reconcile(it)) },
                    onOpenEntries = { nav.navigate(it) },
                )
            }
            composable(Routes.RECONCILE, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                app.khutru.ui.accounts.ReconcileScreen(onBack = { nav.popBackStack() }, onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) },
                    onOpenInbox = { nav.navigate(Routes.INBOX) })
            }
            composable(Routes.INBOX) {
                InboxScreen(onBack = { nav.popBackStack() }, onReview = { nav.navigate(Routes.editTxn(inboxId = it)) },
                    onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) }, onTeach = { s, b -> nav.navigate(Routes.teachSms(s, b)) })
            }
            composable(Routes.BANK_SMS) {
                app.khutru.ui.capture.BankSmsScreen(onBack = { nav.popBackStack() }, onTeach = { s, b -> nav.navigate(Routes.teachSms(s, b)) },
                    onPaste = { nav.navigate(Routes.TEACH_SMS_PASTE) })
            }
            composable(Routes.TEACH_SMS, arguments = listOf(
                navArgument("sender") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("body") { type = NavType.StringType; nullable = true; defaultValue = null },
            )) {
                app.khutru.ui.capture.TeachSmsScreen(onBack = { nav.popBackStack() },
                    onTeachAnother = { s, b -> nav.navigate(Routes.teachSms(s, b)) { popUpTo(Routes.TEACH_SMS) { inclusive = true } } })
            }
            composable(Routes.LOANS) {
                LoansScreen(onBack = { nav.popBackStack() }, onNew = { nav.navigate(Routes.editLoan(null)) }, onOpen = { nav.navigate(Routes.loan(it)) })
            }
            composable(Routes.EDIT_LOAN, arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                EditLoanScreen(onDone = { nav.popBackStack() })
            }
            composable(Routes.LOAN, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                LoanDetailScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editLoan(it)) }, onPay = { nav.navigate(Routes.editTxn(loanId = it)) })
            }
            composable(Routes.GOALS) {
                app.khutru.ui.goals.GoalsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.goal(it)) },
                    onNew = { nav.navigate(Routes.editGoal(null)) })
            }
            composable(Routes.EDIT_GOAL, arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                app.khutru.ui.goals.EditGoalScreen(onDone = { nav.popBackStack() })
            }
            composable(Routes.GOAL, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                app.khutru.ui.goals.GoalDetailScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editGoal(it)) },
                    onOpenAccount = { nav.navigate(Routes.account(it)) })
            }
            composable(Routes.OWED) {
                app.khutru.ui.owed.OwedScreen(onBack = { nav.popBackStack() }, onOpen = { k, ccy -> nav.navigate(Routes.owedPerson(k, ccy)) })
            }
            composable(Routes.OWED_PERSON, arguments = listOf(navArgument("key") { type = NavType.StringType },
                navArgument("ccy") { type = NavType.StringType; defaultValue = "NPR" })) {
                app.khutru.ui.owed.OwedDetailScreen(onBack = { nav.popBackStack() }, onOpenEntry = { nav.navigate(Routes.editTxn(it)) })
            }
            composable(Routes.BUDGETS) {
                BudgetsScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editBudget(it)) }, onOpen = { nav.navigate(Routes.budget(it)) })
            }
            composable(Routes.BUDGET, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                app.khutru.ui.budgets.BudgetDetailScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editBudget(it)) },
                    onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) })
            }
            composable(Routes.EDIT_BUDGET, arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                EditBudgetScreen(onDone = { nav.popBackStack() })
            }
            composable(Routes.RECURRING) {
                RecurringListScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editRecurring(it)) },
                    onPay = { r, d -> nav.navigate(Routes.editTxn(recurringId = r, occurrence = d)) },
                    onOpenEntry = { nav.navigate(Routes.editTxn(id = it)) })
            }
            composable(Routes.EDIT_RECURRING, arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                EditRecurringScreen(onDone = { nav.popBackStack() },
                    onPay = { r, d -> nav.navigate(Routes.editTxn(recurringId = r, occurrence = d)) },
                    onOpenEntry = { nav.navigate(Routes.editTxn(id = it)) })
            }
            composable(Routes.APPEARANCE) { AppearanceScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.YEAR) {
                app.khutru.ui.reports.YearReviewScreen(onBack = { nav.popBackStack() }, onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) },
                    onOpenTag = { nav.navigate(Routes.tag(it)) }, onOpenEntries = { nav.navigate(it) })
            }
            composable(Routes.TAGS) { app.khutru.ui.tags.TagsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.tag(it)) }) }
            composable(Routes.TAG) { app.khutru.ui.tags.TagDetailScreen(onBack = { nav.popBackStack() }, onOpenTxn = { nav.navigate(Routes.editTxn(id = it)) }) }
            composable(Routes.QUICK) { app.khutru.ui.rules.QuickEntriesScreen(onBack = { nav.popBackStack() }, onUse = { nav.navigate(Routes.editTxn()) }) }
            composable(Routes.RULES) { app.khutru.ui.rules.RulesScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.editRule(it)) }) }
            composable(Routes.EDIT_RULE, arguments = listOf(
                navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("contains") { type = NavType.StringType; nullable = true; defaultValue = null },
            )) { app.khutru.ui.rules.EditRuleScreen(onDone = { nav.popBackStack() }) }
            composable(Routes.BACKUP) { BackupScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.PEOPLE) { PeopleScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SYNC) { SyncScreen(onBack = { nav.popBackStack() }, onFamily = { nav.navigate(Routes.FAMILY) }, onJoin = { nav.navigate(Routes.JOIN) }) }
            composable(Routes.FOCUS) {
                app.khutru.ui.reports.FocusReportScreen(onBack = { nav.popBackStack() }, onOpenCategory = { nav.navigate(Routes.focus("category", it)) },
                    onOpenEntries = { nav.navigate(it) })
            }
            composable(Routes.SETTINGS) { app.khutru.ui.more.SettingsScreen(onBack = { nav.popBackStack() }, onNavigate = { nav.navigate(it) }) }
            composable(Routes.FEATURES) { app.khutru.ui.settings.FeaturesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.FAMILY) { app.khutru.ui.settings.FamilyScreen(onBack = { nav.popBackStack() }, onSync = { nav.navigate(Routes.SYNC) }, onJoin = { nav.navigate(Routes.JOIN) }) }
            composable(Routes.JOIN) {
                app.khutru.ui.settings.JoinFamilyScreen(onBack = { nav.popBackStack() }, onJoined = {
                    nav.navigate(Routes.FAMILY) { popUpTo(Routes.JOIN) { inclusive = true }; launchSingleTop = true }
                })
            }
            composable(Routes.SALARY_PATTERN, arguments = listOf(navArgument("open") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                SalaryScreen(onBack = { nav.popBackStack() }, open = e.arguments?.getString("open"))
            }
            composable(Routes.FORECAST) { ForecastScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SECURITY) { SecurityScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.CATEGORIES) { CategoriesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.CASHEW) { CashewImportScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.UPDATES) { app.khutru.ui.settings.UpdatesScreen(onBack = { nav.popBackStack() }) }
        }
        }
        AnimatedVisibility(
            visible = onTab && !holdHome, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it },
            exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it },
        ) {
            Surface(color = NavigationBarDefaults.containerColor, tonalElevation = NavigationBarDefaults.Elevation) {
                Column {
                    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp, windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.height(NavBarHeight)) {
                        tabs.forEach { t ->
                            NavigationBarItem(
                                selected = route == t.route,
                                onClick = { nav.switchTab(t.route) },
                                icon = { Icon(t.icon, null) }, label = { Text(app.khutru.ui.i18n.t(t.label)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(inner.calculateBottomPadding()))
                }
            }
        }
        // "Saved", "Deleted · Undo" and other short notices, above the bar on tabs and at the bottom elsewhere.
        val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
        val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
        val appScope = remember { (appContext as app.khutru.KhutruApp).container.appScope }
        LaunchedEffect(Unit) {
            app.khutru.ui.components.Notices.events.collect { n ->
                snackbar.currentSnackbarData?.dismiss()
                launch {
                    val r = snackbar.showSnackbar(n.text, n.actionLabel, withDismissAction = false,
                        duration = androidx.compose.material3.SnackbarDuration.Short)
                    if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) n.action?.let { a -> appScope.launch { a() } }
                }
            }
        }
        androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding()
            .padding(bottom = inner.calculateBottomPadding() + (if (onTab) NavBarHeight + 80.dp else 8.dp), start = 8.dp, end = 8.dp))
        AnimatedVisibility(
            visible = !holdHome && (route == Routes.HOME || route == Routes.ACTIVITY),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = inner.calculateBottomPadding() + NavBarHeight + 4.dp),
            // Scale only: fading a button with a shadow draws the shadow wrongly while it fades.
            enter = scaleIn(tween(200)), exit = scaleOut(tween(150)),
        ) {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.editTxn()) },
                // One steady shadow: it does not grow or shift when pressed.
                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(4.dp, 4.dp, 4.dp, 4.dp),
                // The padding sits inside the animation's layer, so the shadow has room there: with the layer the
                // button's own size, the shadow was clipped to hard edges and jumped when pressed.
                // Its text is not read out reliably on its own, so name it for TalkBack.
                modifier = Modifier.padding(12.dp).semantics { contentDescription = app.khutru.ui.i18n.t("Add entry") },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text(app.khutru.ui.i18n.t("Add")) },
            )
        }
        }
    }
}

private val NavBarHeight = 80.dp

/**
 * Goes to a bottom-bar tab the way the bar does: each tab keeps its own history, and the tab opens on top of Home's
 * start, never on top of another tab. Opening a tab with a plain navigate() (e.g. from a Home widget) would put it
 * inside Home's history, and tapping Home would then bring that tab back instead of Home.
 */
fun androidx.navigation.NavController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true; restoreState = true
}
private fun NavBackStackEntry.isTab() = tabs.any { it.route == destination.route }
