package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sk.usagesync.core.data.AppCategories
import sk.usagesync.core.data.Category

/** A category's icon in its tonal cookie shape, as in the category list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CategoryBadge(category: Category, size: Int = 32) {
    val (container, content) = categoryColors(category)
    Box(Modifier.size(size.dp).background(container, MaterialShapes.Cookie4Sided.toShape()), contentAlignment = Alignment.Center) {
        Icon(AppIcons.category(category), contentDescription = null, Modifier.size((size * 0.56f).dp), tint = content)
    }
}

/**
 * A category name typed in place, in a card with Cancel and [confirm]; [onConfirm] gets what was
 * typed, never blank. Inline rather than in a dialog, so the keyboard pushes the screen up.
 */
@Composable
internal fun CategoryNameField(
    confirm: String,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
    initial: String = "",
    shape: Shape = RoundedCornerShape(28.dp),
) {
    var name by remember { mutableStateOf(initial) }
    val valid = name.isNotBlank()
    Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(AppCategories.MAX_NAME) },
                label = { Text("Category name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(name) }),
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = { onConfirm(name) }, enabled = valid) { Text(confirm) }
            }
        }
    }
}

/**
 * Settings' list of the user's own categories: add, rename, delete. Built-in categories aren't
 * listed; they can't change, and any app can be moved out of them in App detail.
 */
@Composable
internal fun CategoriesSection(source: UsageSource) {
    var reload by remember { mutableStateOf(0) }
    val (load, retry) = rememberLoad("categories", reload) { source.customCategories() }
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run(action: suspend () -> Unit) {
        scope.launch {
            error = try {
                action()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't save: ${e.message ?: e.javaClass.simpleName}"
            }
            reload++
        }
    }

    when (load) {
        Load.Loading -> GroupRow("Loading…", groupShape(0, 1))
        is Load.Failed -> GroupRow(
            load.message, groupShape(0, 1),
            control = Modifier.clickable(onClickLabel = "Try again", role = Role.Button, onClick = retry),
        )
        is Load.Loaded -> {
            val own = load.value
            val count = own.size + 1
            own.forEachIndexed { i, category ->
                if (renaming?.id == category.id) {
                    CategoryNameField("Rename", initial = category.label, shape = groupShape(i, count), onCancel = { renaming = null }, onConfirm = { name ->
                        renaming = null
                        run { source.renameCategory(category.id, name) }
                    })
                    return@forEachIndexed
                }
                GroupRow(
                    category.label, groupShape(i, count),
                    icon = null,
                    value = null,
                    trailing = {
                        IconButton(onClick = { renaming = category }) { Icon(AppIcons.Edit, contentDescription = "Rename ${category.label}") }
                        IconButton(onClick = { deleting = category }) { Icon(AppIcons.Delete, contentDescription = "Delete ${category.label}") }
                    },
                    leading = { CategoryBadge(category) },
                )
            }
            if (adding) {
                CategoryNameField("Create", shape = groupShape(own.size, count), onCancel = { adding = false }, onConfirm = { name ->
                    adding = false
                    run { source.createCategory(name) }
                })
            } else GroupRow(
                "Add category", groupShape(own.size, count), icon = AppIcons.Add,
                detail = if (own.isEmpty()) "Your own groups next to Social, Video and the rest. Move apps into them in App detail." else null,
                control = Modifier.clickable(role = Role.Button) { adding = true },
            )
        }
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

    deleting?.let { category ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${category.label}?") },
            text = { Text("Its apps go back to their automatic category. Usage history isn't touched.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    run { source.deleteCategory(category.id) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
