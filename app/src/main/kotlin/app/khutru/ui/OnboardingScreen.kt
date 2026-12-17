package app.khutru.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.khutru.KhutruApp
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.settings.featureGroups
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import app.khutru.ui.i18n.t

/** An account offered on the setup screen. */
private class Suggested(val label: String, val kind: AccountKind, val subtype: AccountSubtype, on: Boolean) {
    var picked by mutableStateOf(on)
    var name by mutableStateOf(label)
    var balance by mutableStateOf("")
}

/** Where setup sends the user: Home (setup done), or the Cashew import, a family invite or sign-in (done once they bring data). */
enum class SetupEnd { HOME, CASHEW, JOIN, SIGN_IN }

/**
 * First run, four short steps: what Khutru is (or jump to a Cashew import / sample data), the accounts to start with,
 * bank SMS access, and which features to show. Everything can be changed later; skipping is always possible.
 */
@Composable
fun OnboardingScreen(onFinished: (SetupEnd) -> Unit) {
    val context = LocalContext.current
    val c = (context.applicationContext as KhutruApp).container
    val scope = rememberCoroutineScope()
    val features = LocalFeatures.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val suggested = remember {
        mutableStateListOf(
            // The names become the new accounts' names, so they start in the app's language.
            Suggested(t("Cash"), AccountKind.NORMAL, AccountSubtype.CASH, true),
            Suggested(t("Bank account"), AccountKind.NORMAL, AccountSubtype.BANK, true),
            Suggested("eSewa", AccountKind.NORMAL, AccountSubtype.WALLET, false),
            Suggested("Khalti", AccountKind.NORMAL, AccountSubtype.WALLET, false),
            Suggested(t("Credit card"), AccountKind.CREDIT_CARD, AccountSubtype.OTHER, false),
        )
    }
    fun finish(end: SetupEnd) = scope.launch { if (end == SetupEnd.HOME) c.settings.setOnboarded(); onFinished(end) }

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) scope.launch { runCatching { c.capture.backfill(context, 30) } }
        step = 3
    }

    val saveAccounts = {
        busy = true
        scope.launch {
            val ccy = Currencies.find(c.settings.display.first().homeCurrency) ?: Currencies.NPR
            suggested.filter { it.picked && it.name.isNotBlank() }.forEachIndexed { i, a ->
                val bal = a.balance.takeIf { it.isNotBlank() }?.let { MoneyParser.parse(it, ccy) } ?: 0
                c.accounts.save(AccountEntity(id = app.khutru.data.newId(), ownerId = "", name = a.name.trim(), kind = a.kind, subtype = a.subtype,
                    currency = ccy.code, openingBalance = if (a.kind == AccountKind.CREDIT_CARD) -kotlin.math.abs(bal) else bal, sort = i,
                    createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
            }
            busy = false; step = 2
        }
        Unit
    }
    val allowSms = {
        val perms = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        if (perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) step = 3
        else smsLauncher.launch(perms)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            if (step > 0) Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { step -= 1 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) }
                LinearProgressIndicator(progress = { step / 3f }, Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = if (step == 0) 48.dp else 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    0 -> {
                        StepTitle("Khutru", t("Your family's cashbook"))
                        KCard {
                            Text(t("Track what comes in and goes out. Bank SMS can fill in entries."),
                                style = MaterialTheme.typography.bodyLarge)
                            Text(t("Everything stays on this phone unless you choose to sync."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KCard {
                            KNavRow(t("I already use Khutru"), t("New phone? Sign in with your email")) { finish(SetupEnd.SIGN_IN) }
                            KDivider()
                            KNavRow(t("Join my family"), t("Someone in your family invited you")) { finish(SetupEnd.JOIN) }
                            KDivider()
                            KNavRow(t("I use Cashew"), t("Import my data")) { finish(SetupEnd.CASHEW) }
                            KDivider()
                            KNavRow(if (busy) t("Adding sample data…") else t("Just look around"), t("Try it with a made-up household")) {
                                if (!busy) {
                                    busy = true
                                    scope.launch { app.khutru.data.SampleData(c).load(); busy = false; finish(SetupEnd.HOME) }
                                }
                            }
                        }
                    }
                    1 -> {
                        StepTitle(t("Where do you keep money?"), t("Balance is optional"))
                        KCard {
                            suggested.forEachIndexed { i, a ->
                                if (i > 0) KDivider()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(a.picked, { a.picked = it })
                                    OutlinedTextField(a.name, { a.name = it }, Modifier.weight(1f), singleLine = true, enabled = a.picked,
                                        shape = MaterialTheme.shapes.small)
                                    Spacer(Modifier.width(8.dp))
                                    OutlinedTextField(a.balance, { a.balance = it }, Modifier.width(112.dp), singleLine = true, enabled = a.picked,
                                        shape = MaterialTheme.shapes.small,
                                        placeholder = { Text(if (a.kind == AccountKind.CREDIT_CARD) t("Owed") else t("Balance")) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                                }
                            }
                        }
                    }
                    2 -> {
                        StepTitle(t("Let bank SMS add entries?"), t("You confirm each one"))
                        KCard {
                            Text(t("Only bank messages are kept. Nothing leaves your phone."), style = MaterialTheme.typography.bodyLarge)
                            Text(t("Android says the setting is restricted? Open App info → ⋮ → Allow restricted settings, then try again."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    else -> {
                        StepTitle(t("What do you need?"), t("Change it any time in More → Features"))
                        // Feature names live in settings; t() of an already-Nepali text returns it unchanged.
                        featureGroups.forEach { (label, list) ->
                            KSectionLabel(t(label))
                            KCard {
                                list.forEachIndexed { i, f ->
                                    if (i > 0) KDivider()
                                    KToggleRow(t(f.title), features[f], { on -> scope.launch { c.settings.setFeature(f, on) } }, subtitle = t(f.description))
                                }
                            }
                        }
                    }
                }
            }
            when (step) {
                0 -> KBottomAction(t("Set up in a minute"), onClick = { step = 1 }, secondary = t("Skip, set up later") to { finish(SetupEnd.HOME) })
                1 -> KBottomAction(t("Next"), enabled = !busy, onClick = saveAccounts)
                2 -> KBottomAction(t("Allow SMS"), onClick = allowSms, secondary = t("Not now") to { step = 3 })
                else -> KBottomAction(t("Start"), onClick = { finish(SetupEnd.HOME) })
            }
        }
    }
}

/** A step's big title and one line under it, aligned with the cards. */
@Composable
private fun StepTitle(title: String, subtitle: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
