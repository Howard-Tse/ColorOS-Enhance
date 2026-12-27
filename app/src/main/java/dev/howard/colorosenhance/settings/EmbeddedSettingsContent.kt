package dev.howard.colorosenhance.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.view.Menu
import android.view.MenuItem
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.howard.colorosenhance.BasicComponent
import dev.howard.colorosenhance.LocalizedText
import dev.howard.colorosenhance.Card
import dev.howard.colorosenhance.SectionHeading
import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.navigation.NavigationFollowModule
import dev.howard.colorosenhance.SettingsChoice
import dev.howard.colorosenhance.SettingsColors
import dev.howard.colorosenhance.SettingsPresentation
import dev.howard.colorosenhance.GlassSwitch
import dev.howard.colorosenhance.TileLayoutSheet
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles
import dev.howard.colorosenhance.SettingsTabHeader
import dev.howard.colorosenhance.SettingsTabTransition
import dev.howard.colorosenhance.NumberScale
import dev.howard.colorosenhance.SettingsRestartMenu
import dev.howard.colorosenhance.ScopeRestarter
import dev.howard.colorosenhance.SettingsConfirmation
import dev.howard.colorosenhance.WindowDialog
import dev.howard.colorosenhance.icons.IconOrder
import dev.howard.colorosenhance.icons.IconOrderContent
import dev.howard.colorosenhance.SettingsProgress
import dev.howard.colorosenhance.SettingsTheme
import dev.howard.colorosenhance.SimPinDialog
import dev.howard.colorosenhance.NumberSlider
import dev.howard.colorosenhance.SwitchPreference
import dev.howard.colorosenhance.Text
import dev.howard.colorosenhance.navigation.NavigationAppearance
import dev.howard.colorosenhance.navigation.NavigationColorDialog
import dev.howard.colorosenhance.notifications.NotificationApplicationDetail
import dev.howard.colorosenhance.notifications.NotificationApplicationList
import dev.howard.colorosenhance.notifications.NotificationSelectionDialog
import dev.howard.colorosenhance.notifications.NotificationCloudRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Renders the host preference model without taking over the activity, back stack or bridge. */
internal class EmbeddedSettingsContent private constructor(
    private val hostList: ViewGroup,
    private val parent: FrameLayout,
    private val compose: ComposeView,
    private val owner: ContentOwner
) {
    data class Row(
        val key: String,
        val title: String,
        val summary: String?,
        val tip: String?,
        val enabled: Boolean,
        val checked: Boolean?,
        val click: Runnable?,
        val number: NativeNumberRow?,
        val numberState: NativeNumberRow.State?,
        val choice: Choice?
    )
    data class Choice(val options: List<String>, val selected: Int, val choose: java.util.function.IntConsumer)
    data class Group(val key: String, val title: String?, val rows: List<Row>)
    private data class AppPicker(val target: String?, val rules: NotificationCloudRules, val writable: Boolean,
                                 val open: java.util.function.Consumer<String>, val save: java.util.function.Consumer<NotificationCloudRules>)

    private data class OrderEditor(val current: IconOrder, val slots: List<String>, val revision: Long,
                                   val writable: Boolean, val save: java.util.function.Consumer<String>)
    private data class HandleColor(val option: NavigationAppearance.ColorOption, val value: String,
                                   val save: java.util.function.Consumer<String>)
    private data class PinEditor(val slot: Int, val action: String,
                                val save: java.util.function.BiConsumer<String, String>)

    private var orderEditor by mutableStateOf<OrderEditor?>(null)
    private var groups by mutableStateOf<List<Group>>(emptyList())
    private var appPicker by mutableStateOf<AppPicker?>(null)
    private var selection by mutableStateOf<Pair<NotificationCloudRules, java.util.function.Consumer<String>>?>(null)
    private var handleColor by mutableStateOf<HandleColor?>(null)
    private var pinEditor by mutableStateOf<PinEditor?>(null)
    private var layoutMenu by mutableStateOf<Pair<List<FreeTileProfiles.Action>, java.util.function.Consumer<FreeTileProfiles.Action>>?>(null)
    private var style by mutableStateOf(SettingsPresentation.MIUIX)
    private var systemAccent by mutableStateOf(true)
    private var accent by mutableIntStateOf(0)
    private var selected by mutableIntStateOf(0)
    private var restartAction by mutableStateOf<java.util.function.Consumer<ScopeRestarter.Action>?>(null)
    private var restartEnabled by mutableStateOf(false)
    private var pendingRestart by mutableStateOf<ScopeRestarter.Action?>(null)
    private var toolbarMenu: Menu? = null
    private var toolbarButton: ComposeView? = null
    private var restartInToolbar by mutableStateOf(false)
    private val originalVisibility = hostList.visibility
    private val dark = hostList.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    val view: ViewGroup get() = compose

    fun chooseNotificationApps(rules: NotificationCloudRules, save: java.util.function.Consumer<String>) {
        selection = rules to save
    }

    fun editNavigationColor(option: NavigationAppearance.ColorOption, value: String,
                            save: java.util.function.Consumer<String>) {
        handleColor = HandleColor(option, value, save)
    }

    fun editSimPin(slot: Int, action: String, save: java.util.function.BiConsumer<String, String>) {
        pinEditor = PinEditor(slot, action, save)
    }

    fun renderOrder(style: String, systemAccent: Boolean, accent: Int, current: IconOrder, slots: List<String>,
                    revision: Long, writable: Boolean, save: java.util.function.Consumer<String>) {
        this.style = style
        this.systemAccent = systemAccent
        this.accent = accent
        orderEditor = OrderEditor(current, slots, revision, writable, save)
    }

    fun manageTileLayouts(actions: List<FreeTileProfiles.Action>, choose: java.util.function.Consumer<FreeTileProfiles.Action>) {
        layoutMenu = actions to choose
    }

    fun clearDialog() {
        layoutMenu = null
        selection = null
        handleColor = null
        pinEditor = null
        pendingRestart = null
    }

    fun renderRestartMenu(route: String, menu: Menu?, action: java.util.function.Consumer<ScopeRestarter.Action>?, enabled: Boolean) {
        restartAction = action
        restartEnabled = enabled
        if (action == null || menu == null) {
            detachRestartMenu()
            return
        }
        if (toolbarMenu === menu && toolbarButton != null && menu.findItem(RESTART_ITEM)?.actionView === toolbarButton) return
        detachRestartMenu()
        val button = ComposeView(compose.context)
        owner.configure(button)
        button.setContent {
            SettingsTheme(style, dark, systemAccent, accent) {
                SettingsRestartMenu(route, restartEnabled) { pendingRestart = it }
            }
        }
        toolbarMenu = menu
        toolbarButton = button
        try {
            menu.add(Menu.NONE, RESTART_ITEM, Menu.NONE, dev.howard.colorosenhance.LocalizedText.fromModule(
                compose.context, dev.howard.colorosenhance.R.string.settings_restart_options, "重启选项"))
                .setActionView(button)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            restartInToolbar = true
        } catch (_: RuntimeException) {
            detachRestartMenu()
        }
    }

    fun detachRestartMenu() {
        toolbarMenu?.removeItem(RESTART_ITEM)
        toolbarButton?.disposeComposition()
        toolbarButton = null
        toolbarMenu = null
        restartInToolbar = false
    }

    @JvmOverloads
    fun render(style: String, selectedTab: Int, groups: List<Group>, systemAccent: Boolean = true, accent: Int = 0) {
        this.style = style
        this.selected = selectedTab
        this.groups = groups
        this.systemAccent = systemAccent
        this.accent = accent
    }

    fun renderPicker(style: String, systemAccent: Boolean, accent: Int, target: String?, rules: NotificationCloudRules,
                     writable: Boolean, open: java.util.function.Consumer<String>, save: java.util.function.Consumer<NotificationCloudRules>) {
        this.style = style
        this.systemAccent = systemAccent
        this.accent = accent
        appPicker = AppPicker(target, rules, writable, open, save)
    }

    fun resume() {
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.recomposer.resumeCompositionFrameClock()
    }

    fun pause() {
        owner.recomposer.pauseCompositionFrameClock()
        owner.lifecycle.currentState = Lifecycle.State.CREATED
    }

    fun close() {
        detachRestartMenu()
        hostList.visibility = originalVisibility
        compose.disposeComposition()
        parent.removeView(compose)
        owner.recomposer.cancel()
        owner.compositionJob.cancel()
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
    }

    private fun install(route: String, selectTab: java.util.function.IntConsumer) {
        val tabs = dev.howard.colorosenhance.SettingsCatalog.displayLabels(compose.context, SettingsPresentation.tabs(route))
        compose.setContent {
            SettingsTheme(style, dark, systemAccent, accent) {

                selection?.let { (rules, save) ->
                    NotificationSelectionDialog(rules, close = ::clearDialog, save = save::accept)
                }
                layoutMenu?.let { (actions, choose) ->
                    TileLayoutSheet(actions, { layoutMenu = null }) {
                        layoutMenu = null
                        choose.accept(it)
                    }
                }
                handleColor?.let { (option, value, save) ->
                    NavigationColorDialog(option, value, { handleColor = null }, save::accept)
                }
                pinEditor?.let { (slot, action, save) ->
                    SimPinDialog(slot, action, { pinEditor = null }, onSave = save::accept)
                }
                pendingRestart?.let { action ->
                    WindowDialog(true, action.menuTitle(compose.context), { pendingRestart = null }) {
                        SettingsConfirmation(action.confirmation(compose.context), { pendingRestart = null }, restartEnabled) {
                            pendingRestart = null
                            if (restartEnabled) restartAction?.accept(action)
                        }
                    }
                }
                val order = orderEditor
                if (order != null) {
                    val modifier = Modifier.fillMaxSize().background(SettingsColors.surface)
                    if (order.revision < 0) Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
                    else IconOrderContent(order.current, order.slots, modifier, order.writable, order.save::accept)
                    return@SettingsTheme
                }
                val editor = appPicker
                if (editor != null) {
                    val modifier = Modifier.fillMaxSize().background(SettingsColors.surface)
                    Column(modifier) {
                        RestartMenu(route)
                        if (editor.target == null) NotificationApplicationList(editor.rules, editor.writable, editor.open::accept, Modifier.weight(1f))
                        else NotificationApplicationDetail(editor.target, editor.rules, editor.writable, editor.save::accept, Modifier.weight(1f))
                    }
                    return@SettingsTheme
                }
                val list = rememberLazyListState()
                val scope = rememberCoroutineScope()
                LazyColumn(Modifier.fillMaxSize().background(SettingsColors.surface), state = list,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val hasRestartRow = restartAction != null && !restartInToolbar
                    if (hasRestartRow) item("restart_menu") { RestartMenu(route) }
                    val header = groups.indexOfFirst { group -> group.rows.any { it.key == "feature_tabs" } }
                    val leading = if (header < 0) groups else groups.take(header)
                    for (group in leading) item(group.key) { EmbeddedGroup(group) }
                    if (header >= 0) {
                        stickyHeader(key = "feature_tabs") {
                            SettingsTabHeader(tabs, selected) { next ->
                                selectTab.accept(next)
                                val headerIndex = header + if (hasRestartRow) 1 else 0
                                if (list.firstVisibleItemIndex >= headerIndex) scope.launch { list.scrollToItem(headerIndex) }
                            }
                        }
                        item("category_content") {
                            SettingsTabTransition(selected to groups.drop(header + 1), { it.first }) { (_, category) ->
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for (group in category) key(group.key) { EmbeddedGroup(group) }
                                }
                            }
                        }
                    }
                }
            }
        }
        parent.addView(compose, parent.indexOfChild(hostList) + 1, FrameLayout.LayoutParams(hostList.layoutParams as FrameLayout.LayoutParams))
        compose.createComposition()
        hostList.visibility = View.INVISIBLE
    }

    @Composable
    private fun RestartMenu(route: String) {
        if (restartAction != null && !restartInToolbar) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                SettingsRestartMenu(route, restartEnabled) { pendingRestart = it }
            }
        }
    }

    companion object {
        private const val RESTART_ITEM = 0x434f5352

        @JvmStatic @JvmOverloads
        fun mount(hostList: ViewGroup, route: String, selectTab: java.util.function.IntConsumer,
                  initial: java.util.function.Consumer<EmbeddedSettingsContent>? = null): EmbeddedSettingsContent? {
            val parent = hostList.parent as? FrameLayout ?: return null
            if (hostList.layoutParams !is FrameLayout.LayoutParams) return null
            val host = hostList.context
            val resources = try { LocalizedText.resources(host) }
                catch (_: PackageManager.NameNotFoundException) { return null }
            val context = object : ContextWrapper(host) {
                override fun getResources(): Resources = resources
            }
            val compose = ComposeView(context)
            val owner = ContentOwner()
            val content = EmbeddedSettingsContent(hostList, parent, compose, owner)
            return try {
                owner.configure(compose)
                initial?.accept(content)
                content.resume()
                content.install(route, selectTab)
                content
            } catch (_: RuntimeException) {
                content.close()
                null
            } catch (_: LinkageError) {
                content.close()
                null
            }
        }
    }
}

private class ContentOwner : SavedStateRegistryOwner, LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    private val ui = AndroidUiDispatcher.CurrentThread
    val recomposer = Recomposer(ui)
    val compositionJob = CoroutineScope(ui).launch(start = CoroutineStart.UNDISPATCHED) {
        recomposer.runRecomposeAndApplyChanges()
    }

    fun configure(view: ComposeView) {
        // The Settings process may use different AndroidX classes. Leave its window owners untouched.
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setParentCompositionContext(recomposer)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }

    init {
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycle.currentState = Lifecycle.State.CREATED
    }
}

@Composable
private fun EmbeddedGroup(group: EmbeddedSettingsContent.Group) {
    group.title?.takeIf { it.isNotBlank() }?.let { SectionHeading(it) }
    Card(Modifier.fillMaxWidth()) {
        group.rows.forEach { row -> key(row.key) { EmbeddedRow(row) } }
    }
}

@Composable
private fun EmbeddedRow(row: EmbeddedSettingsContent.Row) {
    val click = row.click
    val choice = row.choice
    if (choice != null) {
        SettingsChoice(row.title, choice.options, choice.selected, choice.choose::accept, enabled = row.enabled,
            summary = if (row.key == NavigationFollowModule.BACK_MATERIAL) row.summary else null)
    } else if (row.checked != null && click != null &&
        row.key == ControlCenterConfig.TILE_GLASS) {
        GlassSwitch(row.title, row.summary, row.tip, row.checked, row.enabled) { click.run() }
    } else if (row.checked != null && click != null) {
        SwitchPreference(row.checked, { click.run() }, row.title, summary = row.summary, enabled = row.enabled, tip = row.tip)
    } else if (row.number != null && row.numberState != null) {
        EmbeddedNumber(row, row.number, row.numberState)
    } else {
        BasicComponent(row.title, row.summary, enabled = row.enabled, tip = row.tip,
            onClick = if (row.number == null && click != null) click::run else null,
            endActions = if (row.number == null && click != null) { { Text("›") } } else null)
    }
}

@Composable
private fun EmbeddedNumber(row: EmbeddedSettingsContent.Row, binding: NativeNumberRow, state: NativeNumberRow.State) {
    val item = binding.item()
    var revision by remember(binding) { mutableLongStateOf(-1L) }
    val unit = SettingsCatalog.displayLabel(androidx.compose.ui.platform.LocalContext.current, item.unit())
    NumberSlider(row.title, NumberScale(item).copy(unit = unit), state.value(), row.enabled && state.writable(), tag = item.valueKey(),
        summary = row.summary, tip = row.tip,
        openInput = binding::openInput, startDrag = { revision = binding.snapshot().revision() },
        finishDrag = { binding.save(it, revision) }) { target ->
        val latest = binding.snapshot()
        if (latest.writable()) binding.save(target, latest.revision())
        latest.writable()
    }
}
