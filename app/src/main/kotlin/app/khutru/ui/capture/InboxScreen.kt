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
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import app.khutru.data.db.InboxItemEntity
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

data class InboxRow(val entry: InboxEntry, val account: AccountEntity?, val existing: TxnEntity? = null)

class InboxViewModel(private val c: AppContainer) : ViewModel() {
    // Entries from the last ~13 months (scans go back a year), to flag messages that are already recorded.
    private val recent = c.db.txns().observePostedSince(System.currentTimeMillis() - 400 * 86_400_000L)

    val rows: StateFlow<List<InboxRow>> = combine(c.capture.inbox, c.accounts.accounts, recent) { items, accs, txns ->
        items.mapNotNull { i ->
            c.capture.decode(i)?.let { p ->
                val acc = CaptureRepository.matchAccount(p, accs)
                InboxRow(InboxEntry(i, p), acc, CaptureRepository.alreadyRecorded(p, acc?.id, txns))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
    suspend fun backfill(context: android.content.Context, days: Int = 30) = c.capture.backfill(context, days)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { InboxViewModel(container()) } }
    }
}

private val SMS_PERMISSIONS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(onBack: () -> Unit, onReview: (String) -> Unit, onOpenTxn: (String) -> Unit = {}, vm: InboxViewModel = viewModel(factory = InboxViewModel.Factory)) {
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
        status = "Reading the last $days days of SMS…"
        val n = vm.backfill(context, days)
        status = if (n == 0) "No new bank messages in the last $days days." else "Found $n bank messages from the last $days days."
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

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("SMS inbox") },
            actions = {
                if (hasPermission) androidx.compose.foundation.layout.Box {
                    TextButton(onClick = { scanMenu = true }) { Text("Scan") }
                    androidx.compose.material3.DropdownMenu(expanded = scanMenu, onDismissRequest = { scanMenu = false }) {
                        listOf(7 to "Last 7 days", 30 to "Last 30 days", 90 to "Last 3 months", 180 to "Last 6 months", 365 to "Last year").forEach { (n, label) ->
                            androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { scanMenu = false; runBackfill(n) })
                        }
                    }
                }
            },
        )
    }) { inner ->
        // Re-checked every time the screen resumes, so coming back from Settings updates it.
        var walletAccess by remember { mutableStateOf(true) }
        var walletHidden by rememberSaveable { mutableStateOf(false) }
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
            walletAccess = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            onPauseOrDispose { }
        }
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                app.khutru.ui.txn.CompactSearchField(query, { vm.query.value = it }, placeholder = "Search SMS: bank, text, amount",
                    modifier = Modifier.fillMaxWidth(), autoFocus = false)
            }
            if (query.isNotBlank()) {
                item { Text("${results.size} message${if (results.size == 1) "" else "s"} (all, including added and dismissed)",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(results, key = { "s-" + it.first.id }) { (item, parsed) ->
                    SearchResultCard(item, parsed, onOpen = {
                        when (item.status) {
                            "POSTED" -> item.txnId?.let(onOpenTxn)
                            "NEW" -> onReview(item.id)
                            else -> {}
                        }
                    }, onRestore = { vm.restore(item.id) })
                }
                return@LazyColumn
            }
            if (!hasPermission) item {
                PermissionCard(blocked = blocked, onAllow = { launcher.launch(SMS_PERMISSIONS) }, onOpenSettings = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                })
            }
            if (!walletAccess && !walletHidden) item {
                WalletAccessCard(onOpen = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }, onHide = { walletHidden = true })
            }
            status?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            if (hasPermission && rows.isEmpty()) item {
                EmptyState(Icons.Filled.Inbox, "All caught up", "New bank SMS appear here for you to check and add.")
            }
            items(rows, key = { it.entry.item.id }) { r ->
                androidx.compose.foundation.layout.Box(Modifier.animateItem()) {
                    InboxCard(r, onReview = { onReview(r.entry.item.id) }, onDismiss = { vm.dismiss(r.entry.item.id) })
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(blocked: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Icon(Icons.Filled.Sms, null); Spacer(Modifier.width(8.dp)); Text("Read bank SMS", fontWeight = FontWeight.Bold) }
            Text("Khutru reads bank and wallet SMS on this phone to suggest entries. Messages stay on the phone; " +
                "only bank transaction messages are kept, and nothing is added until you review it.")
            if (!blocked) Button(onClick = onAllow) { Text("Allow SMS access") }
            else {
                Text("Android blocked the permission. Because Khutru is installed from an APK, allow it once:", fontWeight = FontWeight.SemiBold)
                val steps = buildList {
                    add("1. Tap Open app settings below.")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add("2. Tap ⋮ (top right) → Allow restricted settings, and confirm.")
                    add("${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 3 else 2}. Permissions → SMS → Allow.")
                    add("Then come back here.")
                }
                steps.forEach { Text(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenSettings) { Text("Open app settings") }
                    OutlinedButton(onClick = onAllow) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun InboxCard(r: InboxRow, onReview: () -> Unit, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    val p = r.entry.parsed
    val ccy = r.account?.currency?.let { Currencies.find(it) } ?: Currencies.NPR
    val debit = p.direction == Direction.DEBIT
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text(p.merchant ?: p.hint?.note ?: p.remarks ?: p.institution, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (r.account?.name ?: "${p.institution} ${p.accountHint?.let { "••$it" } ?: ""} (no account matched)") +
                            " · " + d.shortDate(Instant.ofEpochMilli(p.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text((if (debit) "−" else "+") + d.money(p.amountMinor, ccy), style = MaterialTheme.typography.titleMedium,
                    color = if (debit) MoneyColors.expense() else MoneyColors.income(), fontWeight = FontWeight.SemiBold)
            }
            p.hint?.let { h -> AssistChip(onClick = onReview, label = { Text(hintLabel(h.kind, h.counterparty)) }) }
            r.existing?.let { t ->
                Text("Looks already recorded: \"${t.title.ifBlank { "entry" }}\" on " +
                    d.shortDate(Instant.ofEpochMilli(t.date).atZone(ZoneId.systemDefault()).toLocalDate()),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
            }
            Text(r.entry.item.raw, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.existing != null) {
                    Button(onClick = onDismiss) { Text("Dismiss duplicate") }
                    TextButton(onClick = onReview) { Text("Add anyway") }
                } else {
                    Button(onClick = onReview) { Text("Review & add") }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
        }
    }
}

private fun hintLabel(k: HintKind, counterparty: String?): String = when (k) {
    HintKind.ATM_WITHDRAWAL -> "ATM cash withdrawal"
    HintKind.WALLET_LOAD -> "Sent to ${counterparty ?: "wallet"}"
    HintKind.CARD_PAYMENT -> "Credit card bill payment"
    HintKind.LOAN_INSTALLMENT -> "Loan EMI"
    HintKind.LOAN_INTEREST -> "Loan interest"
    HintKind.BANK_TRANSFER -> "Bank transfer" + (counterparty?.let { " · $it" } ?: "")
    HintKind.QR_PAYMENT -> "QR payment"
    HintKind.PAYMENT -> "Payment"
}

@Composable
private fun SearchResultCard(item: InboxItemEntity, p: app.khutru.core.sms.ParsedTxn?, onOpen: () -> Unit, onRestore: () -> Unit) {
    val d = LocalDisplay.current
    Card(onClick = onOpen) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(item.sender, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(d.shortDate(Instant.ofEpochMilli(item.receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(item.raw, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                val (label, color) = when (item.status) {
                    "POSTED" -> "Added · tap to open" to MaterialTheme.colorScheme.primary
                    "DISMISSED" -> "Dismissed" to MaterialTheme.colorScheme.onSurfaceVariant
                    "DUPLICATE" -> "Duplicate" to MaterialTheme.colorScheme.onSurfaceVariant
                    else -> "Waiting · tap to review" to MaterialTheme.colorScheme.tertiary
                }
                Text(label, Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelLarge)
                p?.balanceMinor?.let { Text("Bal " + d.money(it, compact = true), style = MaterialTheme.typography.labelMedium) }
                if (item.status == "DISMISSED" || item.status == "DUPLICATE") TextButton(onClick = onRestore) { Text("Back to inbox") }
            }
        }
    }
}

@Composable
private fun WalletAccessCard(onOpen: () -> Unit, onHide: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Icon(Icons.Filled.Notifications, null); Spacer(Modifier.width(8.dp)); Text("eSewa and Khalti payments", fontWeight = FontWeight.Bold) }
            Text("Wallet apps often send no SMS. Allow notification access and Khutru reads payment notifications from " +
                "eSewa and Khalti (IME Pay included) only, and lists them here for you to check. Other apps' notifications are ignored.")
            Text("If Android says the setting is restricted: App info → ⋮ → Allow restricted settings, then try again.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen) { Text("Allow notification access") }
                TextButton(onClick = onHide) { Text("Not now") }
            }
        }
    }
}
