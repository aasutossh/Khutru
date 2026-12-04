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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** An account offered on the setup screen. */
private class Suggested(val label: String, val kind: AccountKind, val subtype: AccountSubtype, on: Boolean) {
    var picked by mutableStateOf(on)
    var name by mutableStateOf(label)
    var balance by mutableStateOf("")
}

/** Where setup sends the user once done: Home, or the Cashew import. */
enum class SetupEnd { HOME, CASHEW }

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
            Suggested("Cash", AccountKind.NORMAL, AccountSubtype.CASH, true),
            Suggested("Bank account", AccountKind.NORMAL, AccountSubtype.BANK, true),
            Suggested("eSewa", AccountKind.NORMAL, AccountSubtype.WALLET, false),
            Suggested("Khalti", AccountKind.NORMAL, AccountSubtype.WALLET, false),
            Suggested("Credit card", AccountKind.CREDIT_CARD, AccountSubtype.OTHER, false),
        )
    }
    fun finish(end: SetupEnd) = scope.launch { c.settings.setOnboarded(); onFinished(end) }

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) scope.launch { runCatching { c.capture.backfill(context, 30) } }
        step = 3
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(24.dp)) {
            if (step > 0) LinearProgressIndicator(progress = { step / 3f }, Modifier.fillMaxWidth())
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (step) {
                    0 -> {
                        Text("Khutru", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Your family's cashbook", style = MaterialTheme.typography.headlineSmall)
                        Text("Write down what comes in and goes out, see where the money goes, and let bank SMS fill in entries for you. " +
                            "Everything stays on this phone unless you choose to sync.", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { step = 1 }, Modifier.fillMaxWidth()) { Text("Set up in a minute") }
                        OutlinedButton(onClick = { finish(SetupEnd.CASHEW) }, Modifier.fillMaxWidth()) { Text("I use Cashew: import my data") }
                        TextButton(onClick = {
                            busy = true
                            scope.launch { app.khutru.data.SampleData(c).load(); busy = false; finish(SetupEnd.HOME) }
                        }, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "Adding sample data…" else "Just look around with sample data") }
                    }
                    1 -> {
                        Text("Where do you keep money?", style = MaterialTheme.typography.headlineSmall)
                        Text("Pick what you have and type today's balance (you can leave it blank). More can be added any time.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        suggested.forEach { a ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(a.picked, { a.picked = it })
                                OutlinedTextField(a.name, { a.name = it }, Modifier.weight(1f), singleLine = true, enabled = a.picked)
                                Spacer(Modifier.width(8.dp))
                                OutlinedTextField(a.balance, { a.balance = it }, Modifier.width(120.dp), singleLine = true, enabled = a.picked,
                                    placeholder = { Text(if (a.kind == AccountKind.CREDIT_CARD) "Owed" else "Balance") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            }
                        }
                    }
                    2 -> {
                        Text("Let bank SMS add entries?", style = MaterialTheme.typography.headlineSmall)
                        Text("When your bank or wallet sends an SMS, Khutru reads the amount and account and puts it in a list for you to " +
                            "confirm with one tap. Only bank messages are kept; nothing leaves your phone.", style = MaterialTheme.typography.bodyLarge)
                        Text("If Android says the setting is restricted (apps installed from a file), open App info → ⋮ → Allow restricted settings, then try again.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Text("What do you need?", style = MaterialTheme.typography.headlineSmall)
                        Text("Switch off what your household doesn't use; it disappears from the app. Change it any time in More → Features.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Feature.entries.forEach { f ->
                            Row(Modifier.toggleable(value = features[f], role = Role.Switch, onValueChange = { on -> scope.launch { c.settings.setFeature(f, on) } }), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(f.title)
                                    Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(features[f], null)
                            }
                        }
                    }
                }
            }
            if (step > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { step -= 1 }) { Text("Back") }
                Spacer(Modifier.weight(1f))
                when (step) {
                    1 -> Button(enabled = !busy, onClick = {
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
                    }) { Text("Next") }
                    2 -> {
                        TextButton(onClick = { step = 3 }) { Text("Not now") }
                        Button(onClick = {
                            val perms = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
                            if (perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) step = 3
                            else smsLauncher.launch(perms)
                        }) { Text("Allow SMS") }
                    }
                    else -> Button(onClick = { finish(SetupEnd.HOME) }) { Text("Start") }
                }
            }
        }
    }
}
