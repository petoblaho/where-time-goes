package sk.usagesync.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Narrows a list of apps down by name as it is typed; see [matchesSearch]. */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(tr("Search apps", "Hľadať aplikácie")) },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Whether an app's name contains what was typed; nothing typed finds every app. */
internal fun String.matchesSearch(query: String): Boolean = contains(query.trim(), ignoreCase = true)

/** Says that no app has the typed name, or that there are no apps at all yet. */
@Composable
internal fun NoApps(query: String) = Text(
    if (query.isBlank()) tr("The apps you use show up here after the first collection.", "Aplikácie, ktoré používaš, sa tu ukážu po prvom zbere.")
    else tr("No app called \"${query.trim()}\".", "Žiadna aplikácia s názvom \"${query.trim()}\"."),
    Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
