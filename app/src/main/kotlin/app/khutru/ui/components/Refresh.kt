package app.khutru.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/** What pulling down on a top-level page does (a sync), or null when there is nothing to refresh (not signed in). */
val LocalRefresh = staticCompositionLocalOf<(suspend () -> Unit)?> { null }

/** A page list that syncs when pulled down, if [LocalRefresh] gives something to run; otherwise a plain box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KRefreshBox(modifier: Modifier = Modifier, belowStatusBar: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val refresh = LocalRefresh.current
    if (refresh == null) { Box(modifier, content = content); return }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = busy, modifier = modifier, state = state, content = content,
        onRefresh = { if (!busy) scope.launch { busy = true; try { refresh() } finally { busy = false } } },
        // A page drawn under the status bar keeps the spinner out from behind the clock.
        indicator = {
            PullToRefreshDefaults.Indicator(state = state, isRefreshing = busy,
                modifier = Modifier.align(Alignment.TopCenter).then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier))
        },
    )
}
