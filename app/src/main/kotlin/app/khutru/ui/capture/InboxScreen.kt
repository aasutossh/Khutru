package app.khutru.ui.capture

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Notifications
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.capture.CaptureRepository
import app.khutru.capture.InboxEntry
import app.khutru.core.money.Currencies
import app.khutru.core.sms.Direction
import app.khutru.core.sms.HintKind
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.TxnEntity
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KPage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import app.khutru.data.db.InboxItemEntity
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** [paybacks]: money in that matches what someone owes you (see [app.khutru.data.Paybacks]). */
data class InboxRow(val entry: InboxEntry, val account: AccountEntity?, val existing: TxnEntity? = null,
                    val paybacks: List<app.khutru.data.PaybackGuess> = emptyList())

class InboxViewModel(private val c: AppContainer) : ViewModel() {
    // Entries from the last ~13 months (scans go back a year), to flag messages that are already recorded.
    private val recent = c.db.txns().observePostedSince(System.currentTimeMillis() - 400 * 86_400_000L)

    val rows: StateFlow<List<InboxRow>> = combine(c.capture.inbox, c.accounts.accounts, recent, c.owed.book, c.owed.views) { items, accs, txns, book, owed ->
        items.mapNotNull { i ->
            c.capture.decode(i)?.let { p ->
                val acc = CaptureRepository.matchAccount(p, accs)
                val existing = CaptureRepository.alreadyRecorded(p, acc?.id, txns)
                // Money into a bank or wallet account of exactly what someone owes you: offer it as their payback.
                val back = if (p.direction == Direction.CREDIT && existing == null && acc != null && acc.kind == app.khutru.data.db.AccountKind.NORMAL)
                    app.khutru.data.Paybacks.guess(p.amountMinor, acc.currency, book, owed, p.hint?.counterparty ?: p.merchant) else emptyList()
                InboxRow(InboxEntry(i, p), acc, existing, back)
            }
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val query = kotlinx.coroutines.flow.MutableStateFlow("")
    /** Search over every captured SMS (new, added, dismissed): sender, text, amount. */
    val results: StateFlow<List<Pair<InboxItemEntity, app.khutru.core.sms.ParsedTxn?>>> = combine(c.db.inbox().observeAll(), query) { all, q ->
        if (q.isBlank()) emptyList() else {
            // "50000" finds "NPR 50,000.00": numbers are compared without grouping commas, whole numbers only.
            val digits = q.replace(",", "").substringBefore('.').takeIf { it.length >= 2 && it.all(Char::isDigit) }
            val number = Regex("""\d[\d,]*(?:\.\d+)?""")
            all.filter { i ->
                i.raw.contains(q, ignoreCase = true) || i.sender.contains(q, ignoreCase = true) ||
                    (digits != null && number.findAll(i.raw).any { it.value.replace(",", "").substringBefore('.').startsWith(digits) })
            }.take(200).map { it to c.capture.decode(it) }
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restore(id: String) = viewModelScope.launch { c.db.inbox().setStatus(id, "NEW") }
    fun dismiss(id: String) = viewModelScope.launch { c.capture.dismiss(id) }

    /** [r]'s money is [g] paying you back: the payback goes into the account the message is for. */
    fun paidBack(r: InboxRow, g: app.khutru.data.PaybackGuess) = viewModelScope.launch {
        val acc = r.account ?: return@launch
        val p = r.entry.parsed
        val txn = c.owed.settle(g, acc.currency, p.amountMinor, acc.id, p.occurredAt, t("{0} paid back", g.label))
        c.capture.markPosted(r.entry.item.id, txn)
        app.khutru.ui.components.Notices.post(t("Saved"))
    }
    suspend fun backfill(context: android.content.Context, days: Int = 30) = c.capture.backfill(context, days)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { InboxViewModel(container()) } }
    }
}

private val SMS_PERMISSIONS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(onBack: () -> Unit, onReview: (String) -> Unit, onOpenTxn: (String) -> Unit = {},
                onTeach: (sender: String, body: String) -> Unit = { _, _ -> }, vm: InboxViewModel = viewModel(factory = InboxViewModel.Factory)) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val rows by vm.rows.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun granted() = SMS_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var hasPermission by remember { mutableStateOf(granted()) }
    var blocked by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    // Re-check when returning from system settings.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) hasPermission = granted() }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }

    var scanMenu by remember { mutableStateOf(false) }
    fun runBackfill(days: Int = 30) = scope.launch {
        status = t("Reading the last {0} days of SMS…", days)
        val n = vm.backfill(context, days)
        status = if (n == 0) t("No new bank messages in the last {0} days.", days)
            else tCount(n, "Found {0} bank message from the last {1} days.", "Found {0} bank messages from the last {1} days.").replace("{1}", days.toString())
    }

    // Asked right after SMS access so new bank messages can raise a "tap to review" notification.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasPermission = result.values.all { it }
        if (hasPermission) {
            runBackfill()
            if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        else {
            // No dialog shown and still denied: Android blocked it (restricted setting for sideloaded apps) or "don't ask again".
            val activity = context as? Activity
            blocked = activity != null && SMS_PERMISSIONS.none { activity.shouldShowRequestPermissionRationale(it) }
        }
    }

    // Re-checked every time the screen resumes, so coming back from Settings updates it.
    var walletAccess by remember { mutableStateOf(true) }
    var walletHidden by rememberSaveable { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        walletAccess = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        onPauseOrDispose { }
    }
    // Long-press picks messages; several payments of one day can then be added as one entry, split line by line.
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val liveIds = remember(rows) { rows.map { it.entry.item.id }.toSet() }
    val chosen = picked.filter { it in liveIds }
    val selecting = chosen.isNotEmpty() && query.isBlank()
    fun toggle(id: String) { picked = if (id in chosen) chosen - id else chosen + id }
    androidx.activity.compose.BackHandler(enabled = selecting) { picked = emptyList() }
    val d = LocalDisplay.current
    val chosenRows = remember(chosen, rows) { rows.filter { it.entry.item.id in chosen } }
    fun combine() {
        val dirs = chosenRows.map { it.entry.parsed.direction }.toSet()
        val accs = chosenRows.map { it.account?.id }.toSet()
        status = when {
            chosenRows.size < 2 -> t("Pick two or more messages to add them as one entry.")
            dirs.size > 1 -> t("Pick only payments, or only money in, to add them as one entry.")
            accs.size > 1 -> t("Pick messages from one account to add them as one entry.")
            else -> null
        }
        if (status == null) {
            // Oldest first, so the split lines read in the order the money went.
            onReview(chosenRows.sortedBy { it.entry.parsed.occurredAt }.joinToString(",") { it.entry.item.id })
            picked = emptyList()
        }
    }
    KPage(
        title = if (selecting) t("{0} selected", chosen.size) else t("SMS inbox"),
        oneLineTitle = selecting,
        onBack = onBack,
        subtitle = if (selecting) d.money(chosenRows.sumOf { it.entry.parsed.amountMinor })
            else if (query.isBlank() && rows.isNotEmpty()) tCount(rows.size, "{0} bank message to check", "{0} bank messages to check") else null,
        actions = {
            if (selecting) {
                TextButton(onClick = ::combine, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.CallMerge, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Add as one"))
                }
                IconButton(onClick = { chosen.forEach(vm::dismiss); picked = emptyList() }) { Icon(Icons.Filled.Delete, t("Dismiss")) }
                IconButton(onClick = { picked = emptyList() }) { Icon(Icons.Filled.Close, t("Cancel selection")) }
            } else if (hasPermission) Box {
                TextButton(onClick = { scanMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Scan"))
                }
                androidx.compose.material3.DropdownMenu(expanded = scanMenu, onDismissRequest = { scanMenu = false }) {
                    listOf(7 to "Last 7 days", 30 to "Last 30 days", 90 to "Last 3 months", 180 to "Last 6 months", 365 to "Last year").forEach { (n, label) ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(t(label)) }, onClick = { scanMenu = false; runBackfill(n) })
                    }
                }
            }
        },
    ) {
        item(key = "search") {
            app.khutru.ui.txn.CompactSearchField(query, { vm.query.value = it }, placeholder = t("Search SMS: bank, text, amount"),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), autoFocus = false)
        }
        if (query.isNotBlank()) {
            item(key = "count") {
                Text(tCount(results.size, "{0} message, including added and dismissed", "{0} messages, including added and dismissed"),
                    Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(results, key = { "s-" + it.first.id }) { (item, parsed) ->
                SearchResultCard(item, parsed, onOpen = {
                    when (item.status) {
                        "POSTED" -> item.txnId?.let(onOpenTxn)
                        "NEW" -> onReview(item.id)
                        else -> {}
                    }
                }, onRestore = { vm.restore(item.id) })
            }
            return@KPage
        }
        if (!hasPermission) item(key = "permission") {
            PermissionCard(blocked = blocked, onAllow = { launcher.launch(SMS_PERMISSIONS) }, onOpenSettings = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            })
        }
        if (!walletAccess && !walletHidden) item(key = "wallet") {
            WalletAccessCard(onOpen = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }, onHide = { walletHidden = true })
        }
        status?.let { item(key = "status") {
            Text(it, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        if (hasPermission && rows.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Filled.Inbox, t("All caught up"), t("New bank SMS show here."))
        }
        if (rows.size >= 2 && !selecting) item(key = "combine-hint") {
            Text(t("Tip: long-press messages to add several payments as one entry."),
                Modifier.padding(horizontal = 24.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rows, key = { it.entry.item.id }) { r ->
            val id = r.entry.item.id
            Box(Modifier.animateItem()) {
                InboxCard(r, onReview = { onReview(id) }, onDismiss = { vm.dismiss(id) }, onPaidBack = { vm.paidBack(r, it) },
                    onTeach = { onTeach(r.entry.item.sender, r.entry.item.raw) },
                    selecting = selecting, selected = id in chosen, onToggle = { toggle(id) })
            }
        }
    }
}

/** A card that asks for access (SMS, notifications): icon and title, a short why, then the buttons. */
@Composable
private fun AccessCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, content: @Composable () -> Unit) {
    KCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        content()
    }
}

@Composable
private fun PermissionCard(blocked: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    AccessCard(Icons.Filled.Sms, t("Read bank SMS")) {
        Text(t("Khutru reads bank and wallet SMS to suggest entries. Only bank transaction messages are kept, on this phone; " +
            "nothing is added until you review it."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!blocked) Button(onClick = onAllow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("Allow SMS access")) }
        else {
            Text(t("Android blocked the permission. Because Khutru is installed from an APK, allow it once:"), fontWeight = FontWeight.SemiBold)
            val steps = buildList {
                add(t("1. Tap Open app settings below."))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(t("2. Tap ⋮ (top right) → Allow restricted settings, and confirm."))
                add(t("{0}. Permissions → SMS → Allow.", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 3 else 2))
                add(t("Then come back here."))
            }
            steps.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenSettings, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Open app settings")) }
                OutlinedButton(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp)) { Text(t("Try again")) }
            }
        }
    }
}

@Composable
private fun InboxCard(r: InboxRow, onReview: () -> Unit, onDismiss: () -> Unit, onTeach: () -> Unit,
                      onPaidBack: (app.khutru.data.PaybackGuess) -> Unit = {}, selecting: Boolean = false, selected: Boolean = false, onToggle: () -> Unit = {}) {
    val d = LocalDisplay.current
    val p = r.entry.parsed
    val ccy = r.account?.currency?.let { Currencies.find(it) } ?: Currencies.NPR
    val debit = p.direction == Direction.DEBIT
    val tint = if (debit) MoneyColors.expense() else MoneyColors.income()
    // Picking: a tap toggles the card and its buttons step aside; a long-press starts picking.
    KCard(onClick = if (selecting) onToggle else null, onLongClick = onToggle, selected = selected) {
        // Who, from which account, when — and how much, big on the right.
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) IconBadge(Icons.Filled.Check, MaterialTheme.colorScheme.primary)
            else IconBadge(if (debit) Icons.Filled.NorthEast else Icons.Filled.SouthWest, tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.merchant ?: p.hint?.note ?: p.remarks ?: p.institution, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (r.account?.name ?: t("{0} (no account matched)", "${p.institution} ${p.accountHint?.let { "••$it" } ?: ""}")) +
                        " · " + d.shortDate(Instant.ofEpochMilli(p.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text((if (debit) "−" else "+") + d.money(p.amountMinor, ccy), style = MaterialTheme.typography.titleMedium,
                color = tint, fontWeight = FontWeight.SemiBold)
        }
        p.hint?.let { h -> AssistChip(onClick = onReview, label = { Text(hintLabel(h.kind, h.counterparty)) }) }
        r.existing?.let { e ->
            Text(t("Looks already recorded: \"{0}\" on {1}", e.title.ifBlank { t("entry") },
                d.shortDate(Instant.ofEpochMilli(e.date).atZone(ZoneId.systemDefault()).toLocalDate())),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
        }
        // The SMS itself, quiet, for checking.
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
            Text(r.entry.item.raw, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        // Read by the general guess or an unconfirmed format: offer to teach it (bank SMS only; ordinary numbers cannot be taught).
        if (selecting) return@KCard
        if ((p.patternId == null || p.confidence < 0.9) && r.entry.item.source == app.khutru.data.db.TxnSource.SMS &&
            !app.khutru.core.sms.SmsParser.isPhoneNumber(r.entry.item.sender)) {
            TextButton(onClick = onTeach, modifier = Modifier.heightIn(min = 48.dp)) { Text(t("Read wrong? Teach this SMS")) }
        }
        // Exactly what someone owes you: one tap records their payback into this account.
        if (r.paybacks.isNotEmpty()) {
            Text(t("Matches what is owed to you. Paid back?"), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
            r.paybacks.forEach { g ->
                FilledTonalButton(onClick = { onPaidBack(g) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(t("Paid back by {0}", g.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.existing != null) {
                OutlinedButton(onClick = onReview, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Add anyway")) }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Dismiss")) }
            } else {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Dismiss")) }
                Button(onClick = onReview, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Add")) }
            }
        }
    }
}

private fun hintLabel(k: HintKind, counterparty: String?): String = when (k) {
    HintKind.ATM_WITHDRAWAL -> t("ATM cash withdrawal")
    HintKind.WALLET_LOAD -> t("Sent to {0}", counterparty ?: t("wallet"))
    HintKind.CARD_PAYMENT -> t("Credit card bill payment")
    HintKind.LOAN_INSTALLMENT -> t("Loan EMI")
    HintKind.LOAN_INTEREST -> t("Loan interest")
    HintKind.BANK_TRANSFER -> t("Bank transfer") + (counterparty?.let { " · $it" } ?: "")
    HintKind.QR_PAYMENT -> t("QR payment")
    HintKind.PAYMENT -> t("Payment")
}

@Composable
private fun SearchResultCard(item: InboxItemEntity, p: app.khutru.core.sms.ParsedTxn?, onOpen: () -> Unit, onRestore: () -> Unit) {
    val d = LocalDisplay.current
    KCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.sender, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(d.shortDate(Instant.ofEpochMilli(item.receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(item.raw, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (label, color) = when (item.status) {
                "POSTED" -> t("Added") to MaterialTheme.colorScheme.primary
                "DISMISSED" -> t("Dismissed") to MaterialTheme.colorScheme.onSurfaceVariant
                "DUPLICATE" -> t("Duplicate") to MaterialTheme.colorScheme.onSurfaceVariant
                else -> t("Waiting") to MaterialTheme.colorScheme.tertiary
            }
            Text(label, Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelLarge)
            p?.balanceMinor?.let { Text(t("Bal {0}", d.money(it, compact = true)), style = MaterialTheme.typography.labelMedium) }
            if (item.status == "DISMISSED" || item.status == "DUPLICATE") TextButton(onClick = onRestore) { Text(t("Back to inbox")) }
        }
    }
}

@Composable
private fun WalletAccessCard(onOpen: () -> Unit, onHide: () -> Unit) {
    AccessCard(Icons.Filled.Notifications, t("eSewa and Khalti payments")) {
        Text(t("Wallet apps often send no SMS. With notification access, Khutru reads payment notifications from " +
            "eSewa and Khalti (IME Pay included) only. Other apps' notifications are ignored."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(t("If Android says the setting is restricted: App info → ⋮ → Allow restricted settings, then try again."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onOpen, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Allow notification access")) }
            TextButton(onClick = onHide, modifier = Modifier.heightIn(min = 48.dp)) { Text(t("Not now")) }
        }
    }
}
