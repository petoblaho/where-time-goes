package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sk.usagesync.ui.theme.UsageSyncTheme

/** Shown until the user grants Usage access: what the app reads, and where it stays. */
@Composable
fun OnboardingScreen(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                tr("See where your time goes", "Pozri sa, kam ide tvoj čas"),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                tr(
                    "WhereTimeGoes keeps a long-term record of how much time you spend in each app. " +
                        "Android only keeps the details for about a week; this app stores daily " +
                        "totals so you can look back further.",
                    "WhereTimeGoes si dlhodobo zapisuje, koľko času stráviš v každej aplikácii. " +
                        "Android drží podrobnosti len asi týždeň; táto aplikácia ukladá denné " +
                        "súčty, aby sa dalo pozrieť ďalej do minulosti.",
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                tr(
                    "Everything stays on this phone, in an encrypted database. The app has no " +
                        "internet permission.",
                    "Všetko zostáva v tomto telefóne, v šifrovanej databáze. Aplikácia nemá " +
                        "povolenie na internet.",
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                tr(
                    "To read app usage, Android needs you to turn on Usage access for WhereTimeGoes. " +
                        "Tap the button, find WhereTimeGoes in the list, and switch it on.",
                    "Aby mohla čítať používanie aplikácií, musíš pre WhereTimeGoes zapnúť Prístup k údajom o používaní. " +
                        "Ťukni na tlačidlo, nájdi WhereTimeGoes v zozname a zapni ho.",
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                tr(
                    "On Samsung phones, also add WhereTimeGoes to \"Never sleeping apps\" in the battery " +
                        "settings. Otherwise Android may stop the background collection, and days " +
                        "older than a week are lost for good.",
                    "Na telefónoch Samsung pridaj WhereTimeGoes aj medzi \"Nikdy neuspávané aplikácie\" v nastaveniach " +
                        "batérie. Inak môže Android zastaviť zber na pozadí a dni " +
                        "staršie ako týždeň sa natrvalo stratia.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Open Usage access settings", "Otvoriť Prístup k údajom o používaní"))
            }
        }
    }
}

@Preview
@Composable
private fun OnboardingPreview() {
    UsageSyncTheme { OnboardingScreen(onOpenSettings = {}) }
}
