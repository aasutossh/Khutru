package app.khutru.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.capture.CaptureRepository
import app.khutru.core.sms.PatternKind
import app.khutru.core.sms.SmsPattern
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.Notices
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class BankSmsViewModel(private val c: AppContainer) : ViewModel() {
    val taught: StateFlow<List<SmsPattern>> = c.smsPatterns.patterns.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val disabled: StateFlow<Set<String>> = c.smsPatterns.disabledBundled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Built-in formats grouped by bank or wallet, in file order. */
    val builtIn: Map<String, List<SmsPattern>> = c.capture.bundledPatterns().groupBy { it.institution }

    /** Recent messages no known format reads (null until loaded). */
    val candidates = MutableStateFlow<List<CaptureRepository.PhoneSms>?>(null)

    fun loadCandidates(context: android.content.Context) {
        candidates.value = null
        viewModelScope.launch { candidates.value = c.capture.unrecognised(context.applicationContext) }
    }

    fun setEnabled(id: String, on: Boolean) = viewModelScope.launch { c.smsPatterns.setEnabled(id, on) }
    fun setBuiltInEnabled(id: String, on: Boolean) = viewModelScope.launch { c.smsPatterns.setBundledEnabled(id, on) }

    fun delete(p: SmsPattern) = viewModelScope.launch {
        val (removed, at) = c.smsPatterns.remove(p.id) ?: return@launch
        val store = c.smsPatterns
        Notices.undoable(t("Removed the format for {0}", removed.institution)) { store.restore(removed, at) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { BankSmsViewModel(container()) } }
    }
}

/** What a built-in format reads, in a few plain words (from its id). */
private fun describe(p: SmsPattern): String {
    val id = p.id
    return when {
        "card_purchase" in id -> t("Card purchases")
        "card_payment" in id -> t("Credit card bill payments")
        "wallet_payment" in id -> t("Wallet payments from the account")
        "fund_transfer" in id -> t("Fund transfers")
        "esewa_load" in id && p.kind == PatternKind.BANK -> t("eSewa loads from the account")
        id.endsWith("_load") -> t("Wallet loads")
        p.kind == PatternKind.WALLET -> t("Payments sent and received")
        id.endsWith("_debit") -> t("Account debits")
        id.endsWith("_credit") -> t("Account credits")
        else -> t("Account debits and credits")
    }
}

/** More → Bank SMS: the formats Khutru reads (taught ones first, then the built-in ones) and "Teach a new message". */
@Composable
fun BankSmsScreen(onBack: () -> Unit, onTeach: (String, String) -> Unit, onPaste: () -> Unit, vm: BankSmsViewModel = viewModel(factory = BankSmsViewModel.Factory)) {
    val taught by vm.taught.collectAsStateWithLifecycle()
    val disabled by vm.disabled.collectAsStateWithLifecycle()
    val candidates by vm.candidates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    KPage(
        title = t("Bank SMS"),
        subtitle = t("How Khutru reads your bank's messages"),
        onBack = onBack,
        bottomBar = { KBottomAction(t("Teach a new message"), { picking = true; vm.loadCandidates(context) }, secondary = t("Paste one") to onPaste) },
    ) {
        item(key = "intro") {
            Text(t("Khutru reads most Nepali bank SMS by itself. If your bank's messages are missed or read wrong, teach it one: tap the amount and a few other parts, and Khutru reads every message like it."),
                Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item(key = "label-taught") { KSectionLabel(t("Taught by you")) }
        if (taught.isEmpty()) item(key = "none") {
            KCard { Text(t("Nothing taught yet."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        taught.forEach { p ->
            item(key = "t-" + p.id) {
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.institution, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Switch(p.enabled, { vm.setEnabled(p.id, it) })
                        IconButton(onClick = { vm.delete(p) }) { Icon(Icons.Filled.Delete, t("Delete")) }
                    }
                    Text(p.source ?: t("Example not kept in backups"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item(key = "label-built") { KSectionLabel(t("Built in")) }
        vm.builtIn.forEach { (bank, list) ->
            // One folded row per bank ("NIC Asia · 6 formats"): open it only to switch a format off.
            item(key = "b-$bank") {
                val offN = list.count { it.id in disabled }
                app.khutru.ui.components.KMoreOptions(title = bank,
                    summary = app.khutru.ui.i18n.tCount(list.size, "{0} format", "{0} formats") + if (offN > 0) " · " + t("{0} off", offN) else "") {
                    list.forEachIndexed { i, p ->
                        if (i > 0) KDivider()
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                                Text(describe(p), style = MaterialTheme.typography.bodyLarge)
                                if (p.verified) Text(t("Seen in real messages"), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(p.id !in disabled, { vm.setBuiltInEnabled(p.id, it) })
                        }
                    }
                }
            }
        }
    }
    if (picking) KSheet(title = t("Pick a message to teach"), onDismiss = { picking = false }) {
        val list = candidates
        when {
            list == null -> Text(t("Looking for unread bank messages…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> Text(t("No unread bank messages in the last 3 months. You can also teach a message from the SMS inbox."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                val d = LocalDisplay.current
                Text(t("Messages Khutru could not read with a known format:"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.forEach { m ->
                    Surface(onClick = { picking = false; onTeach(m.sender, m.body) }, shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row {
                                Text(m.sender, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Text(d.shortDate(Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).toLocalDate()),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(m.body, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
