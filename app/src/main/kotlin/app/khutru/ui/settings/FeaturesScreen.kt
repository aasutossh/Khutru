package app.khutru.ui.settings

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.khutru.KhutruApp
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import kotlinx.coroutines.launch

/** Switch parts of the app on or off; off hides them everywhere but keeps their data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeaturesScreen(onBack: () -> Unit) {
    val c = (LocalContext.current.applicationContext as KhutruApp).container
    val features = LocalFeatures.current
    val scope = rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Features") })
    }) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner)) {
            item {
                Text("Switch off what your household doesn't use. It disappears from menus, Home, new entries and Reports. " +
                    "Anything already recorded is kept and comes back if you switch it on again.",
                    Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(Feature.entries) { f ->
                ListItem(
                    modifier = Modifier.toggleable(value = features[f], role = Role.Switch, onValueChange = { on -> scope.launch { c.settings.setFeature(f, on) } }),
                    headlineContent = { Text(f.title) },
                    supportingContent = { Text(f.description) },
                    trailingContent = { Switch(features[f], null) },
                )
            }
        }
    }
}
