package app.khutru

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.settings.AppearanceSettings
import app.khutru.ui.theme.KhutruTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as KhutruApp).container
        setContent {
            val appearance by container.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            KhutruTheme(appearance) {
                Scaffold(Modifier.fillMaxSize()) { inner ->
                    Column(Modifier.padding(inner).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Khutru", style = MaterialTheme.typography.displaySmall)
                        Text("घर को हिसाब, सबैको हातमा", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
