package dev.howard.colorosenhance

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.howard.colorosenhance.controlcenter.*
import dev.howard.colorosenhance.controlcenter.TileStyles.Style
import dev.howard.colorosenhance.icons.IconImport
import dev.howard.colorosenhance.navigation.NavigationAppearance
import dev.howard.colorosenhance.navigation.NavigationColorDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val GROUP = ControlCenterConfig.GROUP

private fun sizeName(context: Context, span: Int) = when (span) {
    11 -> "1×1"
    21 -> "2×1"
    22 -> "2×2"
    else -> context.getString(R.string.tile_all_sizes)
}

private fun title(context: Context, spec: String): String {
    if (spec.startsWith("custom(")) {
        val component = ComponentName.unflattenFromString(spec.drop(7).dropLast(1)) ?: return spec
        val pm = context.packageManager
        return runCatching { pm.getServiceInfo(component, 0).loadLabel(pm).toString().take(64) }
            .getOrDefault(component.shortClassName.substringAfterLast('.'))
    }
    return when (spec) {
        "rotation" -> context.getString(R.string.tile_rotation)
        "ringermode" -> context.getString(R.string.tile_ring)
        "screenrecord" -> context.getString(R.string.tile_record)
        "location" -> context.getString(R.string.tile_location)
        "vibration" -> context.getString(R.string.tile_vibration)
        "screenshot" -> context.getString(R.string.tile_screenshot)
        "nfc" -> "NFC"
        "lockscreen" -> context.getString(R.string.tile_lock)
        "superpowersave" -> context.getString(R.string.tile_power)
        "autoscreentemperature" -> context.getString(R.string.tile_natural)
        "clear" -> context.getString(R.string.tile_clean)
        "work" -> context.getString(R.string.tile_work)
        "mictoggle" -> context.getString(R.string.tile_mic)
        "cameratoggle" -> context.getString(R.string.tile_camera)
        "shutdown" -> context.getString(R.string.tile_shutdown)
        "multisystem" -> context.getString(R.string.tile_clone)
        "controls" -> context.getString(R.string.tile_controls)
        "inputmethod" -> context.getString(R.string.tile_input)
        else -> TileGlyph.match(spec)?.displayTitle(context) ?: spec
    }
}

private fun label(context: Context, source: String) = when {
    source.isEmpty() -> context.getString(R.string.tile_original)
    source.startsWith("@") -> context.getString(R.string.tile_imported)
    else -> TileGlyph.valueOf(source).displayTitle(context)
}

private fun Style.changed(idle: String = idle(), active: String = active(), offInk: String = colorOff(),
                          onInk: String = colorOn(), size: Int = scale(), animate: Boolean = motion()) =
    Style(idle, active, offInk, onInk, size, animate)

@Composable
internal fun TileIconPage(activity: MainActivity, controller: SettingsUiController, state: SettingsCoordinator.State,
                          modifier: Modifier, feedback: (String) -> Unit) {
    val store = remember(activity) { TileInventory.storage(activity) }
    fun current(): List<TileInventory.Entry> = TileInventory.read(store.getString(TileInventory.LIST, null))
    var inventory by remember { mutableStateOf(current()) }
    DisposableEffect(store) {
        val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> inventory = current() }
        store.registerOnSharedPreferenceChangeListener(watcher)
        inventory = current()
        onDispose { store.unregisterOnSharedPreferenceChangeListener(watcher) }
    }
    val styles = remember(state.revision()) { TileStyles.from(state.values()) }
    val enabled = state.values()[TileStyles.ENABLED] == true
    val master = state.values()["enabled"] == true
    val saved = styles.rules().keys.map { it.spec() }.toSet()
    val present = inventory.map { it.spec() }.toSet()
    val detached = saved - present
    val names by produceState(emptyMap<String,String>(), present, detached) {
        value = withContext(Dispatchers.IO) { (present + detached).associateWith { title(activity, it) } }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var changedOnly by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val matches = inventory.map { it.spec() }.filter { TileGlyph.match(it) != null && it !in saved }
    fun save(next: TileStyles) {
        val raw = next.encode()
        if (raw.length > TileStyles.MAX_LENGTH) {
            Toast.makeText(activity, activity.getString(R.string.tile_limit), Toast.LENGTH_LONG).show()
        } else feedback(controller.put(GROUP, TileStyles.KEY, raw, state.revision()))
    }
    val visible = inventory + detached.map { TileInventory.Entry(it, 11, 7, false) }
    val groups = visible.filter {
        (!changedOnly || it.spec() in saved) && (it.spec().contains(query, true) || names[it.spec()]?.contains(query, true) == true)
    }.groupBy { when {
        it.spec() in detached -> activity.getString(R.string.tile_detached)
        it.personal() -> activity.getString(R.string.tile_personal)
        else -> activity.getString(R.string.tile_other)
    } }
    val scope = rememberCoroutineScope()
    var pendingId by rememberSaveable { mutableStateOf("") }
    var pendingSpan by rememberSaveable { mutableIntStateOf(0) }
    var pendingActive by rememberSaveable { mutableStateOf(false) }
    var pendingRevision by rememberSaveable { mutableLongStateOf(-1L) }
    var importing by remember { mutableStateOf(false) }
    val writable = state.writable() && !importing
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || pendingId.isEmpty()) return@rememberLauncherForActivityResult
        if (pendingRevision != state.revision()) { feedback("conflict"); return@rememberLauncherForActivityResult }
        val key = TileStyles.Key(pendingId, pendingSpan)
        val before = styles.resolve(pendingId, pendingSpan)
        val active = pendingActive
        pendingId = ""
        importing = true
        scope.launch {
            try {
                val image = withContext(Dispatchers.IO) {
                    activity.contentResolver.openInputStream(uri)?.use { IconImport.read(it, true) }
                } ?: error(activity.getString(R.string.tile_invalid))
                val source = "@" + image.encoded()
                val next = if (active) before.changed(active = source) else before.changed(idle = source)
                save(styles.edit(key, next))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Toast.makeText(activity,activity.getString(R.string.tile_failed),Toast.LENGTH_LONG).show()
            } finally { importing = false }
        }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter,
        32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                if (!master) SwitchPreference(false, { feedback(controller.toggle(GROUP,"enabled",it)) },
                    activity.getString(R.string.tile_enable), enabled = writable)
                SwitchPreference(enabled, { feedback(controller.toggle(GROUP,TileStyles.ENABLED,it)) },
                    activity.getString(R.string.tile_custom), enabled = master && writable,
                    summary = activity.getString(R.string.tile_refresh))
                TilePresetActions(matches.size, saved.size, writable,
                    apply = { confirm = "preset" }, reset = { confirm = "clear" })
            }
        }
        if (inventory.isEmpty()) item {
            Text(activity.getString(R.string.tile_empty), Modifier.padding(10.dp),
                color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        if (visible.isNotEmpty()) item {
            SettingsSearchBar(query, { query = it }, stringResource(R.string.tile_search))
            SwitchPreference(changedOnly, { changedOnly = it }, stringResource(R.string.tile_modified_only))
            if (groups.isEmpty()) Text(stringResource(R.string.tile_no_match), Modifier.padding(12.dp))
        }
        groups.forEach { (section, rows) ->
            item { Text(section, Modifier.padding(start = 12.dp, top = 6.dp), color = SettingsColors.primary, fontSize = 14.sp) }
            items(rows, key = { it.spec() }) { entry ->
                val id = entry.spec()
                val active = id in present
                val applied = styles.resolve(id, if (active) entry.span() else 0)
                val summary = buildList {
                    if (active) add(sizeName(activity, entry.span()))
                    add(label(activity, applied.idle()))
                    if (applied.active().isNotEmpty()) add(activity.getString(R.string.tile_on, label(activity, applied.active())))
                    if (id in saved && applied == Style.STOCK) add(activity.getString(R.string.tile_separate))
                }.joinToString("  ·  ")
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(names[id] ?: id, summary,
                        startAction = if (applied.idle().isNotEmpty()) ({ Sample(id, applied, false, 32) }) else null,
                        endActions = { SettingsIcon("expand", null, Modifier.size(20.dp).rotate(if (editing == id) 180f else 0f)) },
                        onClick = { editing = if (editing == id) "" else id })
                    if (editing == id) {
                        if (id.startsWith("custom(")) Text(id.drop(7).dropLast(1), Modifier.padding(horizontal = 16.dp),
                            fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
                        TileOptions(entry, styles, writable, { key, value -> save(styles.edit(key, value)) }) { span, on ->
                            pendingId = id
                            pendingSpan = span
                            pendingActive = on
                            pendingRevision = state.revision()
                            picker.launch(arrayOf("image/png","image/svg+xml","image/webp","image/jpeg"))
                        }
                    }
                }
            }
        }
    }
    if (confirm.isNotEmpty()) {
        val preset = confirm == "preset"
        val dismiss = { confirm = "" }
        WindowDialog(true, if (preset) stringResource(R.string.tile_apply_icons) else stringResource(R.string.tile_reset_all), dismiss) {
            TileConfirmation(preset, matches.map { names[it] ?: it }, saved.size, writable, dismiss) {
                dismiss()
                save(if (preset) styles.preset(matches) else TileStyles.EMPTY)
            }
        }
    }
}

@Composable
internal fun TilePresetActions(available: Int, modified: Int, enabled: Boolean, apply: () -> Unit, reset: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.tile_available, available), color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
            Text(stringResource(R.string.tile_modified, modified), color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        AdaptiveButtonRow {
            TextButton(stringResource(R.string.tile_preset), apply, enabled = enabled && available > 0)
            TextButton(stringResource(R.string.tile_restore_all), reset, enabled = enabled && modified > 0)
        }
    }
}

@Composable
internal fun TileConfirmation(preset: Boolean, names: List<String>, modified: Int, enabled: Boolean,
                              dismiss: () -> Unit, confirm: () -> Unit) {
    val count = if (preset) names.size else modified
    SettingsDialogBody(limit = 420.dp, gap = 20.dp) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (preset) {
                Text(pluralStringResource(R.plurals.tile_update_count, count, count))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { name ->
                        Text(name, Modifier.background(SettingsColors.control, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 14.sp)
                    }
                }
                Text(stringResource(R.string.tile_system_colors),
                    color = SettingsColors.onSurfaceVariantSummary, fontSize = 14.sp)
            } else {
                Text(pluralStringResource(R.plurals.tile_reset_count, count, count))
                Text(stringResource(R.string.tile_clear_help),
                    color = SettingsColors.onSurfaceVariantSummary, fontSize = 14.sp)
            }
        }
        AdaptiveButtonRow {
            TextButton(stringResource(R.string.cancel), dismiss)
            TextButton(if (preset) stringResource(R.string.tile_apply) else stringResource(R.string.tile_restore), confirm, enabled = enabled && count > 0)
        }
    }
}

@Composable
private fun TileOptions(entry: TileInventory.Entry, settings: TileStyles, enabled: Boolean,
                        save: (TileStyles.Key, Style?) -> Unit, pickImage: (Int, Boolean) -> Unit) {
    val id = entry.spec()
    val sizes = listOf(0,11,21,22).filter { it == 0 || entry.sizes() and TileInventory.bit(it) != 0 ||
            settings.rules().containsKey(TileStyles.Key(id,it)) }
    var span by rememberSaveable(id) { mutableIntStateOf(0) }
    val size = span.takeIf { it in sizes } ?: 0
    val key = TileStyles.Key(id, size)
    val style = settings.resolve(id, size)
    var showGlyphs by remember { mutableStateOf<Boolean?>(null) }
    var showColor by remember { mutableStateOf<Boolean?>(null) }
    var active by remember { mutableStateOf(false) }
    val owning = key in settings.rules()
    val context = LocalContext.current
    val widths = sizes.map { sizeName(context, it) }
    var scale by remember(key,style) { mutableFloatStateOf(style.scale().toFloat()) }
    fun commit(next: Style) { if (enabled) save(key, next) }
    fun tint(on: Boolean, color: String) {
        commit(if (on) style.changed(onInk = color) else style.changed(offInk = color))
    }
    SettingsChoice(stringResource(R.string.tile_size),widths,sizes.indexOf(size),{ span = sizes[it] }, enabled = enabled,
        summary = if (size != 0 && !owning) stringResource(R.string.tile_inherits) else null)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Sample(id,style.changed(size = scale.toInt()),active,54)
        TextButton(if (active) stringResource(R.string.tile_preview_off) else stringResource(R.string.tile_preview_on), { active = !active })
        if (size != 0 && !owning) Text(stringResource(R.string.tile_inherited), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
    }
    for (on in listOf(false,true)) {
        val current = if (on) style.active() else style.idle()
        val ink = style.color(on)
        BasicComponent(stringResource(if (on) R.string.tile_active_icon else R.string.tile_inactive_icon), if (on && current.isEmpty()) stringResource(R.string.tile_same) else label(context, current),
            enabled = enabled, onClick = { showGlyphs = on },
            endActions = { TextButton(stringResource(R.string.tile_import), { pickImage(size,on) }, enabled = enabled) })
        if (style.source(on).isNotEmpty()) {
            val imported = style.source(on).startsWith("@")
            val choices = listOf("system", if (imported) "original" else "ios", "custom")
            val colorIndex = if (ink.startsWith("#")) 2 else choices.indexOf(ink).coerceAtLeast(0)
            SettingsChoice(stringResource(if (on) R.string.tile_active_color else R.string.tile_inactive_color),listOf(stringResource(R.string.appearance_follow_system), if (imported) stringResource(R.string.tile_image_color) else stringResource(R.string.tile_ios_color),
                if (colorIndex == 2) stringResource(R.string.tile_tint, ink) else stringResource(R.string.tile_custom_color)), colorIndex, {
                if (it == 2) showColor = on else tint(on,choices[it])
            },enabled = enabled)
            if (colorIndex == 2) TextButton(stringResource(if (on) R.string.tile_edit_active else R.string.tile_edit_inactive), { showColor = on }, Modifier.padding(start = 10.dp), enabled)
        }
    }
    if (style != Style.STOCK) {
        SwitchPreference(style.motion(),{ commit(style.changed(animate = it)) },stringResource(R.string.tile_motion),enabled = enabled)
        Text(stringResource(R.string.tile_scale, scale.toInt()), Modifier.padding(horizontal = 16.dp))
        Slider(scale,{ scale = it },Modifier.fillMaxWidth().padding(horizontal = 18.dp),enabled,
            60f..140f,79) { commit(style.changed(size = scale.toInt())) }
    }
    AdaptiveButtonRow(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (size != 0) TextButton(stringResource(R.string.tile_original), { commit(Style.STOCK) }, enabled = enabled)
        TextButton(if (size == 0) stringResource(R.string.tile_reset_shared) else stringResource(R.string.tile_inherit),
            { save(key,null) }, enabled = enabled && owning)
    }
    showGlyphs?.let { on ->
        val dismiss = { showGlyphs = null }
        WindowDialog(true, if (on) stringResource(R.string.tile_active_icon) else stringResource(R.string.tile_inactive_icon), dismiss) {
            TileGlyphPicker(id, on, style.source(on), enabled, dismiss) { glyph ->
                val ink = if (style.color(on) == "original") "system" else style.color(on)
                commit(when {
                    glyph == null && on -> style.changed(active = "", onInk = style.colorOff())
                    glyph == null -> style.changed(idle = "", offInk = "system")
                    on -> style.changed(active = glyph.name, onInk = ink)
                    else -> style.changed(idle = glyph.name, offInk = ink)
                })
                dismiss()
            }
        }
    }
    showColor?.let { on ->
        NavigationColorDialog(NavigationAppearance.ColorOption("tile_icon", if (on) stringResource(R.string.tile_active_color) else stringResource(R.string.tile_inactive_color)),
            style.color(on).takeIf { it.startsWith("#") } ?: "", {showColor=null}) {
            tint(on,it.ifEmpty { "system" })
            showColor=null
        }
    }
}

@Composable
internal fun TileGlyphPicker(id: String, active: Boolean, source: String, enabled: Boolean,
                             dismiss: () -> Unit, select: (TileGlyph?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val term = query.trim()
    val context = LocalContext.current
    val results = TileGlyph.entries.filter { it.displayTitle(context).contains(term, true) || it.title.contains(term, true) || it.name.contains(term, true) }
    val cellWidth = maxOf(104.dp, with(LocalDensity.current) { 96.sp.toDp() })
    SettingsDialogBody(limit = 540.dp, gap = 16.dp) {
        TextField(query, { query = it }, stringResource(R.string.tile_search_icons), Modifier.fillMaxWidth(), singleLine = true)
        if (results.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 96.dp),
                contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.tile_no_icons), color = SettingsColors.onSurfaceVariantSummary)
            }
        } else {
            LazyVerticalGrid(GridCells.Adaptive(cellWidth), Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 382.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.name }) { glyph ->
                    val selected = glyph.name == source
                    val shape = RoundedCornerShape(16.dp)
                    val highlight = if (selected) Modifier.background(SettingsColors.primary.copy(alpha = .10f))
                        .border(1.dp, SettingsColors.primary, shape) else Modifier
                    Column(Modifier.clip(shape).then(highlight)
                        .selectable(selected, enabled = enabled, role = Role.Button) { select(glyph) }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Sample(id, Style.preset(glyph), active, 42)
                        BasicText(glyph.displayTitle(context), style = TextStyle(fontSize = 13.sp, lineHeight = 17.sp,
                            textAlign = TextAlign.Center, color = if (selected) SettingsColors.primary else SettingsColors.onSurface))
                    }
                }
            }
        }
        AdaptiveButtonRow {
            TextButton(stringResource(R.string.cancel), dismiss)
            TextButton(if (active) stringResource(R.string.tile_use_idle) else stringResource(R.string.tile_original), { select(null) }, enabled = enabled)
        }
    }
}

@Composable
private fun Sample(id: String, style: Style, active: Boolean, edge: Int) {
    val context = LocalContext.current
    val source = style.source(active)
    val night = isSystemInDarkTheme()
    val ink = SettingsColors.onSurface.toArgb()
    val art by produceState<TileArtwork?>(null,source) {
        value = null
        if (source.isNotEmpty()) value = withContext(Dispatchers.IO) {
            runCatching { TileArtwork.load(context.applicationInfo.sourceDir,source) }.getOrNull()
        }
    }
    val face = art?.face(id,style,active,night)
    val previous = remember(id,style) { arrayOfNulls<TileArtwork.Face>(1) }
    val drawing = remember(face) {
        face?.drawable(if (style.motion()) previous[0] else null)
    }
    SideEffect { if (face != null) previous[0] = face }
    Box(Modifier.size(edge.dp).background(if (face?.system() == false) Color(0xff394352)
            else SettingsColors.onSurface.copy(alpha = .09f), CircleShape),contentAlignment = Alignment.Center) {
        if (drawing != null) AndroidView(factory = { ImageView(it) },
            modifier = Modifier.fillMaxSize(.68f), update = { view ->
                if (drawing !== view.drawable) view.setImageDrawable(drawing)
                view.imageTintList = ColorStateList.valueOf(ink)
            })
        else if (source.isEmpty()) Text(stringResource(R.string.tile_stock),fontSize = 12.sp)
    }
}
