package net.ethanaldrich.fruitbasket

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.core.NativeBuild

/** A0 skeleton: proves libfbandroid.so loads and shows the four built-in cores. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val cores = listOf(
            Triple("Strawberry", "Game Boy Advance", NativeBuild.gbaVersion()),
            Triple("Crabapple", "NES", NativeBuild.nesVersion()),
            Triple("Olive", "Game Boy / Color", NativeBuild.gbVersion()),
            Triple("Mulberry", "SNES", NativeBuild.snesVersion()),
        )
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Basket(NativeBuild.abiVersion(), cores)
                }
            }
        }
    }
}

@Composable
private fun Basket(abi: Int, cores: List<Triple<String, String, String>>) {
    Column(
        Modifier.safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Fruit Basket", style = MaterialTheme.typography.headlineMedium)
        Text("CORE-ABI v$abi", style = MaterialTheme.typography.labelMedium)
        for ((fruit, system, version) in cores) {
            Column {
                Text("$fruit · $system", style = MaterialTheme.typography.titleMedium)
                Text(
                    "built in · core $version",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
