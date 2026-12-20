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
import androidx.compose.ui.text.font.FontWeight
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
                "See where your time goes",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "WhereTimeGoes keeps a long-term record of how much time you spend in each app. " +
                    "Android only keeps the details for about a week; this app stores daily " +
                    "totals so you can look back further.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "Everything stays on this phone, in an encrypted database. The app has no " +
                    "internet permission.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "To read app usage, Android needs you to turn on Usage access for WhereTimeGoes. " +
                    "Tap the button, find WhereTimeGoes in the list, and switch it on.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "On Samsung phones, also add WhereTimeGoes to \"Never sleeping apps\" in the battery " +
                    "settings. Otherwise Android may stop the background collection, and days " +
                    "older than a week are lost for good.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Open Usage access settings")
            }
        }
    }
}

@Preview
@Composable
private fun OnboardingPreview() {
    UsageSyncTheme { OnboardingScreen(onOpenSettings = {}) }
}
