package app.khutru.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import app.khutru.KhutruApp
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import kotlinx.coroutines.launch

/** Features grouped by meaning for the Features screen and first-run setup; every [Feature] is in exactly one group. */
internal val featureGroups: List<Pair<String, List<Feature>>> = run {
    val plan = listOf(Feature.SALARY, Feature.LOANS, Feature.BUDGETS, Feature.RECURRING, Feature.FORECAST)
    listOf("Plan ahead" to plan, "When adding entries" to Feature.entries.filter { it !in plan })
}

/** Switch parts of the app on or off; off hides them everywhere but keeps their data. */
@Composable
fun FeaturesScreen(onBack: () -> Unit) {
    val c = (LocalContext.current.applicationContext as KhutruApp).container
    val features = LocalFeatures.current
    val scope = rememberCoroutineScope()
    KPage(title = "Features", onBack = onBack,
        subtitle = "Switch off what you don't use. Nothing is deleted; switch it on again to get it back.") {
        featureGroups.forEach { (label, list) ->
            item(key = "label-$label") { KSectionLabel(label) }
            item(key = label) {
                KCard {
                    list.forEachIndexed { i, f ->
                        if (i > 0) KDivider()
                        KToggleRow(f.title, features[f], { on -> scope.launch { c.settings.setFeature(f, on) } }, subtitle = f.description)
                    }
                }
            }
        }
    }
}
