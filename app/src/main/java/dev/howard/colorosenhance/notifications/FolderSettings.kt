package dev.howard.colorosenhance.notifications

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import dev.howard.colorosenhance.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.notifications.NotificationFolders.*
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Scaffold

internal val folderSummaries = listOf(R.string.folder_small_icons, R.string.folder_unique_icons, R.string.folder_notification_count, R.string.folder_app_count)

@Composable
internal fun FolderList(modifier: Modifier, state: LazyListState = rememberLazyListState(),
                        content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.navigationBarsPadding().imePadding(), state = state,
        contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun FolderNote(text: String, error: Boolean = false) {
    Text(text, Modifier.padding(horizontal = 12.dp),
        color = if (error) SettingsColors.error else SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
}

@Composable
private fun FolderLink(title: String, summary: String? = null, enabled: Boolean = true, open: () -> Unit) {
    BasicComponent(title, summary, enabled = enabled, onClick = open,
        endActions = { Text("›", color = SettingsColors.onSurfaceVariantSummary) })
}

@Composable
internal fun FolderSettings(state: SettingsCoordinator.State, pages: FolderPages, exit: () -> Unit,
                            restartMenu: @Composable () -> Unit, commit: (NotificationFolders, Long) -> Boolean) {
    val config = remember(state.revision()) { NotificationFolders.from(state.values()) }
    val rows = config.folders()
    val writable = state.writable() && state.revision() >= 0
    val existing = rows.indexOfFirst { it.id() == pages.draft.id() }
    val conflict = state.revision() != pages.revision
    val problem = if (pages.page != FolderPage.EDIT) null else when {
        conflict -> stringResource(R.string.folder_conflict)
        !writable -> stringResource(R.string.folder_read_only)
        else -> pages.problem()?.let { stringResource(it) }
    }
    val picker = pages.selection
    val title = when (pages.page) {
        FolderPage.HOME -> stringResource(R.string.page_folders)
        FolderPage.SIDEBAR -> stringResource(R.string.folder_sidebar)
        FolderPage.PREVIEW -> stringResource(R.string.folder_preview)
        FolderPage.ICON -> stringResource(R.string.folder_glyph)
        FolderPage.EDIT -> when {
            pages.keep -> stringResource(R.string.folder_keep)
            existing < 0 -> stringResource(R.string.folder_new)
            else -> stringResource(R.string.folder_edit)
        }
        FolderPage.PICKER -> when (picker?.rule?.field()) {
            Field.CHANNEL -> stringResource(R.string.folder_channels)
            Field.INSTANCE -> stringResource(R.string.folder_choose_instance)
            else -> stringResource(R.string.folder_choose)
        }
    }
    fun back() = pages.back(exit)
    fun save(list: List<Folder> = rows, rail: Boolean = config.rail(), sidebar: Sidebar = config.sidebar()): Boolean =
        writable && commit(NotificationFolders(rail, list, config.keep(), sidebar), state.revision())
    fun move(from: Int, to: Int): Boolean {
        if (from !in rows.indices || to !in rows.indices || to == from) return false
        return save(rows.toMutableList().apply { add(to, removeAt(from)) })
    }
    BackHandler(enabled = pages.page != FolderPage.HOME) { back() }
    val home = rememberLazyListState()
    val edit = key(pages.original.id()) { rememberLazyListState() }
    val selecting = pages.page == FolderPage.PICKER
    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = SettingsColors.surface,
        contentWindowInsets = settingsPageSideInsets(), topBar = {
            val gutter = if (selecting) SettingsAppListGutter else SettingsPageGutter
            SettingsToolbar(title, ::back, gutter) {
                val action = if (LocalMaterialSettings.current) Modifier.padding(end = 6.dp)
                    else Modifier.padding(end = gutter, top = 4.dp, bottom = 4.dp)
                when (pages.page) {
                    FolderPage.EDIT -> TextButton(stringResource(R.string.save), {
                        if (problem == null && commit(pages.merged(config), pages.revision)) pages.page = FolderPage.HOME
                    }, action, enabled = problem == null)
                    FolderPage.PICKER -> TextButton(stringResource(R.string.folder_confirm), pages::acceptSelection, action, enabled = !conflict && writable)
                    FolderPage.ICON -> TextButton(stringResource(R.string.folder_confirm), pages::acceptIcon, action,
                        enabled = !conflict && writable && !pages.importing)
                    FolderPage.HOME, FolderPage.SIDEBAR -> restartMenu()
                    FolderPage.PREVIEW -> Unit
                }
            }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.revision() < 0) Box(Modifier.align(Alignment.Center)) { SettingsProgress() }
            else SettingsTabTransition(pages.page, { it.ordinal }) { page ->
                val modifier = Modifier.fillMaxSize()
                when (page) {
                    FolderPage.HOME -> FolderHome(modifier, home, config, writable, pages, state.revision(),
                        { save(rail = it) }, { index, value ->
                            save(rows.toMutableList().apply { set(index, rows[index].updated(enabled = value)) })
                        }, ::move)
                    FolderPage.SIDEBAR -> SidebarPage(modifier, config.sidebar(), writable) { save(sidebar = it) }
                    FolderPage.PREVIEW -> FolderPreview(modifier, config.rail())
                    FolderPage.EDIT -> FolderEditor(modifier, edit, pages, existing, rows.size, writable && !conflict, problem) { to ->
                        if (move(existing, to)) pages.page = FolderPage.HOME
                    }
                    FolderPage.PICKER -> if (picker != null) FolderPicker(modifier, picker)
                    FolderPage.ICON -> FolderIconPage(modifier, pages, writable && !conflict, conflict)
                }
            }
        }
    }
    pages.confirmation?.let { action ->
        val delete = action == FolderConfirmation.DELETE
        val dismiss = { pages.confirmation = null }
        WindowDialog(true, if (delete) stringResource(R.string.folder_delete_confirm, pages.original.name()) else stringResource(R.string.folder_discard_confirm), dismiss,
            if (delete) stringResource(R.string.folder_delete_help) else stringResource(R.string.folder_discard_help)) {
            AdaptiveButtonRow(Modifier.padding(top = 16.dp)) {
                TextButton(if (delete) stringResource(R.string.cancel) else stringResource(R.string.folder_continue), dismiss)
                TextButton(if (delete) stringResource(R.string.folder_remove) else stringResource(R.string.folder_discard), {
                    dismiss()
                    if (!delete || !conflict && writable && save(rows.filterNot { it.id() == pages.original.id() }))
                        pages.page = FolderPage.HOME
                }, enabled = !delete || !conflict && writable)
            }
        }
    }
}

@Composable
private fun FolderHome(modifier: Modifier, list: LazyListState, config: NotificationFolders, writable: Boolean,
                       pages: FolderPages, revision: Long, setRail: (Boolean) -> Unit,
                       toggle: (Int, Boolean) -> Unit, move: (Int, Int) -> Boolean) {
    val folders = config.folders()
    FolderList(modifier, list) {
        item("entry") {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice(stringResource(R.string.folder_entry), listOf(stringResource(R.string.folder_end), stringResource(R.string.folder_left)), if (config.rail()) 1 else 0,
                    { setRail(it == 1) }, enabled = writable)
                if (config.rail()) FolderLink(stringResource(R.string.folder_sidebar), stringResource(R.string.folder_sidebar_help)) { pages.page = FolderPage.SIDEBAR }
                FolderLink(stringResource(R.string.folder_preview), stringResource(R.string.folder_preview_help)) { pages.page = FolderPage.PREVIEW }
            }
        }
        item("exclude") {
            Card(Modifier.fillMaxWidth()) {
                FolderLink(stringResource(R.string.folder_keep), if (config.keep() == NONE) stringResource(R.string.folder_exclude_help) else stringResource(R.string.folder_excluded), writable) {
                    pages.edit(Folder(KEEP, KEEP, "", true, Summary.COUNT, config.keep()), revision)
                }
            }
        }
        item("order") { SectionHeading(stringResource(R.string.folder_list)) }
        item("add") {
            Card(Modifier.fillMaxWidth()) {
                FolderLink(stringResource(R.string.folder_new), if (folders.size >= MAX_FOLDERS) stringResource(R.string.folder_limit, MAX_FOLDERS) else null,
                    writable && folders.size < MAX_FOLDERS) { pages.create(revision) }
            }
        }
        itemsIndexed(folders, key = { _, folder -> "folder:${folder.id()}" }) { i, folder ->
            var offset by remember { mutableFloatStateOf(0f) }
            val dragging = offset != 0f
            fun target(): Int {
                val info = list.layoutInfo.visibleItemsInfo
                val row = info.firstOrNull { it.key == "folder:${folder.id()}" } ?: return i
                val center = row.offset + row.size / 2 + offset
                val nearest = info.filter { it.key.toString().startsWith("folder:") }
                    .minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - center) } ?: return i
                return (i + nearest.index - row.index).coerceIn(folders.indices)
            }
            val context = LocalContext.current
            val resources = LocalResources.current
            val name = folder.displayName(context)
            val summary = when {
                dragging -> stringResource(R.string.folder_move, target() + 1)
                folder.builtin() -> stringResource(R.string.folder_originals)
                else -> stringResource(folderSummaries[folder.summary().ordinal])
            }
            Card(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f).offset { IntOffset(0, offset.roundToInt()) }) {
                BasicComponent(name, summary, enabled = writable, onClick = { pages.edit(folder, revision) },
                    modifier = Modifier.semantics {
                        if (writable) customActions = buildList {
                            if (i > 0) add(CustomAccessibilityAction(resources.getString(R.string.folder_up)) { move(i, i-1) })
                            if (i < folders.lastIndex) add(CustomAccessibilityAction(resources.getString(R.string.folder_down)) { move(i, i+1) })
                        }
                    },
                    startAction = {
                        Box(Modifier.size(44.dp).pointerInput(i, revision, writable) {
                            if (writable) detectDragGestures(onDragCancel = { offset = 0f }, onDragEnd = {
                                val to = target()
                                offset = 0f
                                move(i, to)
                            }) { change, delta -> change.consume(); offset += delta.y }
                        }, contentAlignment = Alignment.Center) {
                            SettingsIcon("drag_handle", stringResource(R.string.folder_drag))
                        }
                    },
                    endActions = {
                        if (config.rail()) FolderIconPreview(folder)
                        SwitchHeader(folder.enabled(), { toggle(i,it) }, writable,
                            Modifier.heightIn(min = 48.dp).semantics { contentDescription = resources.getString(R.string.folder_toggle, name) }) { }
                    })
            }
        }
        item("tip") {
            FolderNote(stringResource(R.string.folder_tip))
        }
    }
}

private fun Sidebar.updated(protect: Boolean = protectBack(), live: Boolean = live(), edge: Boolean = edge(),
                            width: Int = widthDp(), pull: Boolean = pull(),
                            portrait: Placement = portrait(), landscape: Placement = landscape(), liquid: Boolean = liquid(),
                            rows: Int = portraitRows()) =
    Sidebar(protect, live, edge, width, pull, portrait, landscape,
        if (liquid) NotificationFolders.Style.LIQUID else NotificationFolders.Style.CLASSIC, rows)

@Composable
private fun SidebarPage(modifier: Modifier, s: Sidebar, enabled: Boolean, save: (Sidebar) -> Unit) {
    var orientation by rememberSaveable { mutableIntStateOf(0) }
    val wide = orientation == 1
    val p = if (wide) s.landscape() else s.portrait()
    fun applyPosition(value: Placement) = save(if (wide) s.updated(landscape = value) else s.updated(portrait = value))
    FolderList(modifier) {
        item {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice(stringResource(R.string.folder_style), listOf(stringResource(R.string.folder_classic), stringResource(R.string.folder_liquid)), if (s.liquid()) 1 else 0,
                    { save(s.updated(liquid = it == 1)) }, enabled = enabled)
                SwitchPreference(s.protectBack(), { save(s.updated(protect = it)) }, stringResource(R.string.folder_protect),
                    summary = stringResource(R.string.folder_protect_help), enabled = enabled)
                SwitchPreference(s.live(), { save(s.updated(live = it)) }, stringResource(R.string.folder_live),
                    summary = stringResource(R.string.folder_live_help), enabled = enabled)
                SwitchPreference(s.pull(), { save(s.updated(pull = it)) }, stringResource(R.string.folder_pull),
                    summary = stringResource(R.string.folder_pull_help), enabled = enabled)
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                SwitchPreference(s.edge(), { save(s.updated(edge = it)) }, stringResource(R.string.folder_edge),
                    summary = stringResource(R.string.folder_edge_help), enabled = enabled)
                if (s.edge()) NumberSetting(stringResource(R.string.folder_width), s.widthDp(),
                    NumberScale(Sidebar.MIN_WIDTH..Sidebar.MAX_WIDTH, Sidebar.DEFAULT.widthDp(), "dp"), enabled) { value, done ->
                    if (done && value != s.widthDp()) save(s.updated(width = value))
                }
            }
        }
        item { SectionHeading(stringResource(R.string.folder_layout)) }
        item {
            SettingsTabs(listOf(stringResource(R.string.folder_portrait), stringResource(R.string.folder_landscape)), orientation, { orientation = it }, Modifier.fillMaxWidth())
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                key(orientation) {
                    if (!wide) NumberSetting(stringResource(R.string.folder_rows), s.portraitRows(),
                        NumberScale(Sidebar.MIN_ROWS..Sidebar.MAX_ROWS, Sidebar.DEFAULT_ROWS, stringResource(R.string.folder_row_unit)), enabled,
                        summary = stringResource(R.string.folder_rows_help)) { rows, done ->
                        if (done && rows != s.portraitRows()) save(s.updated(rows = rows))
                    }
                    NumberSetting(stringResource(R.string.folder_x), p.x(), NumberScale(-Placement.MAX_X..Placement.MAX_X, 0, "dp", showPlus = true),
                        enabled, summary = stringResource(R.string.folder_x_help)) { x, done ->
                        if (done && x != p.x()) applyPosition(Placement(x, p.y()))
                    }
                    NumberSetting(stringResource(R.string.folder_y), p.y(), NumberScale(-Placement.MAX_Y..Placement.MAX_Y, 0, "dp", showPlus = true),
                        enabled, summary = stringResource(R.string.folder_y_help)) { y, done ->
                        if (done && y != p.y()) applyPosition(Placement(p.x(), y))
                    }
                }
                BasicComponent(if (wide) stringResource(R.string.folder_reset_landscape) else stringResource(R.string.folder_reset_portrait), enabled = enabled && p != Placement.ZERO,
                    onClick = { applyPosition(Placement.ZERO) })
            }
        }
        item {
            FolderNote(if (wide) stringResource(R.string.folder_wide_help)
                else stringResource(R.string.folder_narrow_help))
        }
    }
}
