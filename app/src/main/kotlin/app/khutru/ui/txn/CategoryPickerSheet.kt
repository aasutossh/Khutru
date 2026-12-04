package app.khutru.ui.txn

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.khutru.data.db.CategoryEntity
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.colorOf

/** Two-step picker: tap a top-level category, then optionally a subcategory. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CategoryPickerSheet(categories: List<CategoryEntity>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // A grid that scrolls itself, so not a KSheet (its content scrolls as one column); styled to match it.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, dragHandle = null) {
        Column(Modifier.padding(top = 20.dp)) { CategoryPickerContent(categories, onPick) }
    }
}

/** The picker itself (grid of top-level categories, then a parent's subcategories), for a sheet or a step. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPickerContent(categories: List<CategoryEntity>, onPick: (String?) -> Unit, showTitle: Boolean = true) {
    var parent by remember { mutableStateOf<CategoryEntity?>(null) }
    val tops = remember(categories) { categories.filter { it.parentId == null }.sortedBy { it.sort } }
    val children = remember(categories) { categories.groupBy { it.parentId } }
    Column {
        val p = parent
        if (p == null) {
            if (showTitle) Text("Category", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            LazyVerticalGrid(
                modifier = Modifier.weight(1f, fill = false),
                columns = GridCells.Adaptive(88.dp), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tops, key = { it.id }) { c ->
                    Column(
                        Modifier.clickable { if (children[c.id].isNullOrEmpty()) onPick(c.id) else parent = c }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconBadge(KIcons.of(c.icon), colorOf(c.color, MaterialTheme.colorScheme.primary), size = 52.dp)
                        Text(c.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            TextButton(onClick = { onPick(null) }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("No category") }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { parent = null }) { Text("‹ All categories") }
                Text(p.name, style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { onPick(p.id) }, label = { Text("${p.name} (general)") },
                        leadingIcon = { Icon(KIcons.of(p.icon), null, Modifier.size(18.dp)) })
                    children[p.id].orEmpty().sortedBy { it.sort }.forEach { c ->
                        AssistChip(onClick = { onPick(c.id) }, label = { Text(c.name) })
                    }
                }
                androidx.compose.foundation.layout.Spacer(Modifier.size(24.dp))
            }
        }
    }
}
