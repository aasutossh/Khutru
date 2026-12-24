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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.colorOf
import app.khutru.ui.i18n.t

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

/** One category in the picker grid: its icon badge and name. */
@Composable
private fun CategoryCell(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(icon, color, size = 52.dp)
        Text(name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
            if (showTitle) Text(t("Category"),Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            LazyVerticalGrid(
                modifier = Modifier.weight(1f, fill = false),
                columns = GridCells.Adaptive(88.dp), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tops, key = { it.id }) { c ->
                    CategoryCell(c.name, KIcons.of(c.icon), colorOf(c.color, MaterialTheme.colorScheme.primary)) {
                        if (children[c.id].isNullOrEmpty()) onPick(c.id) else parent = c
                    }
                }
            }
            TextButton(onClick = { onPick(null) }, modifier = Modifier.padding(horizontal = 16.dp)) { Text(t("No category")) }
        } else {
            // A parent's subcategories: a back arrow and the parent as the heading, then the same icon grid as the top
            // level, starting with the parent itself ("All Groceries") for anything that fits no part.
            BackHandler { parent = null }
            val color = colorOf(p.color, MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { parent = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("All categories")) }
                IconBadge(KIcons.of(p.icon), color, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Text(p.name, style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val subs = remember(p, children) { children[p.id].orEmpty().sortedBy { it.sort } }
            LazyVerticalGrid(
                modifier = Modifier.weight(1f, fill = false),
                columns = GridCells.Adaptive(88.dp), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") { CategoryCell(t("All {0}", p.name), KIcons.of(p.icon), color) { onPick(p.id) } }
                items(subs, key = { it.id }) { c -> CategoryCell(c.name, KIcons.of(c.icon ?: p.icon), color.copy(alpha = 0.75f)) { onPick(c.id) } }
            }
        }
    }
}
