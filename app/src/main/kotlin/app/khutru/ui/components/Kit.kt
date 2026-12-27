package app.khutru.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.consumeWindowInsets
import app.khutru.ui.i18n.t

/*
 * Khutru's building blocks (style A: soft and rounded). Every screen is made of these, so pages look and behave
 * alike: a big title, white cards on a light page, one main action, and anything optional folded under
 * "More options". Guidelines: docs/ui-guidelines.md.
 */

/**
 * A page: back arrow and actions on top, a large [title] (and optional [subtitle]) as the first item, then [content]
 * in a scrolling list on the page background. [bottomBar] holds the page's main action (e.g. [KBottomAction]).
 */
@Composable
fun KPage(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    /** The page list's state, for pages that drag rows to reorder them. */
    listState: LazyListState? = null,
    /** Unsaved changes: the back arrow and system back ask "Discard changes?" before leaving. */
    unsaved: Boolean = false,
    /** Keep the title on one line, shrinking it to fit (a selection bar: "3 selected" beside its actions). */
    oneLineTitle: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    var askDiscard by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (onBack != null) androidx.activity.compose.BackHandler(enabled = unsaved) { askDiscard = true }
    if (askDiscard && onBack != null) DiscardChangesSheet(onDiscard = { askDiscard = false; onBack() }, onCancel = { askDiscard = false })
    val back: (() -> Unit)? = onBack?.let { b -> { if (unsaved) askDiscard = true else b() } }
    Scaffold(
        // contentPadding (on tabs: the bottom bar and the gesture bar) already covers the system bar: consume it, or
        // the gesture bar's height was left again as an empty strip above the bottom bar.
        modifier = Modifier.padding(contentPadding).consumeWindowInsets(contentPadding),
        containerColor = MaterialTheme.colorScheme.background,
        // System bars plus the keyboard, counted once: content ends where the keyboard (or the bottom bar above it) starts.
        contentWindowInsets = androidx.compose.material3.ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        topBar = {
            // Pages with a back arrow get a bar for it (and the actions); top-level tabs put their actions beside the title.
            if (onBack != null) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 4.dp, start = 4.dp, end = 4.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back!!) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) }
                Spacer(Modifier.weight(1f))
                actions()
            } else Spacer(Modifier.statusBarsPadding().height(12.dp))
        },
        floatingActionButton = floatingActionButton,
        bottomBar = bottomBar,
    ) { inner ->
        // No imePadding here: the Scaffold already keeps content above the keyboard (contentWindowInsets below, or the
        // bottom bar, which rises with the keyboard). Adding it again left an empty keyboard-sized block over the form.
        // Top-level tabs sync when pulled down; pages opened from them do not.
        val list = @Composable {
            LazyColumn(Modifier.fillMaxSize(), state = listState ?: rememberLazyListState(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item(key = "k-title") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (oneLineTitle) Text(title, style = MaterialTheme.typography.headlineLarge, maxLines = 1,
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = MaterialTheme.typography.headlineLarge.fontSize))
                            else Text(title, style = MaterialTheme.typography.headlineLarge)
                            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        if (onBack == null) actions()
                    }
                }
                content()
            }
        }
        if (onBack == null) KRefreshBox(Modifier.fillMaxSize().padding(inner)) { list() }
        else Box(Modifier.fillMaxSize().padding(inner)) { list() }
    }
}

/** A white rounded card with 16 dp inside; clickable and long-pressable when given handlers. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    /** Picked in a selection: the card takes the selection tint. */
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val click = if (onClick != null || onLongClick != null)
        Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick) else Modifier
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(Modifier.fillMaxWidth().then(click).padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A card's heading: title, an optional one-line explanation, and an optional action on the right (e.g. "See all"). */
@Composable
fun KCardTitle(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        action?.invoke()
    }
}

/** A small capital label above a group of cards: "SETTINGS", "ON YOUR HOME". */
@Composable
fun KSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A row inside a card that opens something: optional icon, title, one-line subtitle, value, chevron. */
@Composable
fun KNavRow(title: String, subtitle: String? = null, icon: ImageVector? = null, value: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 52.dp).combinedClickableCompat(onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        icon?.let { IconBadge(it, MaterialTheme.colorScheme.primary, size = 36.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
        }
        value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

/**
 * For a tappable row inside a [KCard]: widens the row by the card's side padding ([inset]) on both sides, so the
 * press highlight runs edge to edge, while the row's content stays aligned with the rest of the card. Put it before
 * the click modifier, and pad the content by [inset] after it.
 */
fun Modifier.cardRow(inset: androidx.compose.ui.unit.Dp = 16.dp): Modifier = this.layout { measurable, constraints ->
    val px = inset.roundToPx()
    val wide = constraints.copy(
        minWidth = (constraints.minWidth + 2 * px).coerceAtMost(constraints.maxWidth + 2 * px),
        maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + 2 * px else constraints.maxWidth,
    )
    val p = measurable.measure(wide)
    layout((p.width - 2 * px).coerceAtLeast(0), p.height) { p.place(-px, 0) }
}

/** A whole-row switch: tapping the text toggles it too, and TalkBack reads title and state together. */
@Composable
fun KToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 52.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, null, enabled = enabled)
    }
}

/** Thin line between rows inside a card. */
@Composable
fun KDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** A full-width text field with its label; [hint] is one short line under it. */
@Composable
fun KField(
    value: String, onChange: (String) -> Unit, label: String,
    modifier: Modifier = Modifier, placeholder: String? = null, hint: String? = null, error: String? = null,
    number: Boolean = false, singleLine: Boolean = true,
) {
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } }, singleLine = singleLine, shape = MaterialTheme.shapes.small,
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)
}

/** One choice from a few: chips that wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> KChoiceChips(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (v, label) -> FilterChip(v == selected, { onSelect(v) }, label = { Text(label) }) }
    }
}

/**
 * The head of a folded part of a list (settled loans, ended budgets, finished goals…): "[label] · [count]" with a
 * chevron, closed by default, so finished things stay one tap away without crowding what needs attention. The page
 * keeps the open state (rememberSaveable) and lists the rows under it only when open.
 */
@Composable
fun KFoldRow(label: String, count: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle)
            .heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$label · $count", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) t("Hide") else t("Show"),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Optional settings of a form, folded away so the form shows only what is needed. The closed fold says what is set
 * inside ([summary], e.g. "Account: NIC Asia · Amount over Rs 500"), so nothing is hidden by surprise. Opens by
 * itself when [initiallyOpen] (e.g. editing something that already uses an option).
 */
@Composable
fun KMoreOptions(
    title: String = t("More options"),
    summary: String? = null,
    initiallyOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    KCard(onClick = { open = !open }, padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Tune, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (!open) Text(summary?.takeIf { it.isNotBlank() } ?: t("Optional"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) t("Hide options") else t("Show options"))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            // Taps inside the fold must not close it: the content sits outside the card's click area.
            Box(Modifier.combinedClickableCompat {}) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}

/**
 * The main action as the bottom edge itself (Cashew style): full width, rounded top, running under the gesture bar
 * (and riding up with the keyboard), so the thumb finds it without aiming and no empty strip sits under it. Pages
 * (KBottomAction), sheets and prompts all end with this one bar. [bleed] stretches it past a parent's side padding.
 */
@Composable
fun KBarButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, bleed: androidx.compose.ui.unit.Dp = 0.dp) {
    val bg = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Surface(modifier.bleedX(bleed), color = bg, contentColor = fg,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Box(Modifier.fillMaxWidth().clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .navigationBarsPadding().imePadding().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Widens a child by [d] on each side, past its parent's padding (for an edge-to-edge bar in a padded column). */
fun Modifier.bleedX(d: androidx.compose.ui.unit.Dp): Modifier = if (d == 0.dp) this else layout { m, c ->
    val px = d.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + 2 * px, maxWidth = if (c.hasBoundedWidth) c.maxWidth + 2 * px else c.maxWidth))
    layout((p.width - 2 * px).coerceAtLeast(0), p.height) { p.place(-px, 0) }
}

/** The page's main action, pinned to the bottom: one wide button (and an optional quiet second one). */
@Composable
fun KBottomAction(text: String, onClick: () -> Unit, enabled: Boolean = true, secondary: Pair<String, () -> Unit>? = null) {
    // One action: the whole bottom edge is the button, as in every sheet (see KBarButton).
    if (secondary == null) { KBarButton(text, onClick, enabled = enabled); return }
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            secondary?.let { (label, act) ->
                androidx.compose.material3.OutlinedButton(onClick = act, Modifier.heightIn(min = 52.dp)) { Text(label) }
            }
            Button(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
