package sk.usagesync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import sk.usagesync.core.data.AppCategories
import sk.usagesync.core.data.Category
import java.time.LocalDate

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
                label = { Text(tr("Category name", "Názov kategórie")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(name) }),
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text(tr("Cancel", "Zrušiť")) }
                TextButton(onClick = { onConfirm(name) }, enabled = valid) { Text(confirm) }
            }
        }
    }
}

/**
 * Every category with its apps, and on top of the list one category, and on top of that the
 * picker that adds apps to it. Back closes one of them at a time.
 */
@Composable
internal fun CategoriesScreen(source: UsageSource, dataVersion: Int, today: () -> LocalDate, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var changes by remember { mutableStateOf(0) }
    val (load, retry) = rememberLoad("categories", dataVersion + changes) { source.categorySetup(today()) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launchSave {
            error = try {
                action()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tr("Couldn't save: ", "Nepodarilo sa uložiť: ") + (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
            changes++
        }
    }

    val open = (load as? Load.Loaded)?.value?.categories?.find { it.id == openId }
    BackHandler(enabled = open != null) { if (picking) picking = false else openId = null }
    when {
        open == null -> SubScreen(tr("Categories", "Kategórie"), onBack, modifier) {
            LoadContent(load, retry) { setup ->
                CategoryList(setup, error ?: setup.appsError, onOpen = { openId = it.id }, onCreate = { name ->
                    run {
                        // An empty category is no use yet, so its apps are asked for right away.
                        openId = source.createCategory(name).id
                        picking = true
                    }
                })
            }
        }
        picking -> SubScreen(tr("Add to ${open.shownLabel}", "Pridať do ${open.shownLabel}"), onBack = { picking = false }, modifier) {
            LoadContent(load, retry) { setup ->
                AppPicker(setup.apps.filter { it.category.id != open.id }, onAdd = { pkgs ->
                    picking = false
                    run { source.chooseCategories(pkgs, open) }
                })
            }
        }
        else -> SubScreen(open.shownLabel, onBack = { openId = null }, modifier) {
            LoadContent(load, retry) { setup ->
                CategoryApps(
                    open, setup, error ?: setup.appsError,
                    onAdd = { picking = true },
                    onMove = { app, to -> run { source.chooseCategories(listOf(app.pkg), to) } },
                    onRename = { name -> run { source.renameCategory(open.id, name) } },
                    onDelete = {
                        openId = null
                        run { source.deleteCategory(open.id) }
                    },
                )
            }
        }
    }
}

/** "Instagram, Reddit +2", or that there are none. */
internal fun categorySummary(apps: List<CategorizedApp>): String =
    if (apps.isEmpty()) tr("No apps yet", "Zatiaľ žiadne aplikácie")
    else apps.take(2).joinToString(", ") { it.label } + if (apps.size > 2) " +${apps.size - 2}" else ""

@Composable
private fun CategoryList(setup: CategorySetup, error: String?, onOpen: (Category) -> Unit, onCreate: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    val apps = setup.apps.groupBy { it.category.id }
    val count = setup.categories.size + 1
    SubScreenColumn {
        setup.categories.forEachIndexed { i, category ->
            GroupRow(
                category.shownLabel, groupShape(i, count),
                detail = categorySummary(apps[category.id].orEmpty()),
                leading = { CategoryBadge(category) },
                control = Modifier.clickable(role = Role.Button) { onOpen(category) },
            ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
        }
        if (adding) {
            CategoryNameField(tr("Create", "Vytvoriť"), shape = groupShape(count - 1, count), onCancel = { adding = false }, onConfirm = { name ->
                adding = false
                onCreate(name)
            })
        } else GroupRow(
            tr("Add category", "Pridať kategóriu"), groupShape(count - 1, count), icon = AppIcons.Add,
            control = Modifier.clickable(role = Role.Button) { adding = true },
        )
        ErrorText(error)
    }
}

/** One category's apps. Only the user's own category can be renamed or deleted. */
@Composable
private fun CategoryApps(
    category: Category,
    setup: CategorySetup,
    error: String?,
    onAdd: () -> Unit,
    onMove: (CategorizedApp, Category?) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val apps = setup.apps.filter { it.category.id == category.id }
    LazyColumn(
        contentPadding = PaddingValues(top = 14.dp, bottom = LocalBottomSpace.current),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (category.isCustom) item(key = "name") {
            if (renaming) {
                CategoryNameField(tr("Save", "Uložiť"), initial = category.label, onCancel = { renaming = false }, onConfirm = { name ->
                    renaming = false
                    onRename(name)
                })
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { renaming = true }) { Text(tr("Rename", "Premenovať")) }
                TextButton(onClick = { deleting = true }) { Text(tr("Delete", "Zmazať")) }
            }
        }
        item(key = "add") {
            GroupRow(
                tr("Add apps", "Pridať aplikácie"), groupShape(0, 1), Modifier.padding(bottom = 8.dp), icon = AppIcons.Add,
                control = Modifier.clickable(role = Role.Button, onClick = onAdd),
            )
        }
        item(key = "error") { ErrorText(error) }
        if (apps.isEmpty()) item(key = "none") {
            Text(categorySummary(apps), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(apps, key = { _, app -> app.pkg }) { i, app ->
            GroupRow(app.label, groupShape(i, apps.size), leading = { AppIcon(app.pkg, app.label, 32.dp) }) {
                MoveMenu(app, setup.categories) { onMove(app, it) }
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(tr("Delete ${category.label}?", "Zmazať ${category.label}?")) },
            text = { Text(tr("Its apps go back to their automatic category. Usage history isn't touched.", "Jej aplikácie sa vrátia do automatickej kategórie. História používania zostane nedotknutá.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    onDelete()
                }) { Text(tr("Delete category", "Zmazať kategóriu")) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(tr("Cancel", "Zrušiť")) } },
        )
    }
}

/** Puts [app] in another category, or back in its automatic one. */
@Composable
private fun MoveMenu(app: CategorizedApp, categories: List<Category>, onMove: (Category?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, Modifier.semantics { contentDescription = tr("Move ${app.label}", "Presunúť ${app.label}") }) { Text(tr("Move", "Presunúť")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (app.chosen != null) {
                DropdownMenuItem(
                    text = { Text(tr("Automatic", "Automaticky") + " (${app.automatic.shownLabel})") },
                    onClick = {
                        open = false
                        onMove(null)
                    },
                )
                HorizontalDivider()
            }
            categories.filter { it.id != app.category.id }.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.shownLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onMove(category)
                    },
                    leadingIcon = { CategoryBadge(category) },
                )
            }
        }
    }
}

/** Every app that isn't in the category yet, to tick several and add them at once. */
@Composable
private fun AppPicker(apps: List<CategorizedApp>, onAdd: (List<String>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // A list, so the ticks survive a rotation.
    var ticked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val found = apps.filter { it.label.matchesSearch(query) }
    // The space at the end already includes the keyboard, see LocalBottomSpace.
    Column(Modifier.fillMaxSize()) {
        SearchField(query, { query = it }, Modifier.padding(top = 14.dp, bottom = 8.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (found.isEmpty()) item(key = "none") { NoApps(query) }
            itemsIndexed(found, key = { _, app -> app.pkg }) { i, app ->
                val on = app.pkg in ticked
                GroupRow(
                    app.label, groupShape(i, found.size),
                    detail = app.category.shownLabel,
                    leading = { AppIcon(app.pkg, app.label, 32.dp) },
                    control = Modifier.toggleable(value = on, role = Role.Checkbox) { ticked = if (it) ticked + app.pkg else ticked - app.pkg },
                ) { Checkbox(checked = on, onCheckedChange = null) }
            }
        }
        Button(
            onClick = { onAdd(ticked) },
            enabled = ticked.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(bottom = LocalBottomSpace.current).heightIn(min = 56.dp),
        ) {
            Text(
                if (ticked.isEmpty()) tr("Pick apps to add", "Vyber aplikácie")
                else tr("Add ${ticked.size} ", "Pridať ${ticked.size} ") + plural(ticked.size, "app", "apps", "aplikáciu", "aplikácie", "aplikácií"),
            )
        }
    }
}

@Composable
internal fun ErrorText(error: String?) {
    if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}
