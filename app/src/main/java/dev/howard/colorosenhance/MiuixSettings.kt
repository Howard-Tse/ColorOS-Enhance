package dev.howard.colorosenhance

import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.controlcenter.FreeTileSnapshot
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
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
        mutableIntStateOf(preferences.getInt(SettingsPresentation.NAVIGATION_STYLE,
            if (preferences.getBoolean("liquid_navigation", false)) 2 else 0).coerceIn(0, 2))
    }
    var navigationLabels by rememberSaveable {
        mutableIntStateOf(preferences.getInt(SettingsPresentation.NAVIGATION_LABELS, 0).coerceIn(0, 2))
    }
    val systemAccent = remember(update) { app.usesSystemAccent() }
    val accent = remember(update) { app.settingsAccent() }
    val style = remember(update) { app.settingsStyle() }
    var appearance by rememberSaveable { mutableIntStateOf(preferences.getInt("appearance", 0).coerceIn(0, 2)) }
    LaunchedEffect(update) {
        navigationStyle = preferences.getInt(SettingsPresentation.NAVIGATION_STYLE,
            if (preferences.getBoolean("liquid_navigation", false)) 2 else 0).coerceIn(0, 2)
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
        if (iconSlot != null) IconStyleCatalog.title(iconSlot)
        else notificationApp?.let { dev.howard.colorosenhance.notifications.NotificationAppLabels.label(activity, it) }
            ?: page?.title() ?: BuildConfig.MODULE_NAME
    }
    fun open(target: String, tab: Int = 0) {
        activity.openPage(target, tab, null)
    }
    fun feedback(status: String) {
        // Read acknowledged data in this same composition after a commit, so slider release
        // cannot briefly reveal the old parent snapshot while the app observer is still queued.
        localUpdate++
        if (status != "ok") toast(activity, resultMessage(status))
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
                Scaffold(
                    modifier = Modifier.fillMaxSize().then(recording),
                    containerColor = SettingsColors.surface,
                    topBar = {
                        SettingsToolbar(if (root && rootTab == 0) BuildConfig.MODULE_NAME else if (root) rootTabs[rootTab].first else title,
                            onBack = if (root) null else activity::finish,
                            contentGutter = if (route == "icons_order" || route == "cloud_notification_apps")
                                SettingsAppListGutter else SettingsPageGutter) {
                            if (route == "icons_styles" && iconSlot == null)
                                IconSearchAction(searchIcons) { searchIcons = !searchIcons }
                            if (!root) SettingsRestartMenu(route, !restarting) { action ->
                                modal = SettingsModal.Confirm(action.menuTitle(), action.confirmation()) {
                                    restartRequested = app.restart(action)
                                }
                            }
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
                                                toast(activity, "界面风格未保存，请重试。")
                                        },
                                        onAccent = { useSystem, color ->
                                            if (!app.setSettingsAccent(useSystem, color))
                                                toast(activity, "强调色未保存，请重试。")
                                        },
                                        onNavigationStyle = { mode ->
                                            if (preferences.edit().putInt(SettingsPresentation.NAVIGATION_STYLE, mode)
                                                    .putBoolean("liquid_navigation", mode == 2).commit()) navigationStyle = mode
                                            else toast(activity, "底栏样式未保存，请重试。")
                                        },
                                        onNavigationLabels = { mode ->
                                            if (preferences.edit().putInt(SettingsPresentation.NAVIGATION_LABELS, mode).commit()) navigationLabels = mode
                                            else toast(activity, "底栏标签未保存，请重试。")
                                        },
                                        onAppearance = { mode ->
                                            if (preferences.edit().putInt("appearance", mode).commit()) appearance = mode
                                        }, onModal = { modal = it }, onStatus = ::feedback)
                                }
                            }
                        }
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
            is SettingsModal.Confirm -> WindowDialog(show = true, title = current.title, summary = current.message, onDismissRequest = { modal = null }) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton("取消", { modal = null }, Modifier.weight(1f))
                    TextButton("确定", { modal = null; current.confirm() }, Modifier.weight(1f))
                }
            }
            is SettingsModal.Notifications -> dev.howard.colorosenhance.notifications.NotificationSelectionDialog(
                current.rules, close = { modal = null }, save = { encoded ->
                    feedback(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                        encoded, current.revision))
                })
            SettingsModal.Licenses -> WindowDialog(show = true, title = "开源许可", onDismissRequest = { modal = null }) {
                Column(Modifier.heightIn(max = 420.dp).verticalScrollCompat()) {
                    Text(remember { activity.assets.open("licenses/NOTICE.txt").bufferedReader().use { it.readText() } }, fontSize = 14.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/project-mit.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/materialkolor-mit.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    Spacer(Modifier.height(16.dp))
                    Text(remember { activity.assets.open("licenses/ui-apache-2.0.txt").bufferedReader().use { it.readText() } }, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    TextButton("知道了", { modal = null }, Modifier.fillMaxWidth())
                }
            }
        }
        if (launchRelease != null) WindowDialog(show = true,
            title = "${if (launchRelease.prerelease()) "发现预发布版" else "发现新版本"} ${launchRelease.versionName()}",
            summary = "当前版本 ${BuildConfig.VERSION_NAME}", onDismissRequest = { app.launchUpdates().dismiss() }) {
            if (launchRelease.hasNotes()) Column(Modifier.heightIn(max = 320.dp).verticalScrollCompat()) {
                dev.howard.colorosenhance.updates.ReleaseNotesText(launchRelease, Modifier.padding(top = 12.dp))
            }
            TextButton("跳过此版本", { app.skipRelease(launchRelease.versionCode()) },
                Modifier.fillMaxWidth().padding(top = 12.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("稍后", { app.launchUpdates().dismiss() }, Modifier.weight(1f))
                TextButton("查看更新", {
                    app.launchUpdates().dismiss()
                    dev.howard.colorosenhance.updates.UpdateLinks.check(activity)
                }, Modifier.weight(1f))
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
                        Text(if (uncertain > 0) "已确认开启的增强" else "已开启的增强", fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(if (connected) "$enabled" else "—", fontSize = 52.sp, fontWeight = FontWeight.Medium)
                            Text(" / ${SettingsCatalog.GROUPS.size}", Modifier.padding(bottom = 10.dp), fontSize = 19.sp, color = colors.onSurfaceVariantSummary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(if (connected) Color(0xff2cac7d) else colors.onSurfaceVariantSummary))
                            Text(if (connected) "配置服务已连接" else "等待连接配置服务", fontSize = 13.sp)
                        }
                        if (uncertain > 0) Text("另有 $uncertain 组保存状态未确认", Modifier.padding(top = 6.dp), fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    }
                    Image(SettingsIcons.icon("cloud"), null, Modifier.align(Alignment.TopEnd).size(78.dp), colorFilter = ColorFilter.tint(colors.primary.copy(alpha = .35f)))
                }
            }
        }
        if (!connected) item("connection") {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(title = "连接 LSPosed 后配置功能", summary = "在 LSPosed 启用本模块并确认作用域，按提示重启。连接状态仅表示配置服务可用。")
            }
        }
        item("version") {
            val updates = app.launchUpdates()
            val release = updates.latest()?.release()
            val summary = when {
                release?.newerThan(BuildConfig.VERSION_CODE.toLong()) == true ->
                    "${if (release.prerelease()) "有新预发布版" else "有新版本"} ${release.versionName()}"
                updates.running() -> "正在检查更新…"
                release != null -> "已是当前渠道的最新版本"
                updates.checked() -> "暂时无法获取更新"
                else -> "查看更新"
            }
            Card(Modifier.fillMaxWidth(), onClick = { dev.howard.colorosenhance.updates.UpdateLinks.check(context) }, pressAnimation = true) {
                BasicComponent("版本 ${BuildConfig.VERSION_NAME}", summary, startAction = { SettingsIcon("version", null) },
                    endActions = { Text("›", color = colors.onSurfaceVariantSummary) })
            }
        }
        item("heading") { SectionHeading("常用入口") }
        items(SettingsLayout.HOME_GROUPS.chunked(2), key = { it.joinToString() }) { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                keys.forEach { key ->
                    val group = SettingsCatalog.find(key)
                    Card(Modifier.weight(1f), insideMargin = PaddingValues(18.dp), onClick = { open(key) }, pressAnimation = true) {
                        SettingsIcon(key, null, Modifier.size(28.dp))
                        Text(group.title(), Modifier.padding(top = 16.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(featureStatus(controller.state(key)), Modifier.padding(top = 5.dp), fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    }
                }
            }
        }
        item("tip") {
            Text("设置自动保存。更新模块或首次启用部分增强后，按页面说明重启对应作用域。", Modifier.padding(horizontal = 8.dp, vertical = 12.dp), fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun FeatureLibrary(context: MainActivity, modifier: Modifier, open: (String, Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query) { SettingsSearch.search(context, query) }
    LazyColumn(modifier, contentPadding = rootPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("search") { SettingsSearchBar(query, { query = it }, "搜索功能", Modifier.testTag("feature_search")) }
        if (query.isNotBlank()) {
            item("results_title") { SectionHeading("搜索结果 · ${matches.size}") }
            items(matches, key = { "${it.route()}:${it.title()}:${it.summary()}:${it.iconSlot()}" }) { result ->
                Card { NavigationRow(result.title(), result.summary().substringBefore('\n'), {
                    result.iconSlot()?.let(context::openIconStyle) ?: open(result.route(), result.tab())
                }) }
            }
            if (matches.isEmpty()) item("empty") { Text("没有找到匹配的功能", Modifier.padding(18.dp), color = SettingsColors.onSurfaceVariantSummary) }
        } else {
            listOf("界面与显示" to SettingsLayout.DISPLAY_GROUPS, "系统与安全" to SettingsLayout.SYSTEM_GROUPS).forEach { (title, keys) ->
                item("heading:$title") { SectionHeading(title) }
                item("category:$title") {
                    Card(Modifier.fillMaxWidth()) {
                        keys.forEach { key ->
                            val page = SettingsLayout.page(key)
                            NavigationRow(page.title(), null, { open(key, 0) }, key)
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
    LazyColumn(modifier, contentPadding = rootPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("appearance_title") { SectionHeading("应用外观") }
        item("appearance") {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice("界面风格", listOf("Miuix", "Material 3"), if (style == SettingsPresentation.MATERIAL) 1 else 0, onStyle)
                SettingsChoice("明暗模式", listOf("跟随系统", "浅色", "深色"), appearance, onAppearance)
                SwitchPreference(systemAccent, { onAccent(it, accent) }, "使用系统强调色")
                if (!systemAccent) SettingsChoice("强调色", SettingsPresentation.ACCENTS, accent, { onAccent(false, it) })
            }
        }
        item("navigation_heading") { SectionHeading("底部导航") }
        item("navigation") {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice("底栏样式", SettingsPresentation.NAVIGATION_STYLES, navigationStyle, onNavigationStyle)
                SettingsChoice("底栏标签", SettingsPresentation.NAVIGATION_LABEL_OPTIONS, navigationLabels, onNavigationLabels)
            }
        }
        item("entry_title") { SectionHeading("入口与显示") }
        item("entries") {
            Card(Modifier.fillMaxWidth()) {
                SwitchPreference(management.getBoolean("launcher_visible", true), { onStatus(if (app.setLauncherVisible(it)) "ok" else "failed") }, "显示桌面图标",
                    summary = "隐藏后仍可从系统设置或 LSPosed 打开。", modifier = Modifier.testTag("launcher_visible"))
                SwitchPreference(integration.values()["show_entry"] as? Boolean ?: true,
                    { onStatus(controller.toggle("integration", "show_entry", it)) }, "在系统设置中显示入口",
                    summary = "设置 → 系统与更新 → ${BuildConfig.MODULE_NAME}", enabled = integration.writable())
                NavigationRow("打开系统设置", "在「系统与更新」中进入 ${BuildConfig.MODULE_NAME}", {
                    try { activity.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                    catch (_: RuntimeException) { toast(activity, "暂时无法打开系统设置，请从系统设置中进入。") }
                })
            }
        }
        item("scope_title") { SectionHeading("LSPosed 作用域") }
        item("scope_request") {
            Card(Modifier.fillMaxWidth()) {
                val scopeAvailable = management.getBoolean("scope_request_available")
                val scopeRunning = management.getBoolean("scope_request_running")
                BasicComponent(title = if (scopeRunning) "正在申请作用域…" else "一键申请作用域",
                    summary = if (scopeAvailable) "补申请此设备尚未授权的模块作用域，包括小横条转场所需的系统桌面。需在 LSPosed 确认。"
                        else "请在 LSPosed 启用本模块以连接服务。",
                    enabled = scopeAvailable && !scopeRunning, onClick = app::requestScopes)
                val message = management.getString("scope_request_message").orEmpty()
                if (message.isNotBlank()) Text(message, Modifier.padding(16.dp), fontSize = 13.sp)
            }
        }
        item("apply_title") { SectionHeading("应用更改") }
        item("restart") {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(title = if (app.restarting) "正在重启…" else "重启系统界面", summary = "状态栏与锁屏将短暂重新加载。需要 root 授权。",
                    enabled = !app.anyRestarting(), onClick = {
                        onModal(SettingsModal.Confirm("重启系统界面", "状态栏与锁屏会短暂重新加载。首次使用需在 KernelSU 中允许本应用 root 权限。", app::restartSystemUi))
                    })
                val restartScopes = ScopeRestarter.Action.STANDARD
                BasicComponent(title = restartScopes.menuTitle(), summary = restartScopes.targetSummary(), enabled = !app.anyRestarting(), onClick = {
                    onModal(SettingsModal.Confirm(restartScopes.menuTitle(), restartScopes.confirmation()) { app.restartScopes() })
                })
                val message = management.getString("restart_message", "").orEmpty()
                if (message.isNotBlank()) Text(message, Modifier.padding(16.dp), fontSize = 13.sp)
            }
        }
        item("restart_help") { Text("SIM PIN 开机验证、安装器替换和跳过 ADB 安装确认首次加载时需要完整重启手机。", Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary) }
        item("backup") {
            Card(Modifier.fillMaxWidth()) {
                NavigationRow("设置备份与恢复", "导入或导出设置文件", { SettingsRoutes.openBackup(activity) })
                NavigationRow(SettingsRoutes.RESET_TITLE, "保留 LSPosed 作用域，可选择清除 SIM PIN 凭据",
                    { SettingsRoutes.openReset(activity) })
            }
        }
        item("about_title") { SectionHeading("关于") }
        item("migration") { Card(Modifier.fillMaxWidth()) {
            NavigationRow("旧版设置迁移", "自动识别旧包配置与启用状态", {
                activity.startActivity(Intent(activity, dev.howard.colorosenhance.migration.MigrationActivity::class.java))
            })
        } }
        item("about") {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(title = BuildConfig.MODULE_NAME, summary = "${BuildConfig.VERSION_NAME} · 适用于 ColorOS 16 / 17 的 LSPosed 模块")
                NavigationRow("检查更新", "当前版本 ${BuildConfig.VERSION_NAME} · 手动检查与版本选项", { dev.howard.colorosenhance.updates.UpdateLinks.check(activity) })
                NavigationRow("GitHub 仓库", "源码、使用说明与问题反馈", { dev.howard.colorosenhance.updates.UpdateLinks.repository(activity) })
                NavigationRow("酷安反馈", null, { dev.howard.colorosenhance.updates.UpdateLinks.coolapkFeedback(activity) })
                NavigationRow("QQ 交流群", "模块交流与问题反馈", { dev.howard.colorosenhance.updates.UpdateLinks.joinQqGroup(activity) })
                NavigationRow("开源许可", "MIT · 第三方许可", { onModal(SettingsModal.Licenses) })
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
        it.route() != "cloud_notification_apps" && it.route() != "icons_order"
                && (it.route() != "cloud_landscape" || state.values()["landscape_follow_portrait"] != true)
    }
    val listState = rememberLazyListState()
    val coroutine = rememberCoroutineScope()
    LazyColumn(modifier, state = listState, contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter, 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (page.route() == page.group() && !navigationPage) item("master") {
            FeatureMaster(catalog, state, controller, onStatus)
        }
        if (!state.writable()) item("readonly") {
            Text(if (state.revision() < 0) "配置服务未连接，当前仅供查看。" else "保存状态未确认，已暂停修改。请重新连接配置服务后重试。",
                Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
        }
        if (!dockPage && (sceneSetup.isNotEmpty() || children.isNotEmpty())) item("subpages") {
            Card(Modifier.fillMaxWidth()) {
                sceneSetup.forEach { item ->
                    key(item.key()) { SettingItem(page.group(), item, state, controller, onModal, onStatus) }
                }
                children.forEach { child ->
                    val summary = if (child.route() == "icons_styles") "图标外观、网络与电池、仅下拉后显示或始终隐藏" else null
                    NavigationRow(child.title(), summary, { open(child.route()) })
                }
            }
        }
        if (page.route() == "icons") item("icon_actions") {
            Card(Modifier.fillMaxWidth()) {
                val config = StatusIconConfig.from(state.values())
                SettingsChoice("蓝牙显示规则", StatusIconConfig.BLUETOOTH_LABELS.toList(), config.bluetoothMode(),
                    { index -> onStatus(controller.put("icons", "bluetooth_mode", index, state.revision())) },
                    enabled = state.writable() && config.enabled())
                MobileSignalChoice(state, controller, onStatus)
            }
        }
        if (page.route() == "icons") item("carrier_names") {
            Card(Modifier.fillMaxWidth()) {
                val mobile = MobileDisplay.from(state.values())
                val editable = state.writable() && state.values()["enabled"] == true
                for ((key, title, value) in listOf(Triple(MobileDisplay.PANEL, "下拉面板运营商名称", mobile.panel()),
                    Triple(MobileDisplay.LOCK, "锁屏运营商名称", mobile.lock()))) {
                    NavigationRow(title, value.ifBlank { "跟随系统" }, {
                        onModal(SettingsModal.Carrier(key, title, state.revision(), value))
                    }, enabled = editable)
                }
                SwitchPreference(mobile.keepPrompts(), {
                    onStatus(controller.put("icons", MobileDisplay.PROMPTS, it, state.revision()))
                }, "保留系统提示", summary = "在下拉面板和锁屏上保留飞行模式、无 SIM 卡、仅限紧急呼叫等提示。", enabled = editable)
            }
        }
        if (page.route() == "icons") item("icon_order") {
            Card(Modifier.fillMaxWidth()) {
                visibleItems.firstOrNull { it.key() == "order_enabled" }?.let { item ->
                    SettingItem(page.group(), item, state, controller, onModal, onStatus)
                }
                NavigationRow("编辑图标顺序", "开启上方开关后应用排序。", { open("icons_order") }, enabled = state.writable())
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
                if (available == null) BasicComponent("选择安装器", InstallerChoices.describe(activity, selected), enabled = false)
                else SettingsChoice("选择安装器", listOf("跟随系统") + available.map { it.display() },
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
                        Text("点按预览锁屏与解锁，长按预览最近任务", Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                            fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
                }
                if (tabs.isNotEmpty()) SettingsTabHeader(tabs, selectedTab) {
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
                item("heading:$section") { SectionHeading(section) }
                item("section:$section") { FeatureSection(page, items, false, state, controller, onModal, onStatus) }
            }
        } else item("category_content") {
            SettingsTabTransition(selectedTab, { it }) { tab ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (navigationPage && tab == SettingsPresentation.NAVIGATION_TRANSITION_TAB)
                        FeatureMaster(catalog, state, controller, onStatus)
                    val pageSections = settings.filter { SettingsPresentation.itemTab(page.route(), it) == tab }.groupBy { it.section() }
                    if (page.route() == "cloud_media" && tab != 0 && pageSections.isEmpty())
                        BasicComponent("开启媒体实时律动后可调整此分类")
                    pageSections.forEach { (section, items) ->
                        key(section) {
                            if (pageSections.size > 1) SectionHeading(section)
                            FeatureSection(page, items, page.route() == "cloud_media" && tab == 1 && section == "媒体实时律动参数",
                                state, controller, onModal, onStatus,
                                if (navigationPage && section == SettingsCatalog.NAVIGATION_LAYOUT_SECTION) {
                                    { dev.howard.colorosenhance.settings.SettingsRoutes.openNavigationInsetRules(activity) }
                                } else null)
                        }
                    }
                    if (page.route() == SettingsLayout.DOCK_ADVANCED && tab == 3) {
                        Card(Modifier.fillMaxWidth()) {
                            NavigationRow("桌面隐藏小横条", "前往导航栏的显示设置。",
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
                NavigationRow(advanced.title(), advanced.summary(), { open(advanced.route()) })
            }
        }
        if (page.route() == "sim") item("sim_management") {
            SimSettingsContent(activity.application as EnhanceApplication)
        }
        if (page.route() == "installer") item("installer_help") {
            BasicComponent(title = "应用安装使用说明", summary = "首次使用需勾选系统框架并完整重启手机。", tip = SettingsCatalog.INSTALLER_HELP)
        }
        if (scenePage) item("scene_help") {
            Text("保持显示优先于动画补全。锁屏、息屏、隐私状态与迷你胶囊保持系统处理。", Modifier.padding(10.dp), fontSize = 12.sp, color = SettingsColors.onSurfaceVariantSummary)
        }
        if (page.route() == ControlCenterConfig.GROUP) item("align_free_tiles") {
            TextButton(FreeTileSnapshot.RESET_TITLE, {
                onModal(SettingsModal.Confirm(FreeTileSnapshot.RESET_TITLE, FreeTileSnapshot.RESET_MESSAGE) {
                    onStatus(controller.put(page.group(), FreeTileSnapshot.KEY, FreeTileSnapshot.EMPTY, state.revision()))
                })
            }, Modifier.fillMaxWidth(), enabled = state.writable())
        }
        if (SettingsLayout.showGroupReset(page.route())) item("reset") {
            Spacer(Modifier.height(10.dp))
            TextButton("恢复本组默认设置", {
                onModal(SettingsModal.Confirm("重置${catalog.title()}", "关闭本组增强并恢复参数默认值，保留其他分组。") {
                    onStatus(controller.reset(page.group(), state.revision()))
                })
            }, Modifier.fillMaxWidth(), enabled = state.writable())
        }
    }
}

@Composable
private fun FeatureMaster(group: SettingsCatalog.Group, state: SettingsCoordinator.State,
                          controller: SettingsUiController, onStatus: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SwitchPreference(state.values()["enabled"] == true, { onStatus(controller.toggle(group.key(), "enabled", it)) },
            SettingsCatalog.masterTitle(group), summary = SettingsLayout.masterSummary(group),
            enabled = state.writable(), modifier = Modifier.testTag("enabled"))
    }
}

@Composable
private fun FeatureSection(page: SettingsLayout.Page, items: List<SettingsCatalog.Item>, showBands: Boolean,
                           state: SettingsCoordinator.State, controller: SettingsUiController,
                           onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit,
                           openInsetRules: (() -> Unit)? = null) {
    Card(Modifier.fillMaxWidth()) {
        items.forEach { item -> key(item.key()) { SettingItem(page.group(), item, state, controller, onModal, onStatus) } }
        if (openInsetRules != null) {
            BasicComponent("按应用与页面设置留白", SettingsCatalog.NAVIGATION_INSET_RULES_HELP,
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
                BasicComponent(title = option.title(), summary = DockConfig.colorLabel(option.key(), current),
                    enabled = state.writable(), modifier = Modifier.testTag(option.key()), onClick = {
                        val latest = controller.state(page.group())
                        onModal(SettingsModal.HandleColor(page.group(), option, latest.revision(),
                            NavigationAppearance.storedColor(latest.values(), option.key())))
                    })
            }
        }
        if (showBands) {
            val editable = state.writable() && SettingsCatalog.controlEnabled("cloud", MediaWaveBands.KEY, state.values())
            BasicComponent(title = SettingsCatalog.WAVE_BANDS_TITLE,
                summary = SettingsCatalog.waveBandsSummary(MediaWaveBands.from(state.values())),
                enabled = editable, modifier = Modifier.testTag(MediaWaveBands.KEY), onClick = {
                    val latest = controller.state("cloud")
                    onModal(SettingsModal.Bands(latest.revision(), MediaWaveBands.from(latest.values())))
                })
            BasicComponent(title = SettingsCatalog.WAVE_RESET_TITLE, summary = SettingsCatalog.WAVE_RESET_HELP,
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
            SectionHeading(if (tab == 1 && heading == "原通知处理") "显示位置" else heading)
            Card(Modifier.fillMaxWidth()) {
                options.forEach { option ->
                    if (option.toggle()) SwitchPreference(option.selection(rules) == 1, { checked ->
                        onStatus(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                            option.change(rules, if (checked) 1 else 0).encode(), state.revision()))
                    }, option.title(), summary = SettingsPresentation.summary(option.key(), option.summary()),
                        tip = SettingsPresentation.help(option.key(), option.summary()), enabled = state.writable() && option.available(rules))
                    else SettingsChoice(option.title(), option.labels(), option.selection(rules), { index ->
                        onStatus(controller.put("cloud", dev.howard.colorosenhance.notifications.NotificationCloudRules.KEY,
                            option.change(rules, index).encode(), state.revision()))
                    }, enabled = state.writable() && option.available(rules))
                    if (option.key() == "denylist") BasicComponent(title = "选择应用", summary = if (rules.denylist()) "黑名单 · ${rules.denied().size} 个应用" else "白名单 · ${rules.allowed().size} 个应用",
                        enabled = state.writable(), onClick = { onModal(SettingsModal.Notifications(state.revision(), rules)) })
                }
            }
        }
    }
    if (tab == 0) {
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(title = "逐应用设置", enabled = state.writable(),
                tip = "选择应用后可查询渠道名称与 ID。应用尚未创建渠道时，先发一条通知再刷新。",
                onClick = { open("cloud_notification_apps") })
            BasicComponent(title = "发送模块自测通知", summary = "仅使用模块自己的通知验证内容、进度、按钮与撤销", onClick = {
                activity.startActivity(android.content.Intent(activity, dev.howard.colorosenhance.notifications.NotificationTestActivity::class.java))
            })
        }
    }
}

@Composable
internal fun SettingItem(group: String, item: SettingsCatalog.Item, state: SettingsCoordinator.State,
                        controller: SettingsUiController, onModal: (SettingsModal) -> Unit, onStatus: (String) -> Unit) {
    val enabled = state.writable() && SettingsCatalog.controlEnabled(group, item.key(), state.values())
    val options = item.options()
    if (options.isNotEmpty()) {
        SettingsChoice(item.title(), options, item.selectedOption(state.values()),
            { index -> onStatus(controller.put(group, item.key(), index, state.revision())) },
            modifier = Modifier.testTag(item.key()), enabled = enabled,
            summary = if (item.key() == NavigationFollowModule.BACK_MATERIAL)
                options[item.selectedOption(state.values())] + "\n" + SettingsCatalog.SIDE_BACK_HINT else null)
        if (item.key() == NavigationLongPress.ACTION) {
            val context = LocalContext.current
            NavigationLongPress.help(item.selectedOption(state.values()))?.let { help ->
                BasicComponent(NavigationLongPress.SETTINGS_TITLE, help,
                    onClick = { dev.howard.colorosenhance.settings.SettingsRoutes.openAssistantSettings(context) })
            }
        }
        return
    }
    val description = item.summary(state.values())
    val summary = SettingsPresentation.summary(item.key(), description)
    val tip = SettingsPresentation.help(item.key(), description)
    val toggle: (Boolean) -> Unit = { onStatus(controller.toggle(group, item.key(), it)) }
    if (!item.adjustable()) {
        SwitchPreference(item.checked(state.values()), toggle, item.title(), summary = summary, tip = tip,
            enabled = enabled, modifier = Modifier.testTag(item.key()))
        return
    }
    val scale = NumberScale(item)
    val value = scale.align((state.values()[item.valueKey()] as? Number)?.toInt() ?: scale.default)
    val editable = enabled && item.valueEnabled(state.values())
    var revision by remember(item.key()) { mutableLongStateOf(-1L) }
    NumberSlider(item.title(), scale, value, editable, tag = item.valueKey(),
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
    SettingsChoice("多卡信号显示", MobileDisplay.SOURCES, MobileDisplay.from(state.values()).source(),
        { feedback(controller.put("icons", MobileDisplay.SOURCE, it, state.revision())) },
        enabled = state.writable() && state.values()["enabled"] == true)
}

@Composable
private fun CarrierDialog(dialog: SettingsModal.Carrier, controller: SettingsUiController, dismiss: () -> Unit, feedback: (String) -> Unit) {
    var input by remember(dialog.key) { mutableStateOf(dialog.value) }
    WindowDialog(show = true, title = dialog.title, summary = "替换整行运营商名称，最多 64 个字符。留空跟随系统。", onDismissRequest = dismiss) {
        Column(Modifier.imePadding()) {
            TextField(value = input, onValueChange = { if (MobileDisplay.valid(dialog.key, it)) input = it },
                label = "自定义名称", singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("取消", dismiss, Modifier.weight(1f))
                TextButton("清空", { input = "" }, Modifier.weight(1f))
                TextButton("保存", {
                    feedback(controller.put("icons", dialog.key, input.trim(), dialog.revision))
                    dismiss()
                }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NumberDialog(dialog: SettingsModal.Number, controller: SettingsUiController, dismiss: () -> Unit, feedback: (String) -> Unit) {
    val anchor = LocalView.current
    NumberInputDialog(dialog.item.title(), NumberScale(dialog.item), dialog.value, dismiss) {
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
    WindowDialog(show = true, title = SettingsCatalog.WAVE_BANDS_TITLE, summary = SettingsCatalog.WAVE_BANDS_HELP,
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
                    }, label = SettingsCatalog.waveBandEdgeTitle(index, dialog.bands.count()), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("wave_edge_$index"))
                }
            }
            if (error || parsed == null) Text(SettingsCatalog.WAVE_BANDS_ERROR, Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color(0xffc24747))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton("恢复默认", { save(MediaWaveBands.DEFAULTS.expandedTo(dialog.bands.count())) }, Modifier.weight(1.6f))
                TextButton("取消", dismiss, Modifier.weight(1f))
                TextButton("保存", {
                    val bands = MediaWaveBands.parse(inputs.joinToString(","))
                    if (bands == null) error = true else save(bands)
                }, Modifier.weight(1f))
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
            Text("正在连接配置服务…", color = SettingsColors.onSurfaceVariantSummary)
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
            toast(activity, "规则过多，请减少所选应用或渠道例外后重试。")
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
    "conflict" -> "配置已在另一页面更改，请重新操作。"
    "uncertain" -> "保存状态未确认，请重新连接配置服务后重试。"
    "unavailable" -> "配置服务未连接，设置未保存。"
    "invalid" -> "配置已更改或数值无效，请重新操作。"
    else -> "设置未保存，请重试。"
}
private fun featureStatus(state: SettingsCoordinator.State) = when {
    state.revision() < 0 -> "未连接"
    !state.writable() -> "状态未确认"
    state.values()["enabled"] == true -> "已开启"
    else -> "未开启"
}
