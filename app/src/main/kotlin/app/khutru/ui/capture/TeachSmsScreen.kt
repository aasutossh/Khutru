package app.khutru.ui.capture

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.sms.AmountParser
import app.khutru.core.sms.Direction
import app.khutru.core.sms.PatternBuilder
import app.khutru.core.sms.SmsGuesser
import app.khutru.core.sms.SmsPattern
import app.khutru.core.sms.SmsToken
import app.khutru.core.sms.TeachCheck
import app.khutru.core.sms.TeachMarks
import app.khutru.core.sms.TeachProblem
import app.khutru.core.sms.TeachResult
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KField
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.components.Notices
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The questions of "Teach this SMS", in order. MESSAGE is only asked when the message is pasted. */
enum class TeachStep { MESSAGE, AMOUNT, ACCOUNT, BALANCE, DATE, DIRECTION, CHECK }

data class TeachUi(
    val step: TeachStep = TeachStep.MESSAGE,
    val sender: String = "",
    val body: String = "",
    val tokens: List<SmsToken> = emptyList(),
    val dates: List<IntRange> = emptyList(),
    /** True when the message was pasted (step 1 is asked). */
    val pasted: Boolean = false,
    val amount: IntRange? = null,
    val account: IntRange? = null,
    val balance: IntRange? = null,
    val date: IntRange? = null,
    val useArrivalTime: Boolean = false,
    val direction: Direction? = null,
    val word: IntRange? = null,
    /** The user picked the word (or "No such word"): no more suggesting. */
    val wordSet: Boolean = false,
    val busy: Boolean = false,
    val problem: TeachProblem? = null,
    val pattern: SmsPattern? = null,
    val check: TeachCheck? = null,
    val saved: Boolean = false,
    val readAgain: Int? = null,
) {
    fun text(r: IntRange?): String? = r?.let { body.substring(it) }
}

class TeachSmsViewModel(private val c: AppContainer, private val app: android.app.Application, handle: SavedStateHandle) : ViewModel() {
    private val _ui = MutableStateFlow(TeachUi())
    val ui = _ui.asStateFlow()

    init {
        val sender = handle.get<String>("sender").orEmpty()
        val body = handle.get<String>("body").orEmpty()
        if (body.isNotBlank() && sender.isNotBlank()) start(sender, body, pasted = false)
        else _ui.update { it.copy(sender = sender, body = body, pasted = true) }
    }

    /** The flow as it opened: a step taken or a part typed or tapped since is work that leaving would lose. */
    private val opened = _ui.value
    private fun TeachUi.marks() = listOf(step, sender, body, amount, account, balance, date, useArrivalTime, direction, word)
    fun unsaved(u: TeachUi) = !u.saved && u.marks() != opened.marks()

    fun setSender(s: String) = _ui.update { it.copy(sender = s) }
    fun setBody(s: String) = _ui.update { it.copy(body = s) }

    /** Splits the message into parts and marks the first guesses, so the user mostly confirms. */
    private fun start(sender: String, body: String, pasted: Boolean) {
        val g = SmsGuesser.guess(body)
        _ui.value = TeachUi(
            step = TeachStep.AMOUNT, sender = sender.trim(), body = body, pasted = pasted,
            tokens = PatternBuilder.tokens(body), dates = SmsGuesser.dates(body),
            amount = g.amount, account = g.account, balance = g.balance, date = g.date,
            direction = g.direction, word = g.directionWord, wordSet = g.directionWord != null,
        )
    }

    fun next() {
        val u = _ui.value
        when (u.step) {
            TeachStep.MESSAGE -> if (u.body.isNotBlank() && u.sender.isNotBlank()) start(u.sender, u.body.trim(), pasted = true)
            TeachStep.AMOUNT -> if (u.amount != null) _ui.update { it.copy(step = TeachStep.ACCOUNT) }
            TeachStep.ACCOUNT -> _ui.update { it.copy(step = TeachStep.BALANCE) }
            TeachStep.BALANCE -> _ui.update { it.copy(step = TeachStep.DATE) }
            TeachStep.DATE -> _ui.update { it.copy(step = TeachStep.DIRECTION).withSuggestion() }
            TeachStep.DIRECTION -> check()
            TeachStep.CHECK -> {}
        }
    }

    /** Leaves an optional part out and moves on. */
    fun skip() = _ui.update { u ->
        when (u.step) {
            TeachStep.ACCOUNT -> u.copy(account = null, step = TeachStep.BALANCE)
            TeachStep.BALANCE -> u.copy(balance = null, step = TeachStep.DATE)
            TeachStep.DATE -> u.copy(date = null, useArrivalTime = false, step = TeachStep.DIRECTION).withSuggestion()
            else -> u
        }
    }

    fun tap(tok: SmsToken) = _ui.update { u ->
        val number = tok.kind == SmsToken.Kind.NUMBER
        when (u.step) {
            TeachStep.AMOUNT -> if (!number || AmountParser.parseMinor(tok.text) == null) u
                else u.copy(amount = tok.range, step = TeachStep.ACCOUNT, account = u.account?.takeIf { it != tok.range },
                    balance = u.balance?.takeIf { it != tok.range })
            TeachStep.ACCOUNT -> if (!number || tok.range == u.amount) u
                else u.copy(account = tok.range, step = TeachStep.BALANCE, balance = u.balance?.takeIf { it != tok.range })
            TeachStep.BALANCE -> if (!number || tok.range == u.amount || tok.range == u.account || AmountParser.parseMinor(tok.text) == null) u
                else u.copy(balance = tok.range, step = TeachStep.DATE)
            TeachStep.DATE -> u.dates.firstOrNull { tok.start >= it.first && tok.end - 1 <= it.last }
                ?.let { u.copy(date = it, useArrivalTime = false, step = TeachStep.DIRECTION).withSuggestion() } ?: u
            TeachStep.DIRECTION -> if (tok.kind != SmsToken.Kind.WORD) u else {
                // A word that means something sets the answer too; any other word needs Money out / in chosen.
                u.copy(word = tok.range, wordSet = true, direction = PatternBuilder.meaning(tok.text) ?: u.direction)
            }
            else -> u
        }
    }

    fun pickDate(r: IntRange) = _ui.update { it.copy(date = r, useArrivalTime = false) }
    fun setArrivalTime(on: Boolean) = _ui.update { it.copy(useArrivalTime = on) }

    fun setDirection(d: Direction) = _ui.update { u ->
        // A word that says the other way no longer fits.
        val word = u.word?.takeIf { r -> PatternBuilder.meaning(u.body.substring(r)).let { it == null || it == d } }
        u.copy(direction = d, word = word, wordSet = u.wordSet && word != null).withSuggestion()
    }

    fun noWord() = _ui.update { it.copy(word = null, wordSet = true) }

    private fun TeachUi.withSuggestion(): TeachUi {
        if (wordSet || direction == null) return this
        return copy(word = PatternBuilder.suggestDirectionWord(body, direction, amount, listOfNotNull(amount, account, balance, date)))
    }

    fun back() = _ui.update { u ->
        when (u.step) {
            TeachStep.MESSAGE -> u
            TeachStep.AMOUNT -> if (u.pasted) u.copy(step = TeachStep.MESSAGE) else u
            TeachStep.ACCOUNT -> u.copy(step = TeachStep.AMOUNT)
            TeachStep.BALANCE -> u.copy(step = TeachStep.ACCOUNT)
            TeachStep.DATE -> u.copy(step = TeachStep.BALANCE)
            TeachStep.DIRECTION -> u.copy(step = TeachStep.DATE)
            TeachStep.CHECK -> u.copy(step = TeachStep.DIRECTION, problem = null, pattern = null, check = null)
        }
    }

    /** Builds the pattern and runs it over this sender's other messages, off the main thread. */
    private fun check() {
        val u = _ui.value
        val amount = u.amount ?: return
        val dir = u.direction ?: return
        _ui.update { it.copy(step = TeachStep.CHECK, busy = true, problem = null, pattern = null, check = null) }
        viewModelScope.launch {
            val id = "user_" + System.currentTimeMillis().toString(36) + "_" + (0..0xffff).random().toString(16)
            val result = withContext(Dispatchers.Default) {
                PatternBuilder.build(id, u.sender, u.body, TeachMarks(amount, dir, u.account, u.balance, u.word, u.date, u.useArrivalTime),
                    institution = PatternBuilder.institutionFor(u.sender, c.capture.bundledPatterns()))
            }
            when (result) {
                is TeachResult.Failed -> _ui.update { it.copy(busy = false, problem = result.problem) }
                is TeachResult.Ok -> {
                    val others = c.capture.messagesFrom(app, result.pattern.senderRegex.orEmpty())
                    val check = withContext(Dispatchers.Default) {
                        PatternBuilder.check(result.pattern, listOf(u.sender to u.body) + others.map { it.sender to it.body })
                    }
                    _ui.update { it.copy(busy = false, pattern = result.pattern, check = check) }
                }
            }
        }
    }

    fun save() {
        val p = _ui.value.pattern ?: return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            c.smsPatterns.add(p)
            _ui.update { it.copy(busy = false, saved = true) }
            Notices.post(t("Saved. New messages from {0} are read this way.", _ui.value.sender))
        }
    }

    /** Runs in the app's scope, so leaving the page does not stop it. */
    fun readAgain() {
        val p = _ui.value.pattern ?: return
        _ui.update { it.copy(busy = true) }
        c.appScope.launch {
            val n = runCatching { c.capture.readAgain(app, p.senderRegex.orEmpty()) }.getOrDefault(0)
            _ui.update { it.copy(busy = false, readAgain = n) }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])
                TeachSmsViewModel(container(), app, createSavedStateHandle())
            }
        }
    }
}

@Composable
fun TeachSmsScreen(onBack: () -> Unit, onTeachAnother: (String, String) -> Unit, vm: TeachSmsViewModel = viewModel(factory = TeachSmsViewModel.Factory)) {
    val u by vm.ui.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val (title, hint) = when (u.step) {
        TeachStep.MESSAGE -> t("Paste the message") to t("Copy a bank SMS in your messages app, then paste it here with the name it came from.")
        TeachStep.AMOUNT -> t("Tap the amount") to t("The money that moved, not the balance.")
        TeachStep.ACCOUNT -> t("Tap your account number (optional)") to t("Usually the last digits, like 4567 or XXXX4567. It tells your accounts apart.")
        TeachStep.BALANCE -> t("Tap the balance (optional)") to t("The money left in the account after this, if the message shows it.")
        TeachStep.DATE -> t("Tap the date (optional)") to t("Which date should the entry get?")
        TeachStep.DIRECTION -> t("Is this money out or in?") to t("Then tap the word that says it, like \"debited\", so Khutru also reads the opposite messages.")
        TeachStep.CHECK -> t("Check") to null
    }
    // Steps counted from the amount; pasting adds one in front.
    val first = if (u.pasted) TeachStep.MESSAGE.ordinal else TeachStep.AMOUNT.ordinal
    val guessed = u.step != TeachStep.MESSAGE && u.step != TeachStep.CHECK && when (u.step) {
        TeachStep.AMOUNT -> u.amount != null; TeachStep.ACCOUNT -> u.account != null; TeachStep.BALANCE -> u.balance != null
        TeachStep.DATE -> u.date != null; else -> false
    }
    KPage(
        title = t("Teach this SMS"),
        subtitle = t("Step {0} of {1}", u.step.ordinal - first + 1, TeachStep.entries.size - first),
        onBack = onBack,
        unsaved = vm.unsaved(u),
        bottomBar = {
            val back = t("Back") to vm::back
            when (u.step) {
                TeachStep.MESSAGE -> KBottomAction(t("Next"), vm::next, enabled = u.body.isNotBlank() && u.sender.isNotBlank())
                TeachStep.AMOUNT -> KBottomAction(t("Next"), vm::next, enabled = u.amount != null, secondary = if (u.pasted) back else null)
                TeachStep.ACCOUNT, TeachStep.BALANCE, TeachStep.DATE ->
                    if (guessed || (u.step == TeachStep.DATE && u.useArrivalTime)) KBottomAction(t("Next"), vm::next, secondary = back)
                    else KBottomAction(t("Skip"), vm::skip, secondary = back)
                TeachStep.DIRECTION -> KBottomAction(t("Check"), vm::next, enabled = u.direction != null && u.amount != null, secondary = back)
                TeachStep.CHECK -> if (u.saved) KBottomAction(t("Done"), onBack)
                    else KBottomAction(t("Save"), vm::save, enabled = !u.busy && u.pattern != null, secondary = back)
            }
        },
    ) {
        item(key = "q") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (guessed) Text(t("Khutru guessed the coloured part. Tap Next if it is right, or tap another part."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (u.step == TeachStep.MESSAGE) {
            item(key = "paste") { PasteCard(u, vm) }
            return@KPage
        }
        if (u.step != TeachStep.CHECK) {
            item(key = "msg") { MessageCard(u, vm::tap) }
            item(key = "picks") { Picks(vm, u) }
            item(key = "answers") { Answers(u) }
            return@KPage
        }
        // ---- Check ----
        if (u.busy && u.pattern == null) item(key = "busy") {
            Text(t("Checking your messages…"), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        u.problem?.let { p -> item(key = "problem") {
            KCard {
                Text(problemText(p), style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = vm::back, Modifier.heightIn(min = 48.dp)) { Text(t("Back")) }
            }
        } }
        val check = u.check ?: return@KPage
        item(key = "result") {
            KCard {
                Text(t("Reads {0} of {1} messages from {2}", check.matched.size, check.total, u.sender), style = MaterialTheme.typography.titleMedium)
                Text(if (check.missed.isEmpty()) t("Every message from this sender in the inbox and the last 6 months of SMS fits.")
                    else t("The others are a different kind of message. You can teach one of them too."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "label-read") { KSectionLabel(t("Read like this")) }
        check.matched.take(5).forEachIndexed { i, m ->
            item(key = "m$i") {
                KCard {
                    val out = m.parsed.direction == Direction.DEBIT
                    val tint = if (out) MoneyColors.expense() else MoneyColors.income()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (out) t("Money out") else t("Money in"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = tint)
                        Text((if (out) "−" else "+") + d.money(m.parsed.amountMinor), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = tint)
                    }
                    val extra = listOfNotNull(m.parsed.accountHint?.let { t("Account ••{0}", it) },
                        m.parsed.balanceMinor?.let { t("Bal {0}", d.money(it, compact = true)) },
                        (m.parsed.merchant ?: m.parsed.remarks)?.takeIf { it.isNotBlank() })
                    if (extra.isNotEmpty()) Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (check.missed.isNotEmpty() && !u.saved) {
            item(key = "label-missed") { KSectionLabel(t("Not read by this")) }
            check.missed.take(3).forEachIndexed { i, (s, b) ->
                item(key = "x$i") {
                    KCard(onClick = { onTeachAnother(s, b) }) {
                        Text(b, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(t("Tap to teach this one"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (u.saved) item(key = "saved") {
            KCard {
                Text(t("Saved"), style = MaterialTheme.typography.titleMedium)
                Text(t("New messages from {0} are read this way. Nothing is added by itself: they still wait in the SMS inbox for you.", u.sender),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (val n = u.readAgain) {
                    null -> OutlinedButton(onClick = vm::readAgain, enabled = !u.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (u.busy) t("Reading…") else t("Read old messages again"))
                    }
                    0 -> Text(t("No other messages changed."), style = MaterialTheme.typography.bodyMedium)
                    else -> Text(tCount(n, "{0} message read again. See the SMS inbox.", "{0} messages read again. See the SMS inbox."),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PasteCard(u: TeachUi, vm: TeachSmsViewModel) {
    val clipboard = LocalClipboardManager.current
    KCard {
        OutlinedButton(onClick = { clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let(vm::setBody) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("Paste from clipboard")) }
        KField(u.body, vm::setBody, t("Message"), singleLine = false)
        KField(u.sender, vm::setSender, t("Sent by"), placeholder = "NICASIA",
            hint = t("The name at the top of the message, like NABIL_ALERT or NICASIA."))
    }
}

private fun problemText(p: TeachProblem): String = when (p) {
    TeachProblem.PHONE_SENDER -> t("This message came from an ordinary phone number. Anyone can send those, so Khutru does not learn them.")
    TeachProblem.NOISE -> t("This looks like a code, offer or reminder, not a payment. Khutru leaves such messages out.")
    TeachProblem.NOT_A_NUMBER -> t("The amount must be a number. Go back and tap it again.")
    TeachProblem.OVERLAP -> t("Two answers point at the same part of the message. Go back and tap again.")
    TeachProblem.NO_MATCH -> t("Khutru could not read the message this way. Go back and try other parts.")
}

/** The message with the parts the current step can take underlined, and the answers so far coloured. Tap a part to pick it. */
@Composable
private fun MessageCard(u: TeachUi, onTap: (SmsToken) -> Unit) {
    val amountC = MaterialTheme.colorScheme.primaryContainer
    val accountC = MaterialTheme.colorScheme.tertiaryContainer
    // Amber, so the balance never looks like the amount (the theme's secondary container is too close to its primary one).
    val dark = MaterialTheme.colorScheme.background.let { (0.299 * it.red + 0.587 * it.green + 0.114 * it.blue) < 0.5 }
    val balanceC = if (dark) androidx.compose.ui.graphics.Color(0xFF5C4A1E) else androidx.compose.ui.graphics.Color(0xFFFFE3A3)
    val dateC = MaterialTheme.colorScheme.surfaceVariant
    val wordC = if (u.direction == Direction.CREDIT) MoneyColors.income().copy(alpha = 0.25f) else MoneyColors.expense().copy(alpha = 0.25f)
    val wantNumber = u.step in setOf(TeachStep.AMOUNT, TeachStep.ACCOUNT, TeachStep.BALANCE)
    val body = u.body
    val text = remember(u) {
        fun inside(r: IntRange, outer: IntRange?) = outer != null && r.first >= outer.first && r.last <= outer.last
        buildAnnotatedString {
            var pos = 0
            for (tok in u.tokens) {
                if (tok.start > pos) append(body.substring(pos, tok.start))
                val bg: Color? = when {
                    tok.range == u.amount -> amountC
                    tok.range == u.account -> accountC
                    tok.range == u.balance -> balanceC
                    tok.range == u.word -> wordC
                    inside(tok.range, u.date) && !u.useArrivalTime -> dateC
                    else -> null
                }
                val tappable = (wantNumber && tok.kind == SmsToken.Kind.NUMBER) ||
                    (u.step == TeachStep.DATE && u.dates.any { inside(tok.range, it) })
                val style = when {
                    bg != null -> SpanStyle(background = bg, fontWeight = FontWeight.Bold)
                    tappable -> SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold)
                    else -> null
                }
                if (style != null) withStyle(style) { append(tok.text) } else append(tok.text)
                pos = tok.end
            }
            if (pos < body.length) append(body.substring(pos))
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    KCard {
        Text(u.sender, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text,
            Modifier.fillMaxWidth().pointerInput(u.tokens, onTap) {
                detectTapGestures { pos ->
                    val l = layout ?: return@detectTapGestures
                    val off = l.getOffsetForPosition(pos)
                    // The part under the finger, or the nearest one (a tap just past a short number).
                    (u.tokens.firstOrNull { off in it.start..it.end }
                        ?: u.tokens.minByOrNull { minOf(kotlin.math.abs(it.start - off), kotlin.math.abs(it.end - off)) })?.let(onTap)
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            onTextLayout = { layout = it },
        )
    }
}

/** The same choices as chips, for a sure tap and for TalkBack. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picks(vm: TeachSmsViewModel, u: TeachUi) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (u.step) {
            TeachStep.DIRECTION -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(u.direction == Direction.DEBIT, { vm.setDirection(Direction.DEBIT) }, label = { Text(t("Money out")) })
                    FilterChip(u.direction == Direction.CREDIT, { vm.setDirection(Direction.CREDIT) }, label = { Text(t("Money in")) })
                }
                val words = u.tokens.filter { it.kind == SmsToken.Kind.WORD && PatternBuilder.meaning(it.text) != null }
                if (words.isNotEmpty() || u.word != null) {
                    Text(t("The word that says it:"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        words.forEach { w -> FilterChip(u.word == w.range, { vm.tap(w) }, label = { Text(w.text) }) }
                        FilterChip(u.wordSet && u.word == null, vm::noWord, label = { Text(t("No such word")) })
                    }
                }
            }
            TeachStep.DATE -> {
                Text(t("Date to use:"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    u.dates.forEach { r -> FilterChip(u.date == r && !u.useArrivalTime, { vm.pickDate(r) }, label = { Text(u.body.substring(r)) }) }
                    if (u.dates.isNotEmpty() || u.date != null) FilterChip(u.date != null && !u.useArrivalTime,
                        { u.date?.let(vm::pickDate) ?: u.dates.firstOrNull()?.let(vm::pickDate) }, label = { Text(t("Date in the message")) })
                    FilterChip(u.useArrivalTime, { vm.setArrivalTime(!u.useArrivalTime) }, label = { Text(t("When the SMS arrived")) })
                }
            }
            else -> {
                val numbers = u.tokens.filter { tok ->
                    tok.kind == SmsToken.Kind.NUMBER && when (u.step) {
                        TeachStep.AMOUNT, TeachStep.BALANCE -> AmountParser.parseMinor(tok.text) != null
                        else -> true
                    } && u.dates.none { tok.start >= it.first && tok.end - 1 <= it.last }
                }.distinctBy { it.text }
                if (numbers.isEmpty()) return@Column
                Text(t("Or pick it here:"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    numbers.forEach { n ->
                        val sel = when (u.step) { TeachStep.AMOUNT -> u.amount; TeachStep.ACCOUNT -> u.account; else -> u.balance } == n.range
                        FilterChip(sel, { vm.tap(n) }, label = { Text(n.text) })
                    }
                }
            }
        }
    }
}

/** What is answered so far, in plain words. */
@Composable
private fun Answers(u: TeachUi) {
    val rows = listOfNotNull(
        u.text(u.amount)?.let { t("Amount") to it },
        u.text(u.account)?.let { t("Account") to it },
        u.text(u.balance)?.let { t("Balance") to it },
        if (u.useArrivalTime) t("Date") to t("When the SMS arrived") else u.text(u.date)?.let { t("Date") to it },
        u.direction?.let { dir -> t("Direction") to ((if (dir == Direction.DEBIT) t("Money out") else t("Money in")) +
            (u.text(u.word)?.let { " · \"$it\"" } ?: "")) },
    )
    if (rows.isEmpty()) return
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { (k, v) ->
                Row {
                    Text(k, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
