package dev.howard.colorosenhance.notifications

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import dev.howard.colorosenhance.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.notifications.NotificationFolders.*

private val fields = listOf(R.string.folder_all, R.string.folder_any, R.string.folder_rest, R.string.folder_app, R.string.folder_instance, R.string.folder_channel,
    R.string.folder_title, R.string.folder_body, R.string.folder_subtitle, R.string.folder_category, R.string.folder_silent, R.string.folder_ongoing, R.string.folder_progress, R.string.folder_buttons, R.string.folder_success, R.string.folder_clone, R.string.folder_day, R.string.folder_time)
private val operators = listOf(R.string.folder_equals, R.string.folder_contains, R.string.folder_starts, R.string.folder_ends, R.string.folder_not_empty)
private val textFields = setOf(Field.TITLE, Field.TEXT, Field.SUBTEXT)

@Composable
internal fun FolderEditor(modifier: Modifier, list: LazyListState, pages: FolderPages, index: Int, size: Int,
                          enabled: Boolean, problem: String?, move: (Int) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val folder = pages.draft
    val keep = pages.keep
    val existing = index >= 0 && !keep
    fun update(value: Folder) { pages.draft = value }
    FolderList(modifier, list) {
        if (!enabled && problem != null) item { FolderNote(problem, error = true) }
        if (!keep) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(folder.enabled(), { update(folder.updated(enabled = it)) },
                        stringResource(R.string.folder_enable), enabled = enabled)
                    TextField(folder.displayName(context), { update(folder.updated(name = it.take(40).dropLastWhile(Char::isHighSurrogate))) },
                        stringResource(R.string.folder_name), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                        singleLine = true, enabled = enabled)
                    if (folder.builtin() && folder.name() != BUILTIN.name()) {
                        TextButton(stringResource(R.string.folder_reset_name), {
                            update(folder.updated(name = BUILTIN.name()))
                        }, Modifier.padding(horizontal = 16.dp), enabled)
                    }
                    BasicComponent(stringResource(R.string.folder_glyph), iconDescription(folder), enabled = enabled,
                        onClick = pages::pickIcon, endActions = {
                            FolderIconPreview(folder)
                            Text("›", color = SettingsColors.onSurfaceVariantSummary)
                        })
                    SettingsChoice(stringResource(R.string.folder_summary), folderSummaries.map { stringResource(it) }, folder.summary().ordinal,
                        { update(folder.updated(summary = Summary.entries[it])) }, enabled = enabled)
                    SwitchPreference(folder.showWhenEmpty(), { update(folder.updated(showWhenEmpty = it)) },
                        stringResource(R.string.folder_show_when_empty), summary = stringResource(R.string.folder_show_when_empty_help),
                        enabled = enabled)
                }
            }
            if (folder.builtin()) item {
                if (enabled && problem != null) FolderNote(problem, error = true)
                FolderNote(stringResource(R.string.folder_built_in))
            }
        }
        if (!folder.builtin()) {
            item {
                SectionHeading(if (keep) stringResource(R.string.folder_exclude) else stringResource(R.string.folder_rules))
            }
            conditions(folder.rule(), emptyList(), pages, enabled)
            if (keep && folder.rule() != NONE) item {
                TextButton(stringResource(R.string.folder_clear_exclusions), { update(folder.updated(rule = NONE)) }, Modifier.fillMaxWidth(), enabled)
            }
            if (enabled && problem != null) item { FolderNote(problem) }
            if (!keep) item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(folder.includeNonClearable(), { update(folder.updated(includeNonClearable = it)) },
                        stringResource(R.string.folder_non_clearable), enabled = enabled, summary = stringResource(R.string.folder_non_clearable_help))
                }
            }
        }
        if (existing) {
            item { SectionHeading(stringResource(R.string.folder_manage)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(stringResource(R.string.folder_order), stringResource(R.string.folder_position, index + 1, size), bottomAction = {
                        AdaptiveButtonRow(Modifier.padding(bottom = 12.dp)) {
                            TextButton(stringResource(R.string.folder_up), { move(index - 1) }, enabled = enabled && !pages.dirty && index > 0)
                            TextButton(stringResource(R.string.folder_down), { move(index + 1) }, enabled = enabled && !pages.dirty && index < size - 1)
                        }
                    })
                    if (!folder.builtin()) {
                        BasicComponent(stringResource(R.string.folder_copy), stringResource(R.string.folder_copy_help), enabled = enabled && !pages.dirty && size < MAX_FOLDERS,
                            onClick = { pages.create(pages.revision, folder, resources.getString(R.string.folder_copy_name, folder.name().take(35))) })
                        BasicComponent(stringResource(R.string.folder_delete), enabled = enabled,
                            onClick = { pages.confirmation = FolderConfirmation.DELETE })
                    }
                }
            }
            if (pages.dirty) item { FolderNote(stringResource(R.string.folder_save_first)) }
        }
    }
}

private fun LazyListScope.conditions(rule: Rule, path: List<Int>, pages: FolderPages, enabled: Boolean) {
    val number = path.joinToString(".") { (it + 1).toString() }
    fun replace(target: List<Int>, next: Rule) {
        val current = pages.draft
        pages.draft = current.updated(rule = current.rule().replace(target, next))
    }
    fun change(next: Rule) = replace(path, next)
    item("condition:$number") {
        val options = Field.entries.filter { path.size < MAX_DEPTH || it != Field.ANY && it != Field.ALL }
        Card(Modifier.fillMaxWidth()) {
            SettingsChoice(if (path.isEmpty()) stringResource(R.string.folder_match) else stringResource(R.string.folder_condition, number), options.map { stringResource(fields[it.ordinal]) },
                options.indexOf(rule.field()), { index ->
                    val field = options[index]
                    if (field != rule.field()) change(Rule(field, Op.EQUALS, false, emptyList(),
                        if (field == Field.ALL || field == Field.ANY) rule.children() else emptyList()))
                }, enabled = enabled)
            if (!rule.group() && !rule.flag()) {
                if (rule.field() in textFields) SettingsChoice(stringResource(R.string.folder_operator), operators.map { stringResource(it) }, rule.op().ordinal, {
                    val op = Op.entries[it]
                    change(rule.updated(op = op, values = if (op == Op.PRESENT) emptyList() else rule.values()))
                }, enabled = enabled)
                if (rule.op() != Op.PRESENT) key(rule.field()) {
                    ConditionValues(rule, enabled, { pages.pick(path, rule) }, ::change)
                }
            }
            if (rule.field() != Field.ALWAYS) {
                SwitchPreference(rule.negative(), { change(rule.updated(negative = it)) }, stringResource(R.string.folder_negate), enabled = enabled,
                    summary = if (rule.negative()) stringResource(R.string.folder_negate_help) else null)
            }
            if (path.isNotEmpty()) BasicComponent(stringResource(R.string.folder_remove_condition, number), enabled = enabled, onClick = {
                val parent = path.dropLast(1)
                val group = parent.fold(pages.draft.rule()) { node, i -> node.children()[i] }
                replace(parent, group.updated(children = group.children().filterIndexed { i, _ -> i != path.last() }))
            })
        }
    }
    if (rule.group()) {
        rule.children().forEachIndexed { i, child -> conditions(child, path + i, pages, enabled) }
        item("add:$number") {
            TextButton(if (path.isEmpty()) stringResource(R.string.folder_add_condition) else stringResource(R.string.folder_subcondition, number), {
                change(rule.updated(children = rule.children() + Rule(Field.APP, Op.EQUALS, false, emptyList(), emptyList())))
            }, Modifier.fillMaxWidth(), enabled)
        }
    }
}

@Composable
private fun ConditionValues(rule: Rule, enabled: Boolean, pick: () -> Unit, update: (Rule) -> Unit) {
    val field = rule.field()
    val select = when (field) {
        Field.APP -> stringResource(R.string.folder_choose)
        Field.CHANNEL -> stringResource(R.string.folder_choose_channel)
        Field.INSTANCE -> stringResource(R.string.folder_choose_instance)
        else -> null
    }
    val label = when (field) {
        Field.APP -> stringResource(R.string.folder_package)
        Field.INSTANCE -> stringResource(R.string.folder_serial)
        Field.CHANNEL -> stringResource(R.string.folder_channel_id)
        Field.DAY -> stringResource(R.string.folder_week)
        Field.TIME -> stringResource(R.string.folder_range)
        Field.CATEGORY -> stringResource(R.string.folder_categories)
        else -> stringResource(R.string.folder_text)
    }
    fun values(input: String) = input.lines().map(String::trim).filter(String::isNotEmpty).distinct()
    val normalized = rule.values().joinToString("\n")
    var raw by rememberSaveable { mutableStateOf(normalized) }
    LaunchedEffect(normalized) { if (values(raw) != rule.values()) raw = normalized }
    if (select != null) BasicComponent(select, enabled = enabled, onClick = pick,
        endActions = { Text(stringResource(R.string.folder_selected, rule.values().size), color = SettingsColors.onSurfaceVariantSummary) })
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(raw, { raw = it; update(rule.updated(values = values(it))) }, label, Modifier.fillMaxWidth(), enabled = enabled)
        Text(if (field == Field.TIME) stringResource(R.string.folder_range_help) else stringResource(R.string.folder_values_help),
            color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
    }
}
