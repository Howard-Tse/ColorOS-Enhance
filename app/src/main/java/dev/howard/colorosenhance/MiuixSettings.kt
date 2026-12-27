package dev.howard.colorosenhance

import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles
import dev.howard.colorosenhance.icons.IconStyleCatalog

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.howard.colorosenhance.icons.IconOrder
import dev.howard.colorosenhance.icons.IconOrderContent
import dev.howard.colorosenhance.icons.StatusIconCatalog
import dev.howard.colorosenhance.icons.StatusIconConfig
import dev.howard.colorosenhance.icons.MobileDisplay
import dev.howard.colorosenhance.installer.InstallerChoices
import dev.howard.colorosenhance.installer.InstallerPreferences
import dev.howard.colorosenhance.navigation.NavigationAppearance
import dev.howard.colorosenhance.navigation.NavigationLongPress
import dev.howard.colorosenhance.navigation.NavigationColorDialog
import dev.howard.colorosenhance.dock.DockConfig
import dev.howard.colorosenhance.dock.DockPreview
import dev.howard.colorosenhance.navigation.NavigationFollowModule
import dev.howard.colorosenhance.navigation.BackGestureHeight
import dev.howard.colorosenhance.navigation.BackGesturePreview
import dev.howard.colorosenhance.settings.SettingsRoutes
import dev.howard.colorosenhance.ui.WaveBandAxisView
import dev.lsposed.fluidcloud.MediaWaveBands
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Scaffold

/** Only the standalone Activity references Compose. Native Settings uses the Java presentation routes. */
object MiuixSettings {
    @JvmStatic fun install(activity: MainActivity, route: String, initialTab: Int, notificationApp: String?): Runnable {
        val updates = mutableIntStateOf(0)
        activity.enableEdgeToEdge()
        activity.setContent { SettingsApp(activity, route, initialTab, notificationApp, updates.intValue) }
        return Runnable { updates.intValue++ }
    }
}

internal sealed interface SettingsModal {
    data class Carrier(val key: String, val title: String, val revision: Long, val value: String) : SettingsModal
    data class Number(val group: String, val item: SettingsCatalog.Item, val revision: Long, val value: Int) : SettingsModal
    data class HandleColor(val group: String, val option: NavigationAppearance.ColorOption, val revision: Long, val value: String) : SettingsModal
    data class Bands(val revision: Long, val bands: MediaWaveBands) : SettingsModal
    data class Confirm(val title: String, val message: String, val confirm: () -> Unit) : SettingsModal
    data class Layouts(val saved: String?, val revision: Long) : SettingsModal
    data class Notifications(val revision: Long, val rules: dev.howard.colorosenhance.notifications.NotificationCloudRules) : SettingsModal
    data object Licenses : SettingsModal
}

@Composable
private fun SettingsApp(activity: MainActivity, route: String, initialTab: Int, notificationApp: String?, update: Int) {
    val app = activity.application as EnhanceApplication
    val controller = remember { SettingsUiController(app.settings()) }
    val preferences = remember { app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var navigationStyle by rememberSaveable {
        mutableIntStateOf(preferences.getInt(SettingsPresentation.NAVIGATION_STYLE, 0).coerceIn(0, 2))
    }
    var navigationLabels by rememberSaveable {
        mutableIntStateOf(preferences.getInt(SettingsPresentation.NAVIGATION_LABELS, 0).coerceIn(0, 2))
    }
    val systemAccent = remember(update) { app.usesSystemAccent() }
    val accent = remember(update) { app.settingsAccent() }
    val style = remember(update) { app.settingsStyle() }
    var appearance by rememberSaveable { mutableIntStateOf(preferences.getInt("appearance", 0).coerceIn(0, 2)) }
    LaunchedEffect(update) {
        navigationStyle = preferences.getInt(SettingsPresentation.NAVIGATION_STYLE, 0).coerceIn(0, 2)
        navigationLabels = preferences.getInt(SettingsPresentation.NAVIGATION_LABELS, 0).coerceIn(0, 2)
        appearance = preferences.getInt("appearance", 0).coerceIn(0, 2)
    }
    var modal by remember { mutableStateOf<SettingsModal?>(null) }
    var restartRequested by remember { mutableStateOf(false) }
    val restarting = app.anyRestarting()
    LaunchedEffect(restarting, restartRequested, update) {
        if (restartRequested && !restarting) {
            toast(activity, app.managementState().getString("restart_message").orEmpty())
            restartRequested = false
        }
    }
    var localUpdate by remember { mutableIntStateOf(0) }
    val revisionSignal = update + localUpdate
    val launchRelease = if (activity.canShowUpdatePrompt() && modal == null) app.launchUpdates().pending() else null
    val lightBars = when (appearance) { 1 -> true; 2 -> false; else -> !isSystemInDarkTheme() }
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    val root = route == "home"
    val tabStates = rememberSaveableStateHolder()
    val page = remember(route) { SettingsLayout.page(route) }
    val rootTab = tab.coerceIn(rootTabs.indices)
    val shadeSlots = remember(route) {
        if (route == "icons_styles" || route == "battery")
            SettingsLayout.items(activity, "icons_styles").map { it.key().removePrefix(StatusIconConfig.PREFIX) }
        else emptyList()
    }
    val iconSlots = remember(shadeSlots) { IconStyleCatalog.slots(shadeSlots) }
    val iconSlot = remember(route, initialTab, iconSlots) {
        IconStyleCatalog.detail(route, activity.intent.getStringExtra(MainActivity.ICON_SLOT), initialTab, iconSlots)
    }
    var searchIcons by rememberSaveable { mutableStateOf(false) }
    val title = remember(notificationApp, page, iconSlot) {
        if (iconSlot != null) IconStyleCatalog.title(activity, iconSlot)
        else notificationApp?.let { dev.howard.colorosenhance.notifications.NotificationAppLabels.label(activity, it) }
            ?: page?.displayTitle(activity) ?: activity.getString(R.string.app_name)
    }
    fun open(target: String, tab: Int = 0) {
        activity.openPage(target, tab, null)
    }
    fun feedback(status: String) {
        // Read acknowledged data in this same composition after a commit, so slider release
        // cannot briefly reveal the old parent snapshot while the app observer is still queued.
        localUpdate++
        if (status != "ok") toast(activity, activity.getString(resultMessage(status)))
    }
    SettingsTheme(style, dark = !lightBars, systemAccent, accent) {
        val backdrop = rememberLayerBackdrop()
        val colors = SettingsColors
        val pageDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        Box(Modifier.fillMaxSize().background(colors.surface)) {
            val floatingBar = root && navigationStyle != 0
            val glass = root && navigationStyle == 2 && LocalView.current.isHardwareAccelerated
            val recording = if (glass) Modifier.layerBackdrop(backdrop) else Modifier
            CompositionLocalProvider(LocalFloatingSettingsBar provides floatingBar) {
                val restartMenu: @Composable () -> Unit = {
                    SettingsRestartMenu(route, !restarting) { action ->
                        modal = SettingsModal.Confirm(action.menuTitle(activity), action.confirmation(activity)) {
                            restartRequested = app.restart(action)
                        }
                    }
                }
                if (route == SettingsLayout.FOLDERS) {
                    val state = remember(revisionSignal) { controller.state("cloud") }
                    val pages = remember(activity) {
                        androidx.lifecycle.ViewModelProvider(activity)[dev.howard.colorosenhance.notifications.FolderPages::class.java]
                    }
                    dev.howard.colorosenhance.notifications.FolderSettings(state, pages, activity::finish, restartMenu) { data, revision ->
                        val encoded = data.encode()
                        if (!data.fits(encoded.length)) {
                            toast(activity, activity.getString(R.string.folder_icon_limit))
                            return@FolderSettings false
                        }
                        val result = controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationFolders.KEY,
                            encoded, revision)
                        feedback(result)
                        result == "ok"
                    }
                } else Scaffold(
                    modifier = Modifier.fillMaxSize().then(recording),
                    containerColor = SettingsColors.surface,
                    topBar = {
                        SettingsToolbar(if (root) stringResource(rootTabs[rootTab].title) else title,
                            onBack = if (root) null else activity::finish,
                            contentGutter = if (route == "icons_order" || route == "cloud_notification_apps")
                                SettingsAppListGutter else SettingsPageGutter) {
                            if (route == "icons_styles" && iconSlot == null)
                                IconSearchAction(searchIcons) { searchIcons = !searchIcons }
                            if (!root) restartMenu()
                        }
                    },
                    bottomBar = {
                        if (root && !floatingBar && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                            SettingsBottomBar(rootTab, navigationLabels, floating = false) { tab = it }
                        }
                    },
                    contentWindowInsets = settingsPageSideInsets()
                ) { padding ->
                    val modifier = Modifier.fillMaxSize().padding(padding)
                    if (root) {
                        AnimatedContent(
                            targetState = rootTab,
                            modifier = modifier,
                            transitionSpec = {
                                val direction = (if (targetState > initialState) 1 else -1) * pageDirection
                                ((slideInHorizontally(spring(dampingRatio = .88f, stiffness = 600f)) { (it * .06f * direction).roundToInt() } + fadeIn(tween(200)))
                                    togetherWith (slideOutHorizontally(tween(200)) { -(it * .035f * direction).roundToInt() } + fadeOut(tween(130))))
                                    .using(SizeTransform(clip = true))
                            }, label = "rootPageTransition"
                        ) { current ->
                            tabStates.SaveableStateProvider(current) {
                                when (current) {
                                    0 -> Overview(app, controller, revisionSignal, Modifier.fillMaxSize()) { open(it) }
                                    1 -> FeatureLibrary(activity, Modifier.fillMaxSize(), ::open)
                                    2 -> dev.howard.colorosenhance.diagnostics.ModuleStatusContent(activity, Modifier.fillMaxSize(), ::open)
                                    else -> Management(app, controller, revisionSignal, appearance, style, systemAccent, accent,
                                        navigationStyle, navigationLabels, Modifier.fillMaxSize(),
                                        onStyle = { index ->
                                            if (!app.setSettingsStyle(if (index == 0) SettingsPresentation.MIUIX else SettingsPresentation.MATERIAL))
                                                toast(activity, activity.getString(R.string.settings_style_save_failed))
                                        },
                                        onAccent = { useSystem, color ->
                                            if (!app.setSettingsAccent(useSystem, color))
                                                toast(activity, activity.getString(R.string.settings_accent_save_failed))
                                        },
                                        onNavigationStyle = { mode ->
                                            if (preferences.edit().putInt(SettingsPresentation.NAVIGATION_STYLE, mode).commit())
                                                navigationStyle = mode
                                            else toast(activity, activity.getString(R.string.settings_bottom_bar_style_save_failed))
                                        },
                                        onNavigationLabels = { mode ->
                                            if (preferences.edit().putInt(SettingsPresentation.NAVIGATION_LABELS, mode).commit()) navigationLabels = mode
                                            else toast(activity, activity.getString(R.string.settings_bottom_bar_labels_save_failed))
                                        },
                                        onAppearance = { mode ->
                                            if (preferences.edit().putInt("appearance", mode).commit()) appearance = mode
                                        }, onModal = { modal = it }, onStatus = ::feedback)
                                }
                            }
                        }
                    } else if (route == SettingsLayout.TILE_ICONS) {
                        val state = remember(revisionSignal) { controller.state(ControlCenterConfig.GROUP) }
                        if (state.revision() < 0) Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
                        else TileIconPage(activity, controller, state, modifier, ::feedback)
                    } else if (route == "icons_styles" || route == "battery") {
                        val state = remember(revisionSignal) { controller.state("icons") }
                        val battery = remember(revisionSignal) { controller.state("battery") }
                        if (state.revision() < 0) Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
                        else IconStylePage(activity, controller, state, battery, modifier, iconSlots, shadeSlots, iconSlot,
                            searchIcons, { modal = it }, ::feedback, initialTab)
                    } else if (route == "icons_order") {
                        val state = remember(revisionSignal) { controller.state("icons") }
                        if (state.revision() < 0) Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
                        else {
                            val current = StatusIconConfig.from(state.values()).order()
                            val revision = state.revision()
                            IconOrderContent(current, remember { StatusIconCatalog.orderingSlots(activity) }, modifier, state.writable()) { encoded ->
                                val result = controller.put("icons", IconOrder.KEY, encoded, revision)
                                feedback(result)
                                if (result == "ok") activity.finish()
                            }
                        }
                    } else if (route == "cloud_notification_apps") {
                        NotificationAppSettingsPage(activity, controller, revisionSignal, modifier, notificationApp, ::feedback)
                    } else if (page != null) {
                        FeaturePage(activity, page, controller, revisionSignal, modifier, initialTab, { open(it) }, { modal = it }, ::feedback)
                    }
                }
            }
            if (floatingBar && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                if (glass) {
                    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    GlassNavigation(rootTab, navigationLabels, backdrop, { tab = it },
                        Modifier.align(Alignment.BottomCenter).padding(start = 28.dp, end = 28.dp,
                            bottom = if (inset > 0.dp) inset + 8.dp else 28.dp))
                }
                else Box(Modifier.align(Alignment.BottomCenter)) {
                    SettingsBottomBar(rootTab, navigationLabels, floating = true) { tab = it }
                }
            }
        }
        when (val current = modal) {
            null -> Unit
            is SettingsModal.Number -> NumberDialog(current, controller, { modal = null }, ::feedback)
            is SettingsModal.Carrier -> CarrierDialog(current, controller, { modal = null }, ::feedback)
            is SettingsModal.HandleColor -> NavigationColorDialog(current.option, current.value, { modal = null }) {
                feedback(controller.put(current.group, current.option.key(), it, current.revision))
            }
            is SettingsModal.Bands -> WaveBandsDialog(current, controller, { modal = null }, ::feedback)
            is SettingsModal.Layouts -> TileLayoutSheet(FreeTileProfiles.actions(current.saved), { modal = null }) { action ->
                modal = SettingsModal.Confirm(SettingsCatalog.displayLabel(activity, action.title),
                    SettingsCatalog.displayLabel(activity, action.message)) {
                    val next = action.apply(current.saved)
                    if (next == null) feedback("invalid")
                    else feedback(controller.put(ControlCenterConfig.GROUP, FreeTileSnapshot.KEY, next, current.revision))
                }
            }
            is SettingsModal.Confirm -> WindowDialog(true, current.title, { modal = null }) {
                SettingsConfirmation(current.message, { modal = null }) {
                    modal = null
                    current.confirm()
                }
            }
            is SettingsModal.Notifications -> dev.howard.colorosenhance.notifications.NotificationSelectionDialog(
                current.rules, close = { modal = null }, save = { encoded ->
                    feedback(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                        encoded, current.revision))
                })
            SettingsModal.Licenses -> WindowDialog(show = true, title = stringResource(R.string.settings_licenses), onDismissRequest = { modal = null }) {
                Column(Modifier.heightIn(max = 420.dp).verticalScrollCompat()) {
                    Text(remember { activity.assets.open("licenses/NOTICE.txt").bufferedReader().use { it.readText() } }, fontSize = 14.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/project-mit.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/materialkolor-mit.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/ui-apache-2.0.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    TextButton(stringResource(R.string.settings_got_it), { modal = null }, Modifier.fillMaxWidth())
                }
            }
        }
        if (launchRelease != null) WindowDialog(show = true,
            title = stringResource(if (launchRelease.prerelease()) R.string.settings_found_prerelease
                else R.string.settings_found_release, launchRelease.versionName()),
            summary = stringResource(R.string.settings_current_version, BuildConfig.VERSION_NAME),
            onDismissRequest = { app.launchUpdates().dismiss() }) {
            if (launchRelease.hasNotes()) Column(Modifier.heightIn(max = 320.dp).verticalScrollCompat()) {
                dev.howard.colorosenhance.updates.ReleaseNotesText(launchRelease, Modifier.padding(top = 12.dp))
            }
            TextButton(stringResource(R.string.settings_skip_release), { app.skipRelease(launchRelease.versionCode()) },
                Modifier.fillMaxWidth().padding(top = 12.dp))
            AdaptiveButtonRow(Modifier.padding(top = 8.dp)) {
                TextButton(stringResource(R.string.settings_later), { app.launchUpdates().dismiss() })
                TextButton(stringResource(R.string.settings_view_update), {
                    app.launchUpdates().dismiss()
                    dev.howard.colorosenhance.updates.UpdateLinks.check(activity)
                })
            }
        }
    }
}

@Composable
private fun Overview(app: EnhanceApplication, controller: SettingsUiController, update: Int, modifier: Modifier, open: (String) -> Unit) {
    val colors = SettingsColors
    val context = LocalContext.current
    val connected = app.frameworkService() != null
    val states = remember(update) { SettingsCatalog.GROUPS.associate { it.key() to controller.state(it.key()) } }
    val enabled = states.count { (group, state) ->
        state.writable() && (state.values()["enabled"] == true ||
            group == "installer" && state.values()[InstallerPreferences.SKIP_ADB_CONFIRMATION] == true)
    }
    val uncertain = states.values.count { it.revision() >= 0 && !it.writable() }
    LazyColumn(modifier, state = rememberLazyListState(), contentPadding = rootPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item("overview") {
            Card(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(colors.primary.copy(alpha = .16f),
                    colors.surfaceContainer))).padding(24.dp)) {
                    Column {
                        Text(if (uncertain > 0) stringResource(R.string.settings_confirmed_enhancements) else stringResource(R.string.settings_enabled_enhancements), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(if (connected) "$enabled" else "—", fontSize = 52.sp, fontWeight = FontWeight.Medium)
                            Text(" / ${SettingsCatalog.GROUPS.size}", Modifier.padding(bottom = 10.dp), fontSize = 19.sp, color = colors.onSurfaceVariantSummary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(if (connected) Color(0xff2cac7d) else colors.onSurfaceVariantSummary))
                            Text(if (connected) stringResource(R.string.settings_configuration_connected) else stringResource(R.string.settings_configuration_waiting), fontSize = 13.sp)
                        }
                        if (uncertain > 0) Text(pluralStringResource(R.plurals.settings_unconfirmed_groups, uncertain, uncertain),
                            Modifier.padding(top = 6.dp), fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    }
                    Image(SettingsIcons.icon("cloud"), null, Modifier.align(Alignment.TopEnd).size(78.dp), colorFilter = ColorFilter.tint(colors.primary.copy(alpha = .35f)))
                }
            }
        }
        if (!connected) item("connection") {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(title = stringResource(R.string.settings_connect_lsposed), summary = stringResource(R.string.settings_connect_lsposed_help))
            }
        }
        item("version") {
            val updates = app.launchUpdates()
            val release = updates.latest()?.release()
            val summary = when {
                release?.newerThan(BuildConfig.VERSION_CODE.toLong()) == true ->
                    stringResource(if (release.prerelease()) R.string.settings_new_prerelease
                        else R.string.settings_new_release, release.versionName())
                updates.running() -> stringResource(R.string.settings_update_checking)
                release != null -> stringResource(R.string.settings_update_latest)
                updates.checked() -> stringResource(R.string.settings_update_unavailable)
                else -> stringResource(R.string.settings_view_update)
            }
            Card(Modifier.fillMaxWidth(), onClick = { dev.howard.colorosenhance.updates.UpdateLinks.check(context) }, pressAnimation = true) {
                BasicComponent(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), summary, startAction = { SettingsIcon("version", null) },
                    endActions = { Text("›", color = colors.onSurfaceVariantSummary) })
            }
        }
        item("heading") { SectionHeading(stringResource(R.string.settings_frequent_features)) }
        items(SettingsLayout.HOME_GROUPS.chunked(2), key = { it.joinToString() }) { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                keys.forEach { key ->
                    Card(Modifier.weight(1f), insideMargin = PaddingValues(18.dp), onClick = { open(key) }, pressAnimation = true) {
                        SettingsIcon(key, null, Modifier.size(28.dp))
                        Text(SettingsLayout.page(key).displayTitle(context),
                            Modifier.padding(top = 16.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(stringResource(featureStatus(controller.state(key))), Modifier.padding(top = 5.dp), fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    }
                }
            }
        }
        item("tip") {
            Text(stringResource(R.string.settings_auto_save_help), Modifier.padding(horizontal = 8.dp, vertical = 12.dp), fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun FeatureLibrary(context: MainActivity, modifier: Modifier, open: (String, Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = LocalConfiguration.current.locales
    val matches = remember(query, locale) { SettingsSearch.search(context, query) }
    val featureGroups = listOf(
        stringResource(R.string.settings_display_features) to SettingsLayout.DISPLAY_GROUPS,
        stringResource(R.string.settings_system_features) to SettingsLayout.SYSTEM_GROUPS,
    )
    LazyColumn(modifier, contentPadding = rootPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("search") { SettingsSearchBar(query, { query = it }, stringResource(R.string.search_features), Modifier.testTag("feature_search")) }
        if (query.isNotBlank()) {
            item("results_title") { SectionHeading(stringResource(R.string.search_result_count, matches.size)) }
            items(matches, key = { "${it.route()}:${it.title()}:${it.summary()}:${it.iconSlot()}" }) { result ->
                val resourcesContext = LocalContext.current
                Card { NavigationRow(result.displayTitle(resourcesContext), result.displaySummary(resourcesContext).substringBefore('\n'), {
                    result.iconSlot()?.let(context::openIconStyle) ?: open(result.route(), result.tab())
                }) }
            }
            if (matches.isEmpty()) item("empty") {
                Text(stringResource(R.string.search_no_results), Modifier.padding(18.dp), color = SettingsColors.onSurfaceVariantSummary)
            }
        } else {
            featureGroups.forEach { (title, keys) ->
                item("heading:$title") { SectionHeading(title) }
                item("category:$title") {
                    Card(Modifier.fillMaxWidth()) {
                        keys.forEach { key ->
                            val page = SettingsLayout.page(key)
                            NavigationRow(page.displayTitle(context), null, { open(key, 0) }, key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Management(app: EnhanceApplication, controller: SettingsUiController, update: Int, appearance: Int,
                       style: String, systemAccent: Boolean, accent: Int, navigationStyle: Int, navigationLabels: Int,
                       modifier: Modifier, onStyle: (Int) -> Unit, onAccent: (Boolean, Int) -> Unit,
                       onNavigationStyle: (Int) -> Unit, onNavigationLabels: (Int) -> Unit, onAppearance: (Int) -> Unit,
                       onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit) {
    val activity = LocalActivity.current as? MainActivity ?: return
    val integration = remember(update) { controller.state("integration") }
    val management = remember(update) { app.managementState() }
    val locale = LocalConfiguration.current.locales
    val language = remember(update, locale) { AppLanguage.current(app) }
    LazyColumn(modifier, contentPadding = rootPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("appearance_title") { SectionHeading(stringResource(R.string.appearance_heading)) }
        item("appearance") {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice(stringResource(R.string.appearance_style), listOf("Miuix", "Material 3"),
                    if (style == SettingsPresentation.MATERIAL) 1 else 0, onStyle)
                SettingsChoice(stringResource(R.string.appearance_theme), listOf(
                    stringResource(R.string.appearance_follow_system),
                    stringResource(R.string.appearance_light),
                    stringResource(R.string.appearance_dark)), appearance, onAppearance)
                SettingsChoice(stringResource(R.string.language_title),
                    AppLanguage.entries.map { stringResource(it.label()) }, language.ordinal,
                    { if (!app.setAppLanguage(AppLanguage.entries[it])) onStatus("failed") },
                    Modifier.testTag("module_language"))
                Text(stringResource(R.string.language_help), Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = SettingsColors.onSurfaceVariantSummary, fontSize = 12.sp)
                SwitchPreference(systemAccent, { onAccent(it, accent) }, stringResource(R.string.appearance_system_accent))
                if (!systemAccent) SettingsChoice(stringResource(R.string.appearance_accent),
                    stringArrayResource(R.array.settings_preference_accents).toList(), accent, { onAccent(false, it) })
            }
        }
        item("navigation_heading") { SectionHeading(stringResource(R.string.settings_bottom_navigation)) }
        item("navigation") {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice(stringResource(R.string.settings_bottom_bar_style),
                    stringArrayResource(R.array.settings_preference_navigation_styles).toList(), navigationStyle, onNavigationStyle)
                SettingsChoice(stringResource(R.string.settings_bottom_bar_labels),
                    stringArrayResource(R.array.settings_preference_navigation_labels).toList(), navigationLabels, onNavigationLabels)
            }
        }
        item("entry_title") { SectionHeading(stringResource(R.string.settings_entry_visibility)) }
        item("entries") {
            Card(Modifier.fillMaxWidth()) {
                SwitchPreference(management.getBoolean("launcher_visible", true), { onStatus(if (app.setLauncherVisible(it)) "ok" else "failed") },
                    stringResource(R.string.show_launcher_icon), summary = stringResource(R.string.show_launcher_icon_help),
                    modifier = Modifier.testTag("launcher_visible"))
                SwitchPreference(integration.values()["show_entry"] as? Boolean ?: true,
                    { onStatus(controller.toggle("integration", "show_entry", it)) }, stringResource(R.string.settings_show_system_settings_entry),
                    summary = stringResource(R.string.settings_system_settings_path), enabled = integration.writable())
                NavigationRow(stringResource(R.string.open_system_settings), stringResource(R.string.open_system_settings_help), {
                    try { activity.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                    catch (_: RuntimeException) { toast(activity, activity.getString(R.string.open_system_settings_failed)) }
                })
            }
        }
        item("scope_title") { SectionHeading(stringResource(R.string.settings_lsposed_scopes)) }
        item("scope_request") {
            Card(Modifier.fillMaxWidth()) {
                val scopeAvailable = management.getBoolean("scope_request_available")
                val scopeRunning = management.getBoolean("scope_request_running")
                BasicComponent(title = if (scopeRunning) stringResource(R.string.settings_scopes_requesting) else stringResource(R.string.settings_scopes_request),
                    summary = if (scopeAvailable) stringResource(R.string.settings_scopes_request_help)
                        else stringResource(R.string.settings_scopes_enable_help),
                    enabled = scopeAvailable && !scopeRunning, onClick = app::requestScopes)
                val message = management.getString("scope_request_message").orEmpty()
                if (message.isNotBlank()) Text(message, Modifier.padding(16.dp), fontSize = 13.sp)
            }
        }
        item("apply_title") { SectionHeading(stringResource(R.string.settings_apply_changes)) }
        item("restart") {
            Card(Modifier.fillMaxWidth()) {
                val restartTitle = stringResource(R.string.restart_system_ui)
                val confirmation = stringResource(R.string.restart_system_ui_confirmation)
                BasicComponent(title = if (app.restarting) stringResource(R.string.restarting_system_ui) else restartTitle,
                    summary = stringResource(R.string.restart_system_ui_help),
                    enabled = !app.anyRestarting(), onClick = {
                        onModal(SettingsModal.Confirm(restartTitle, confirmation, app::restartSystemUi))
                    })
                val restartScopes = ScopeRestarter.Action.STANDARD
                BasicComponent(title = restartScopes.menuTitle(activity), summary = restartScopes.targetSummary(activity), enabled = !app.anyRestarting(), onClick = {
                    onModal(SettingsModal.Confirm(restartScopes.menuTitle(activity), restartScopes.confirmation(activity)) { app.restartScopes() })
                })
                val message = management.getString("restart_message", "").orEmpty()
                if (message.isNotBlank()) Text(message, Modifier.padding(16.dp), fontSize = 13.sp)
            }
        }
        item("restart_help") { Text(stringResource(R.string.settings_full_restart_help), Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary) }
        item("backup") {
            Card(Modifier.fillMaxWidth()) {
                NavigationRow(stringResource(R.string.settings_backup_restore), stringResource(R.string.settings_backup_restore_help),
                    { dev.howard.colorosenhance.settings.SettingsRoutes.openBackup(activity) })
                NavigationRow(SettingsCatalog.displayLabel(activity, SettingsRoutes.RESET_TITLE), SettingsCatalog.displayLabel(activity, "保留 LSPosed 作用域，可选择清除 SIM PIN 凭据"),
                    { SettingsRoutes.openReset(activity) })
            }
        }
        item("about_title") { SectionHeading(stringResource(R.string.settings_about)) }
        item("about") {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(title = stringResource(R.string.app_name), summary = stringResource(R.string.upstream_about_module, BuildConfig.VERSION_NAME))
                NavigationRow(stringResource(R.string.settings_check_updates),
                    stringResource(R.string.settings_manual_update_options, BuildConfig.VERSION_NAME),
                    { dev.howard.colorosenhance.updates.UpdateLinks.check(activity) })
                NavigationRow(stringResource(R.string.settings_github_repository), stringResource(R.string.settings_github_repository_help), { dev.howard.colorosenhance.updates.UpdateLinks.repository(activity) })
                NavigationRow(stringResource(R.string.settings_coolapk_feedback), null, { dev.howard.colorosenhance.updates.UpdateLinks.coolapkFeedback(activity) })
                NavigationRow(stringResource(R.string.settings_qq_group), stringResource(R.string.settings_qq_group_help), { dev.howard.colorosenhance.updates.UpdateLinks.joinQqGroup(activity) })
                NavigationRow(stringResource(R.string.settings_licenses), stringResource(R.string.settings_licenses_help), { onModal(SettingsModal.Licenses) })
            }
        }
    }
}

@Composable
private fun FeaturePage(activity: MainActivity, page: SettingsLayout.Page, controller: SettingsUiController,
                        update: Int, modifier: Modifier, initialTab: Int, open: (String) -> Unit, onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit) {
    val state = remember(update) { controller.state(page.group()) }
    val catalog = remember(page.route()) { SettingsCatalog.find(page.group(), activity) }
    val allItems = remember(page.route()) { SettingsLayout.items(activity, page.route()) }
    val visibleItems = allItems.filter { it.visible(state.values()) }
    val sceneSetup = visibleItems.filter(SettingsLayout::isSceneSetupItem)
    val scenePage = page.route() == "cloud_scenes"
    val navigationPage = page.route() == NavigationFollowModule.GROUP
    val dockPage = page.route() == "dock"
    val tabs = SettingsPresentation.tabs(page.route())
    var selectedTab by rememberSaveable(page.route()) { mutableIntStateOf(initialTab.takeIf { it in tabs.indices } ?: 0) }
    val pinned = visibleItems.firstOrNull { SettingsPresentation.pinned(it.key()) }
    val settings = visibleItems.filterNot {
        SettingsLayout.isSceneSetupItem(it) || SettingsPresentation.pinned(it.key()) || it.key() == "order_enabled"
    }
    val sections = settings.groupBy { it.section() }
    val children = SettingsLayout.children(page.route()).filter {
        it.route() != "cloud_notification_apps" && it.route() != "icons_order" && it.route() != SettingsLayout.TILE_ICONS
                && (it.route() != "cloud_landscape" || state.values()["landscape_follow_portrait"] != true)
    }
    val listState = rememberLazyListState()
    val coroutine = rememberCoroutineScope()
    LazyColumn(modifier, state = listState, contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter, 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (page.route() == page.group() && !navigationPage) item("master") {
            FeatureMaster(catalog, state, controller, onStatus)
        }
        if (!state.writable()) item("readonly") {
            Text(if (state.revision() < 0) stringResource(R.string.settings_configuration_read_only) else stringResource(R.string.settings_configuration_uncertain),
                Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
        }
        if (!dockPage && (sceneSetup.isNotEmpty() || children.isNotEmpty())) item("subpages") {
            Card(Modifier.fillMaxWidth()) {
                sceneSetup.forEach { item ->
                    key(item.key()) { SettingItem(page.group(), item, state, controller, onModal, onStatus) }
                }
                children.forEach { child ->
                    val summary = if (child.route() == "icons_styles") stringResource(R.string.settings_icon_styles_help) else null
                    NavigationRow(child.displayTitle(activity), summary, { open(child.route()) })
                }
            }
        }
        if (page.route() == "icons") item("icon_actions") {
            Card(Modifier.fillMaxWidth()) {
                val config = StatusIconConfig.from(state.values())
                SettingsChoice(stringResource(R.string.settings_bluetooth_visibility),
                    SettingsCatalog.displayLabels(activity, StatusIconConfig.BLUETOOTH_LABELS.toList()), config.bluetoothMode(),
                    { index -> onStatus(controller.put("icons", "bluetooth_mode", index, state.revision())) },
                    enabled = state.writable() && config.enabled())
                MobileSignalChoice(state, controller, onStatus)
            }
        }
        if (page.route() == "icons") item("carrier_names") {
            Card(Modifier.fillMaxWidth()) {
                val mobile = MobileDisplay.from(state.values())
                val editable = state.writable() && state.values()["enabled"] == true
                for ((key, title, value) in listOf(Triple(MobileDisplay.PANEL, stringResource(R.string.settings_panel_carrier), mobile.panel()),
                    Triple(MobileDisplay.LOCK, stringResource(R.string.settings_lock_carrier), mobile.lock()))) {
                    NavigationRow(title, value.ifBlank { stringResource(R.string.appearance_follow_system) }, {
                        onModal(SettingsModal.Carrier(key, title, state.revision(), value))
                    }, enabled = editable)
                }
                SwitchPreference(mobile.keepPrompts(), {
                    onStatus(controller.put("icons", MobileDisplay.PROMPTS, it, state.revision()))
                }, stringResource(R.string.settings_retain_system_indicators), summary = stringResource(R.string.settings_retain_system_indicators_help), enabled = editable)
            }
        }
        if (page.route() == "icons") item("icon_order") {
            Card(Modifier.fillMaxWidth()) {
                visibleItems.firstOrNull { it.key() == "order_enabled" }?.let { item ->
                    SettingItem(page.group(), item, state, controller, onModal, onStatus)
                }
                NavigationRow(stringResource(R.string.page_icons_order_title), stringResource(R.string.settings_apply_icon_order_help), { open("icons_order") }, enabled = state.writable())
            }
        }
        if (page.route() == "installer") item("installer_target") {
            val installers by produceState<List<InstallerChoices.Choice>?>(null, activity) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { InstallerChoices.list(activity) }.getOrNull()
                }
            }
            Card(Modifier.fillMaxWidth()) {
                val selected = state.values()["target_package"] as? String ?: ""
                val available = installers
                if (available == null) BasicComponent(stringResource(R.string.settings_choose_installer), InstallerChoices.describe(activity, selected), enabled = false)
                else SettingsChoice(stringResource(R.string.settings_choose_installer),
                    listOf(stringResource(R.string.appearance_follow_system)) + available.map { it.display() },
                    available.indexOfFirst { it.packageName() == selected } + 1, { index ->
                        onStatus(controller.put("installer", "target_package",
                            if (index == 0) "" else available[index - 1].packageName(), state.revision()))
                    }, enabled = state.writable())
            }
        }
        if (pinned != null) item("feature_switch") {
            Card(Modifier.fillMaxWidth()) { SettingItem(page.group(), pinned, state, controller, onModal, onStatus) }
        }
        if (dockPage || tabs.isNotEmpty()) stickyHeader(key = "feature_tabs") {
            Column(Modifier.fillMaxWidth().background(SettingsColors.surface)) {
                if (page.group() == "dock") {
                    AndroidView(factory = { DockPreview(it) }, update = { it.bind(state.values()) },
                        modifier = Modifier.fillMaxWidth().height(132.dp))
                    if (state.values()["dock_preset"] != 3)
                        Text(SettingsCatalog.displayLabel(activity, "点按预览锁屏与解锁，长按预览最近任务"), Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                            fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
                }
                if (tabs.isNotEmpty()) SettingsTabHeader(SettingsCatalog.displayLabels(activity, tabs), selectedTab) {
                    if (selectedTab != it) {
                        selectedTab = it
                        val index = listState.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.key == "feature_tabs" }?.index
                        if (index != null && listState.firstVisibleItemIndex >= index)
                            coroutine.launch { listState.scrollToItem(index) }
                    }
                }
            }
        }
        if (tabs.isEmpty()) {
            sections.forEach { (section, items) ->
                item("heading:$section") { SectionHeading(SettingsCatalog.displaySection(activity, section)) }
                item("section:$section") { FeatureSection(page, items, false, state, controller, onModal, onStatus) }
            }
        } else item("category_content") {
            SettingsTabTransition(selectedTab, { it }) { tab ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (navigationPage && tab == SettingsPresentation.NAVIGATION_TRANSITION_TAB)
                        FeatureMaster(catalog, state, controller, onStatus)
                    val pageSections = settings.filter { SettingsPresentation.itemTab(page.route(), it) == tab }.groupBy { it.section() }
                    if (page.route() == "cloud_media" && tab != 0 && pageSections.isEmpty())
                        BasicComponent(stringResource(R.string.settings_enable_media_visualizer_help))
                    pageSections.forEach { (section, items) ->
                        key(section) {
                            if (pageSections.size > 1) SectionHeading(SettingsCatalog.displaySection(activity, section))
                            FeatureSection(page, items, page.route() == "cloud_media" && tab == 1 && section == "媒体实时律动参数",
                                state, controller, onModal, onStatus,
                                if (navigationPage && section == SettingsCatalog.NAVIGATION_LAYOUT_SECTION) {
                                    { dev.howard.colorosenhance.settings.SettingsRoutes.openNavigationInsetRules(activity) }
                                } else null)
                            if (page.route() == ControlCenterConfig.GROUP && section == "磁贴布局") {
                                val icons = SettingsLayout.page(SettingsLayout.TILE_ICONS)
                                SectionHeading(icons.displayTitle(activity))
                                Card(Modifier.fillMaxWidth()) {
                                    NavigationRow(SettingsCatalog.displayLabel(activity, "自定义磁贴图标"),
                                        icons.displaySummary(activity), { open(icons.route()) })
                                }
                            }
                        }
                    }
                    if (page.route() == SettingsLayout.DOCK_ADVANCED && tab == 3) {
                        Card(Modifier.fillMaxWidth()) {
                            NavigationRow(SettingsCatalog.displayLabel(activity, "桌面隐藏小横条"), SettingsCatalog.displayLabel(activity, "前往导航栏的显示设置。"),
                                { activity.openPage(NavigationFollowModule.GROUP, SettingsPresentation.NAVIGATION_VISIBILITY_TAB, null) })
                        }
                    }
                    if (page.route() == "cloud_notifications")
                        NotificationCategory(activity, tab, state, controller, open, onModal, onStatus)
                }
            }
        }
        if (dockPage) item("dock_advanced") {
            val advanced = SettingsLayout.page(SettingsLayout.DOCK_ADVANCED)
            Card(Modifier.fillMaxWidth()) {
                NavigationRow(advanced.displayTitle(activity), advanced.displaySummary(activity), { open(advanced.route()) })
            }
        }
        if (page.route() == "sim") item("sim_management") {
            SimSettingsContent(activity.application as EnhanceApplication)
        }
        if (page.route() == "installer") item("installer_help") {
            BasicComponent(title = stringResource(R.string.settings_installer_instructions),
                summary = stringResource(R.string.settings_installer_restart_help), tip = stringResource(R.string.settings_installer_full_help))
        }
        if (scenePage) item("scene_help") {
            Text(stringResource(R.string.settings_fluid_cloud_priority_help), Modifier.padding(10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
        }
        if (SettingsLayout.showGroupReset(page.route())) item("reset") {
            Spacer(Modifier.height(10.dp))
            val resetTitle = stringResource(R.string.settings_reset_named_group, page.displayTitle(activity))
            val resetHelp = stringResource(R.string.settings_reset_group_help)
            TextButton(stringResource(R.string.settings_reset_group), {
                onModal(SettingsModal.Confirm(resetTitle, resetHelp) {
                    onStatus(controller.reset(page.group(), state.revision()))
                })
            }, Modifier.fillMaxWidth(), enabled = state.writable())
        }
    }
}

@Composable
private fun FeatureMaster(group: SettingsCatalog.Group, state: SettingsCoordinator.State,
                          controller: SettingsUiController, onStatus: (String) -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        SwitchPreference(state.values()["enabled"] == true, { onStatus(controller.toggle(group.key(), "enabled", it)) },
            SettingsCatalog.displayMasterTitle(context, group), summary = SettingsLayout.displayMasterSummary(context, group),
            enabled = state.writable(), modifier = Modifier.testTag("enabled"))
    }
}

@Composable
private fun FeatureSection(page: SettingsLayout.Page, items: List<SettingsCatalog.Item>, showBands: Boolean,
                           state: SettingsCoordinator.State, controller: SettingsUiController,
                           onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit,
                           openInsetRules: (() -> Unit)? = null) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        items.forEach { item -> key(item.key()) { SettingItem(page.group(), item, state, controller, onModal, onStatus) } }
        if (page.route() == ControlCenterConfig.GROUP && items.any { it.key() == ControlCenterConfig.LANDSCAPE_MODE }) {
            NavigationRow(SettingsCatalog.displayLabel(context, "布局管理"), null, {
                onModal(SettingsModal.Layouts(state.values()[FreeTileSnapshot.KEY] as? String, state.revision()))
            }, enabled = state.writable() && state.values()["enabled"] == true)
        }
        if (openInsetRules != null) {
            BasicComponent(stringResource(R.string.settings_navigation_inset_per_app),
                SettingsCatalog.displayLabel(context, SettingsCatalog.NAVIGATION_INSET_RULES_HELP),
                onClick = openInsetRules)
        }
        val colors = when {
            page.route() == SettingsLayout.DOCK_ADVANCED && items.any { it.key() == "dock_theme" } -> DockConfig.COLORS
            page.route() == NavigationFollowModule.GROUP && items.any { it.key() == NavigationAppearance.ENABLED } &&
                state.values()[NavigationAppearance.ENABLED] == true -> NavigationAppearance.COLORS
            else -> emptyList()
        }
        if (colors.isNotEmpty()) {
            for (option in colors) {
                val current = NavigationAppearance.storedColor(state.values(), option.key())
                BasicComponent(title = SettingsCatalog.displayLabel(context, option.title()),
                    summary = SettingsCatalog.displayLabel(context, DockConfig.colorLabel(option.key(), current)),
                    enabled = state.writable(), modifier = Modifier.testTag(option.key()), onClick = {
                        val latest = controller.state(page.group())
                        onModal(SettingsModal.HandleColor(page.group(), option, latest.revision(),
                            NavigationAppearance.storedColor(latest.values(), option.key())))
                    })
            }
        }
        if (showBands) {
            val editable = state.writable() && SettingsCatalog.controlEnabled("cloud", MediaWaveBands.KEY, state.values())
            BasicComponent(title = stringResource(R.string.wave_bands_title),
                summary = SettingsCatalog.waveBandsSummary(context, MediaWaveBands.from(state.values())),
                enabled = editable, modifier = Modifier.testTag(MediaWaveBands.KEY), onClick = {
                    val latest = controller.state("cloud")
                    onModal(SettingsModal.Bands(latest.revision(), MediaWaveBands.from(latest.values())))
                })
            BasicComponent(title = SettingsCatalog.displayLabel(context, SettingsCatalog.WAVE_RESET_TITLE),
                summary = SettingsCatalog.displayLabel(context, SettingsCatalog.WAVE_RESET_HELP),
                enabled = editable, modifier = Modifier.testTag("reset_wave"),
                onClick = { onStatus(controller.resetWave(state.revision())) })
        }
    }
}

@Composable
private fun NotificationCategory(activity: MainActivity, tab: Int, state: SettingsCoordinator.State, controller: SettingsUiController,
                                 open: (String) -> Unit, onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit) {
    val rules = dev.howard.colorosenhance.notifications.NotificationCloudRules.from(state.values())
    dev.howard.colorosenhance.notifications.NotificationSettingsOptions.ALL.filter {
        SettingsPresentation.notificationTab(it.section(), it.key()) == tab
    }
        .groupBy { it.section() }.forEach { (heading, options) ->
        key(heading) {
            SectionHeading(if (tab == 1 && heading == "原通知处理") stringResource(R.string.settings_notification_card_locations)
                else SettingsCatalog.displayLabel(activity, heading))
            Card(Modifier.fillMaxWidth()) {
                options.forEach { option ->
                    if (option.toggle()) SwitchPreference(option.selection(rules) == 1, { checked ->
                        onStatus(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                            option.change(rules, if (checked) 1 else 0).encode(), state.revision()))
                    }, SettingsCatalog.displayLabel(activity, option.title()),
                        summary = SettingsCatalog.displayLabel(activity, SettingsPresentation.summary(option.key(), option.summary())),
                        tip = SettingsCatalog.displayLabel(activity, SettingsPresentation.help(option.key(), option.summary())),
                        enabled = state.writable() && option.available(rules))
                    else SettingsChoice(SettingsCatalog.displayLabel(activity, option.title()),
                        SettingsCatalog.displayLabels(activity, option.labels()), option.selection(rules), { index ->
                        onStatus(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                            option.change(rules, index).encode(), state.revision()))
                    }, enabled = state.writable() && option.available(rules))
                    if (option.key() == "original" && rules.original() == dev.howard.colorosenhance.notifications.NotificationCloudRules.Original.COLLECT)
                        BasicComponent(stringResource(R.string.folder_manage), dev.howard.colorosenhance.notifications.NotificationFolders.from(state.values()).hint(activity),
                            onClick = { open(SettingsLayout.FOLDERS) })
                    if (option.key() == "denylist") {
                        val count = if (rules.denylist()) rules.denied().size else rules.allowed().size
                        val countLabel = if (rules.denylist()) R.plurals.settings_denylisted_apps else R.plurals.settings_allowlisted_apps
                        BasicComponent(title = stringResource(R.string.settings_choose_apps), summary = pluralStringResource(countLabel, count, count),
                            enabled = state.writable(), onClick = { onModal(SettingsModal.Notifications(state.revision(), rules)) })
                    }
                }
            }
        }
    }
    if (tab == 0) {
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(title = stringResource(R.string.page_cloud_notification_apps_title), enabled = state.writable(),
                tip = stringResource(R.string.settings_notification_app_channel_help),
                onClick = { open("cloud_notification_apps") })
            BasicComponent(title = stringResource(R.string.settings_notification_self_test), summary = stringResource(R.string.settings_notification_self_test_help), onClick = {
                activity.startActivity(android.content.Intent(activity, dev.howard.colorosenhance.notifications.NotificationTestActivity::class.java))
            })
        }
    }
}

@Composable
internal fun SettingItem(group: String, item: SettingsCatalog.Item, state: SettingsCoordinator.State,
                        controller: SettingsUiController, onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit) {
    val context = LocalContext.current
    val title = SettingsPresentation.rowTitle(context, group, item)
    val enabled = state.writable() && SettingsCatalog.controlEnabled(group, item.key(), state.values())
    val options = SettingsCatalog.displayLabels(context, item.options())
    if (options.isNotEmpty()) {
        SettingsChoice(title, options, item.selectedOption(state.values()),
            { index -> onStatus(controller.put(group, item.key(), index, state.revision())) },
            modifier = Modifier.testTag(item.key()), enabled = enabled,
            summary = if (item.key() == NavigationFollowModule.BACK_MATERIAL)
                options[item.selectedOption(state.values())] + "\n" + SettingsCatalog.displayLabel(context, SettingsCatalog.SIDE_BACK_HINT) else null)
        if (item.key() == NavigationLongPress.ACTION) {
            NavigationLongPress.help(item.selectedOption(state.values()))?.let { help ->
                BasicComponent(SettingsCatalog.displayLabel(context, NavigationLongPress.SETTINGS_TITLE), SettingsCatalog.displayLabel(context, help),
                    onClick = { dev.howard.colorosenhance.settings.SettingsRoutes.openAssistantSettings(context) })
            }
        }
        return
    }
    val description = item.summary(state.values())
    val summary = SettingsCatalog.displayDescription(context, group, item,
        SettingsPresentation.summary(item.key(), description))
    val tip = SettingsCatalog.displayDescription(context, group, item,
        SettingsPresentation.help(item.key(), description))
    val toggle: (Boolean) -> Unit = { onStatus(controller.toggle(group, item.key(), it)) }
    if (group == ControlCenterConfig.GROUP && item.key() == ControlCenterConfig.TILE_GLASS) {
        GlassSwitch(title, summary, tip, item.checked(state.values()), enabled, toggle)
        return
    }
    if (!item.adjustable()) {
        SwitchPreference(item.checked(state.values()), toggle, title, summary = summary, tip = tip,
            enabled = enabled, modifier = Modifier.testTag(item.key()))
        return
    }
    val scale = NumberScale(item).copy(unit = SettingsCatalog.displayLabel(context, item.unit()))
    val value = scale.align((state.values()[item.valueKey()] as? Number)?.toInt() ?: scale.default)
    val editable = enabled && item.valueEnabled(state.values())
    var revision by remember(item.key()) { mutableLongStateOf(-1L) }
    NumberSlider(title, scale, value, editable, tag = item.valueKey(),
        modifier = Modifier.testTag(item.key()), summary = summary, tip = tip,
        switch = if (item.valueOnly()) null else NumberSwitch(item.checked(state.values()), enabled, toggle),
        openInput = {
            val latest = controller.state(group)
            onModal(SettingsModal.Number(group, item, latest.revision(),
                (latest.values()[item.valueKey()] as? Number)?.toInt() ?: scale.default))
        }, startDrag = { revision = state.revision() },
        finishDrag = { onStatus(controller.number(group, item, it, revision)) }) { target ->
        val current = controller.state(group)
        if (current.writable() && ((current.values()[item.valueKey()] as? Number)?.toInt() ?: scale.default) == target) true
        else {
            val status = controller.number(group, item, target, current.revision())
            onStatus(status)
            status == "ok"
        }
    }
}

@Composable
internal fun MobileSignalChoice(state: SettingsCoordinator.State, controller: SettingsUiController, feedback: (String) -> Unit) {
    SettingsChoice(stringResource(R.string.settings_multi_sim_signal), SettingsCatalog.displayLabels(LocalContext.current, MobileDisplay.SOURCES),
        MobileDisplay.from(state.values()).source(),
        { feedback(controller.put("icons", MobileDisplay.SOURCE, it, state.revision())) },
        enabled = state.writable() && state.values()["enabled"] == true)
}

@Composable
private fun CarrierDialog(dialog: SettingsModal.Carrier, controller: SettingsUiController, dismiss: () -> Unit, feedback: (String) -> Unit) {
    var input by remember(dialog.key) { mutableStateOf(dialog.value) }
    WindowDialog(show = true, title = dialog.title, summary = stringResource(R.string.settings_carrier_custom_name_help), onDismissRequest = dismiss) {
        Column(Modifier.imePadding()) {
            TextField(value = input, onValueChange = { if (MobileDisplay.valid(dialog.key, it)) input = it },
                label = stringResource(R.string.settings_custom_name), singleLine = true, modifier = Modifier.fillMaxWidth())
            AdaptiveButtonRow(Modifier.padding(top = 16.dp)) {
                TextButton(stringResource(R.string.cancel), dismiss)
                TextButton(stringResource(R.string.settings_clear), { input = "" })
                TextButton(stringResource(R.string.save), {
                    feedback(controller.put("icons", dialog.key, input.trim(), dialog.revision))
                    dismiss()
                })
            }
        }
    }
}

@Composable
private fun NumberDialog(dialog: SettingsModal.Number, controller: SettingsUiController, dismiss: () -> Unit, feedback: (String) -> Unit) {
    val anchor = LocalView.current
    val context = LocalContext.current
    NumberInputDialog(SettingsCatalog.displayTitle(context, dialog.group, dialog.item),
        NumberScale(dialog.item).copy(unit = SettingsCatalog.displayLabel(context, dialog.item.unit())), dialog.value, dismiss) {
        val status = controller.number(dialog.group, dialog.item, it, dialog.revision)
        if (status == "ok" && dialog.item.key() == BackGestureHeight.KEY) BackGesturePreview.show(anchor, it)
        feedback(status)
    }
}

@Composable
private fun WaveBandsDialog(dialog: SettingsModal.Bands, controller: SettingsUiController,
                            dismiss: () -> Unit, feedback: (String) -> Unit) {
    val inputs = remember(dialog) {
        dialog.bands.edges().map(Int::toString).toMutableStateList()
    }
    var error by remember(dialog) { mutableStateOf(false) }
    val maxDigits = MediaWaveBands.MAX_HZ.toString().length
    val parsed = MediaWaveBands.parse(inputs.joinToString(","))
    val colors = SettingsColors
    val axisColors = Triple(colors.onSurface.toArgb(), colors.onSurfaceVariantSummary.toArgb(), colors.primary.toArgb())
    fun save(bands: MediaWaveBands) {
        feedback(controller.put("cloud", MediaWaveBands.keyFor(dialog.bands.count()), bands.encode(), dialog.revision))
        dismiss()
    }
    WindowDialog(show = true, title = stringResource(R.string.wave_bands_title), summary = stringResource(R.string.wave_bands_help),
        onDismissRequest = dismiss) {
        Column(Modifier.imePadding()) {
            LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("axis") {
                    AndroidView(factory = { context ->
                        WaveBandAxisView(context).apply { setBands(dialog.bands) }
                    }, modifier = Modifier.fillMaxWidth().testTag("wave_band_axis"), update = { axis ->
                        axis.setPalette(axisColors.first, axisColors.second, axisColors.third)
                        axis.setOnBandsChanged { bands ->
                            for (index in inputs.indices) inputs[index] = bands.edgeHz(index).toString()
                            error = false
                        }
                        if (parsed != null) axis.setBands(parsed)
                        axis.isEnabled = parsed != null
                    })
                }
                items(inputs.size, key = { it }) { index ->
                    TextField(value = inputs[index], onValueChange = { value ->
                        if (value.length <= maxDigits && value.all { it in '0'..'9' }) {
                            inputs[index] = value
                            error = false
                        }
                    }, label = SettingsCatalog.waveBandEdgeTitle(LocalContext.current, index, dialog.bands.count()), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("wave_edge_$index"))
                }
            }
            if (error || parsed == null) Text(stringResource(R.string.wave_bands_invalid), Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color(0xffc24747))
            AdaptiveButtonRow(Modifier.padding(top = 12.dp), firstWeight = 1.6f, gap = 8.dp) {
                TextButton(stringResource(R.string.restore_defaults), { save(MediaWaveBands.DEFAULTS.expandedTo(dialog.bands.count())) })
                TextButton(stringResource(R.string.cancel), dismiss)
                TextButton(stringResource(R.string.save), {
                    val bands = MediaWaveBands.parse(inputs.joinToString(","))
                    if (bands == null) error = true else save(bands)
                })
            }
        }
    }
}

@Composable
private fun NotificationAppSettingsPage(activity: MainActivity, controller: SettingsUiController, update: Int,
                                        modifier: Modifier, pkg: String?, feedback: (String) -> Unit) {
    val state = remember(update) { controller.state("cloud") }
    var initial by remember(pkg) { mutableStateOf<SettingsCoordinator.State?>(null) }
    LaunchedEffect(state, pkg) {
        if (pkg != null && initial == null && state.writable()) initial = state
    }
    val snapshot = if (pkg == null) state.takeIf { it.revision() >= 0 } else initial
    if (snapshot == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.settings_configuration_connecting), color = SettingsColors.onSurfaceVariantSummary)
        }
        return
    }
    val rules = dev.howard.colorosenhance.notifications.NotificationCloudRules.from(snapshot.values())
    val page = modifier.navigationBarsPadding()
    if (pkg == null) dev.howard.colorosenhance.notifications.NotificationApplicationList(rules, state.writable(), { target ->
        activity.openPage("cloud_notification_apps", 0, target)
    }, page)
    else dev.howard.colorosenhance.notifications.NotificationApplicationDetail(pkg, rules, state.writable(), { draft ->
        try {
            val result = controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                draft.encode(), snapshot.revision())
            feedback(result)
            if (result == "ok") activity.finish()
            else if (result == "conflict") initial = controller.state("cloud").takeIf { it.writable() }
        } catch (_: IllegalArgumentException) {
            toast(activity, activity.getString(R.string.settings_notification_too_many_rules))
        }
    }, page)
}

@Composable
private fun NavigationRow(title: String, summary: String?, action: () -> Unit, icon: String? = null, enabled: Boolean = true) {
    BasicComponent(title = title, summary = summary, onClick = action, enabled = enabled,
        startAction = if (icon == null) null else { { SettingsIcon(icon, null) } },
        endActions = {
            Text("›", fontSize = 23.sp, color = SettingsColors.onSurfaceVariantSummary)
        })
}

@Composable private fun rootPadding() = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter,
    if (LocalFloatingSettingsBar.current) 112.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 24.dp)
@Composable private fun Modifier.verticalScrollCompat() = this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))
private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
private fun resultMessage(status: String) = when (status) {
    "conflict" -> R.string.settings_result_conflict
    "uncertain" -> R.string.settings_result_uncertain
    "unavailable" -> R.string.settings_result_unavailable
    "invalid" -> R.string.settings_result_invalid
    else -> R.string.settings_result_failed
}
private fun featureStatus(state: SettingsCoordinator.State) = when {
    state.revision() < 0 -> R.string.settings_state_disconnected
    !state.writable() -> R.string.settings_state_unconfirmed
    state.values()["enabled"] == true -> R.string.settings_state_enabled
    else -> R.string.settings_state_disabled
}
