package app.khutru.ui.reports

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.khutru.ui.components.EmptyState

/** Entry point of the Reports tab. The report catalogue is implemented in this package. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(title = { Text("Reports", fontWeight = FontWeight.Bold) })
        EmptyState(Icons.Filled.Insights, "Reports are being built", "Cashbook, category, budget, net worth and more.")
    }
}
