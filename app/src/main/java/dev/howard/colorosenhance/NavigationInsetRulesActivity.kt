package dev.howard.colorosenhance

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import dev.howard.colorosenhance.navigation.NavigationBottomInset
import dev.howard.colorosenhance.navigation.NavigationFollowModule
import dev.howard.colorosenhance.navigation.NavigationInsetAccessibilityService
import dev.howard.colorosenhance.navigation.NavigationInsetMarkerProvider
import dev.howard.colorosenhance.navigation.NavigationInsetRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Scaffold

abstract class NavigationInsetSettingsActivity : ComponentActivity() {
    internal val app get() = application as EnhanceApplication
    private val refresh = Runnable { runOnUiThread { reload() } }
    internal var rulesState by mutableStateOf<SettingsCoordinator.State?>(null)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
    }

    override fun onStart() {
        super.onStart()
        app.observe(refresh)
        reload()
    }

    override fun onStop() {
        app.removeObserver(refresh)
        super.onStop()
    }

    protected fun reload() {
        rulesState = app.settings().read(NavigationFollowModule.GROUP)
    }
}

class NavigationInsetRulesActivity : NavigationInsetSettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val presets = ViewModelProvider(this)[NavigationInsetPresetModel::class.java]
        setContent { InsetApplicationListPage(this, presets) }
    }

    override fun onResume() {
        super.onResume()
        // The SystemUI picker still returns to the existing exported settings entry.
        val activity = NavigationInsetMarkerProvider.takeActivitySelection()
        val control = NavigationInsetAccessibilityService.takeSelection()
        when {
            activity != null -> openApp(activity.pkg(), NavigationInsetAppActivity.PICKED_ACTIVITY, activity.activity())
            control != null -> openApp(control.pkg(), NavigationInsetAppActivity.PICKED_CONTROL, control.id())
        }
    }

    internal fun openApp(pkg: String, selectionKey: String? = null, selection: String? = null) {
        if (!NavigationInsetRules.validPackage(pkg)) return
        startActivity(Intent(this, NavigationInsetAppActivity::class.java).apply {
            putExtra(NavigationInsetAppActivity.PACKAGE, pkg)
            if (selectionKey != null && selection != null) putExtra(selectionKey, selection)
        })
    }
}

class NavigationInsetAppActivity : NavigationInsetSettingsActivity() {
    internal var accessibilityReady by mutableStateOf(false)
        private set
    internal var request by mutableStateOf<InsetRuleRequest?>(null)
        private set
    private var recording = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(PACKAGE)
        if (pkg == null || !NavigationInsetRules.validPackage(pkg)) {
            finish()
            return
        }
        recording = savedInstanceState?.getBoolean("recording") ?: false
        if (savedInstanceState == null) {
            request = intent.getStringExtra(PICKED_ACTIVITY)?.let { InsetRuleRequest.Activity(it) }
                ?: intent.getStringExtra(PICKED_CONTROL)?.let { InsetRuleRequest.Control(it) }
        }
        setContent { InsetApplicationDetailPage(this, pkg) }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        reload()
        accessibilityReady = NavigationInsetAccessibilityService.enabled(this)
        val pkg = intent.getStringExtra(PACKAGE)
        val activity = NavigationInsetMarkerProvider.takeActivitySelection()?.takeIf { it.pkg() == pkg }
        val control = NavigationInsetAccessibilityService.takeSelection()?.takeIf { it.pkg() == pkg }
        when {
            activity != null -> request = InsetRuleRequest.Activity(activity.activity())
            control != null -> request = InsetRuleRequest.Control(control.id())
            recording -> request = InsetRuleRequest.Recorded(NavigationInsetMarkerProvider.finishActivityCapture(this, pkg))
        }
        recording = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("recording", recording)
        super.onSaveInstanceState(outState)
    }

    internal fun clearRequest() { request = null }

    internal fun edit(pkg: String, update: (NavigationInsetRules.Profile) -> NavigationInsetRules.Profile?): Boolean {
        val state = app.settings().read(NavigationFollowModule.GROUP) ?: return false
        val rules = NavigationInsetRules.from(state.values()[NavigationInsetRules.KEY])
        val current = rules.apps()[pkg] ?: NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, emptyList())
        val result = app.settings().write(NavigationFollowModule.GROUP, NavigationInsetRules.KEY,
            rules.replace(pkg, update(current)).encode(), state.revision())
        if (result.status() != "ok") message("无法保存规则，请检查配置服务或规则数量。")
        reload()
        return result.status() == "ok"
    }

    internal fun openAccessibility() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        catch (_: RuntimeException) { message("无法打开无障碍设置。") }
    }

    internal fun selectControl(pkg: String) {
        if (!NavigationInsetAccessibilityService.beginCapture(pkg)) {
            message("留白无障碍服务尚未连接，请在系统设置中启用。")
            return
        }
        openTarget(pkg, "打开目标页面，点按屏幕上的「选择控件」。")
    }

    internal fun recordActivities(pkg: String) {
        if (!NavigationInsetMarkerProvider.beginActivityCapture(this, pkg)) return
        recording = true
        openTarget(pkg, "进入目标页面后，点悬浮窗的「选取」，也可手动返回查看记录。")
    }

    private fun openTarget(pkg: String, instructions: String) {
        message(instructions)
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) moveTaskToBack(true)
        else {
            try { startActivity(launch) }
            catch (_: RuntimeException) { moveTaskToBack(true) }
        }
    }

    private fun message(text: String) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }

    companion object {
        internal const val PACKAGE = "package"
        internal const val PICKED_ACTIVITY = "picked_activity"
        internal const val PICKED_CONTROL = "picked_control"
    }
}

internal sealed interface InsetRuleRequest {
    data class Activity(val name: String) : InsetRuleRequest
    data class Control(val id: String) : InsetRuleRequest
    data class Recorded(val names: List<String>) : InsetRuleRequest
}

private data class InsetEdit(
    val id: String, val value: Int, val activity: Boolean = false, val fill: Boolean? = null
) {
    companion object {
        fun forActivity(name: String, profile: NavigationInsetRules.Profile) =
            InsetEdit(name, profile.activities()[name] ?: NavigationInsetRules.INHERIT, true,
                profile.footerOverrides()[name])

        val saver = Saver<InsetEdit?, Bundle>(
            save = { edit -> edit?.let {
                Bundle().apply {
                    putString("id", it.id)
                    putInt("value", it.value)
                    putBoolean("activity", it.activity)
                    it.fill?.let { fill -> putBoolean("fill", fill) }
                }
            } },
            restore = { InsetEdit(it.getString("id").orEmpty(), it.getInt("value"), it.getBoolean("activity"),
                if (it.containsKey("fill")) it.getBoolean("fill") else null) }
        )
    }
}

private data class InsetActivity(val name: String, val label: String?)

@Composable
private fun InsetSettingsPage(activity: NavigationInsetSettingsActivity, title: String, content: @Composable (PaddingValues) -> Unit) {
    val app = activity.app
    val appearance = remember { app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE)
        .getInt(SettingsBackup.APPEARANCE, 0) }
    val dark = appearance == 2 || appearance != 1 && isSystemInDarkTheme()
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    SettingsTheme(app.settingsStyle(), dark, app.usesSystemAccent(), app.settingsAccent()) {
        Scaffold(containerColor = SettingsColors.surface,
            topBar = { SettingsToolbar(title, activity::finish, contentGutter = SettingsAppListGutter) },
            contentWindowInsets = settingsPageSideInsets(), content = content)
    }
}

@Composable
private fun insetListPadding() = PaddingValues(SettingsAppListGutter, 8.dp, SettingsAppListGutter,
    28.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

@Composable
private fun InsetApplicationListPage(activity: NavigationInsetRulesActivity, presets: NavigationInsetPresetModel) {
    val state = activity.rulesState
    val rules = remember(state) { NavigationInsetRules.from(state?.values()?.get(NavigationInsetRules.KEY)) }
    val installed by installedSettingsApplications()
    var query by rememberSaveable { mutableStateOf("") }
    var onlyConfigured by rememberSaveable { mutableStateOf(false) }
    val allListState = rememberLazyListState()
    val configuredListState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val preset by presets.state.collectAsState()
    val entries = remember(installed, rules, query, onlyConfigured) {
        val apps = installed ?: return@remember emptyList()
        insetAppEntries(apps, rules, activity.packageName, onlyConfigured, query)
    }
    InsetSettingsPage(activity, "按应用与页面设置留白") { padding ->
        val body = Modifier.fillMaxSize().padding(padding)
        if (installed == null) {
            Box(body, contentAlignment = Alignment.Center) { SettingsProgress() }
            return@InsetSettingsPage
        }
        LazyColumn(body.imePadding(), state = if (onlyConfigured) configuredListState else allListState,
            contentPadding = insetListPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state?.values()?.get(NavigationBottomInset.ENABLED) != true) item("disabled") {
                BasicComponent("自定义导航栏底部留白尚未开启", "在导航小横条设置中开启后，应用规则才会生效。")
            }
            item("scope_hint") {
                Card {
                    BasicComponent("按窗口应用留白", "首次使用请在 LSPosed 勾选系统框架，再完整重启手机。")
                    BasicComponent("导入作者的配置", "预览并合并内置的应用与页面留白规则。",
                        enabled = !preset.working && state?.writable() == true,
                        onClick = { focus.clearFocus(); presets.load() })
                    if (preset.preview == null) {
                        if (preset.working) SettingsProgress()
                        else preset.message?.let { BasicComponent(it) }
                    }
                }
            }
            item("search") { SettingsSearchBar(query, { query = it }, "搜索应用名称或包名") }
            item("filter") {
                SettingsTabs(listOf("全部应用", "已配置"), if (onlyConfigured) 1 else 0, { onlyConfigured = it == 1 })
            }
            if (entries.isEmpty()) item("empty") {
                BasicComponent(if (onlyConfigured && query.isBlank()) "还没有已配置的应用" else "没有匹配的应用")
            }
            items(entries, key = SettingsApplication::pkg) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(entry.name, entry.pkg + "\n" + insetAppRuleSummary(rules.apps()[entry.pkg]),
                        startAction = { SettingsApplicationIcon(entry.pkg) },
                        endActions = { Text("›", color = SettingsColors.onSurfaceVariantSummary) },
                        onClick = { focus.clearFocus(); activity.openApp(entry.pkg) })
                }
            }
        }
        InsetPresetPreview(presets, preset, installed.orEmpty())
    }
}

internal fun insetAppEntries(apps: List<SettingsApplication>, rules: NavigationInsetRules, self: String,
                             onlyConfigured: Boolean, query: String): List<SettingsApplication> {
    val configured = rules.apps().keys
    val installed = apps.filter {
        it.pkg in configured || it.enabled && it.pkg != self && it.pkg != "com.android.systemui"
            && NavigationInsetRules.validPackage(it.pkg)
    }
    val known = installed.mapTo(hashSetOf(), SettingsApplication::pkg)
    val restored = (configured - known).sorted().map { SettingsApplication(it, it) }
    val term = query.trim()
    return (installed + restored)
        .filter { (!onlyConfigured || it.pkg in configured) &&
            (it.name.contains(term, ignoreCase = true) || it.pkg.contains(term, ignoreCase = true)) }
        .sortedBy { it.pkg !in configured }
}

internal fun insetAppRuleSummary(profile: NavigationInsetRules.Profile?): String {
    if (profile == null) return "未配置"
    return buildList {
        add(when (profile.dp()) {
            NavigationInsetRules.INHERIT -> "跟随全局"
            NavigationInsetRules.SYSTEM -> "保持原厂"
            else -> "自定义留白尺寸 ${insetLabel(profile.dp())}"
        })
        val count = profile.rules().size + profile.activityNames().size
        if (count > 0) add("$count 条规则")
        if (profile.defaultFooterFill()) add("强制取色补底")
    }.joinToString(" · ")
}

@Composable
private fun InsetApplicationDetailPage(activity: NavigationInsetAppActivity, pkg: String) {
    val app = activity.app
    val state = activity.rulesState
    val profile = remember(state, pkg) {
        NavigationInsetRules.from(state?.values()?.get(NavigationInsetRules.KEY)).apps()[pkg]
            ?: NavigationInsetRules.Profile(NavigationInsetRules.INHERIT, emptyList())
    }
    val writable = state?.writable() == true
    val title by produceState(pkg, app, pkg) {
        value = withContext(Dispatchers.IO) {
            val manager = app.packageManager
            runCatching { manager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                .loadLabel(manager).toString().ifBlank { pkg } }.getOrDefault(pkg)
        }
    }
    var draft by rememberSaveable(stateSaver = InsetEdit.saver) { mutableStateOf<InsetEdit?>(null) }
    var chooseActivity by rememberSaveable { mutableStateOf(false) }
    var recorded by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    LaunchedEffect(activity.request) {
        when (val request = activity.request) {
            is InsetRuleRequest.Activity -> {
                chooseActivity = false
                draft = InsetEdit.forActivity(request.name, profile)
            }
            is InsetRuleRequest.Control -> {
                chooseActivity = false
                val stored = profile.rules().firstOrNull { it.id() == request.id }
                draft = InsetEdit(request.id, stored?.dp() ?: 0)
            }
            is InsetRuleRequest.Recorded -> {
                recorded = ArrayList(request.names)
                chooseActivity = true
            }
            null -> return@LaunchedEffect
        }
        activity.clearRequest()
    }
    InsetSettingsPage(activity, title) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = insetListPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("app_section") { SectionHeading("应用默认") }
            item("default") {
                Card {
                    AppDefaultInset(prefKey = pkg, value = profile.dp(), writable = writable) { dp ->
                        activity.edit(pkg) { it.withDefault(dp) }
                    }
                    SwitchPreference(profile.defaultFooterFill(), { enabled ->
                        activity.edit(pkg) { it.withDefaultFooterFill(enabled) }
                    }, "应用默认强制取色补底",
                        summary = "竖屏手势导航时，对此应用有底部留白的页面取色。可在 Activity 规则中单独设置。",
                        enabled = writable)
                }
            }
            item("activity_section") { SectionHeading("Activity 规则") }
            item("activity_actions") {
                Card {
                    BasicComponent("选择 Activity", "从应用声明的界面列表添加留白规则。",
                        enabled = writable, onClick = { recorded = null; chooseActivity = true })
                    BasicComponent("从悬浮窗选取 Activity", "打开目标页面后点「选取」，会返回这里编辑留白。",
                        enabled = writable, onClick = { activity.recordActivities(pkg) })
                }
            }
            items(profile.activityNames().toList(), key = { "activity:" + it }) { name ->
                Card {
                    val edit = InsetEdit.forActivity(name, profile)
                    val fill = when (edit.fill) {
                        true -> " · 强制取色补底"
                        false -> " · 补底关闭"
                        null -> ""
                    }
                    BasicComponent(name.substringAfterLast('.'), "Activity · ${insetLabel(edit.value, edit.activity)}$fill",
                        enabled = writable, onClick = { draft = edit })
                }
            }
            item("control_section") { SectionHeading("控件规则") }
            item("control_action") {
                Card {
                    if (activity.accessibilityReady) {
                        BasicComponent("从页面选择控件", "进入目标页面后，点按悬浮的选择按钮。",
                            enabled = writable, onClick = { activity.selectControl(pkg) })
                    } else {
                        BasicComponent("开启控件匹配服务", "逐控件匹配需要在系统无障碍中启用本模块的留白服务。",
                            onClick = activity::openAccessibility)
                    }
                }
            }
            if (profile.activityNames().isNotEmpty() && profile.rules().isNotEmpty()) item("kind_priority") {
                BasicComponent("当前控件规则优先于 Activity 规则。")
            }
            if (profile.rules().size > 1) item("priority") { BasicComponent("多个控件同时可见时，靠前的规则优先。") }
            items(profile.rules(), key = { it.id() }) { rule ->
                Card {
                    BasicComponent(NavigationInsetRules.markerLabel(rule.id()), insetLabel(rule.dp()),
                        enabled = writable, onClick = { draft = InsetEdit(rule.id(), rule.dp()) })
                    if (profile.rules().firstOrNull()?.id() != rule.id()) {
                        TextButton("提高优先级", {
                            activity.edit(pkg) { latest ->
                                val list = latest.rules().toMutableList()
                                val index = list.indexOfFirst { it.id() == rule.id() }
                                if (index > 0) list.add(index - 1, list.removeAt(index))
                                latest.withRules(list)
                            }
                        }, enabled = writable)
                    }
                }
            }
        }
        if (chooseActivity) {
            InsetActivityPicker(app, pkg, recorded, { chooseActivity = false }) { name ->
                draft = InsetEdit.forActivity(name, profile)
                chooseActivity = false
            }
        }
        draft?.let { edit ->
            val existing = if (edit.activity) edit.id in profile.activityNames()
                else profile.rules().any { it.id() == edit.id }
            InsetValueDialog(edit, { draft = null }, { dp, fill ->
                if (activity.edit(pkg) { latest ->
                    if (edit.activity) latest.withActivity(edit.id, dp, fill)
                    else {
                        val list = latest.rules().toMutableList()
                        val index = list.indexOfFirst { it.id() == edit.id }
                        val rule = NavigationInsetRules.Rule(edit.id, dp)
                        if (index < 0) list.add(rule) else list[index] = rule
                        latest.withRules(list)
                    }
                }) draft = null
            }, if (!existing) null else {
                {
                    if (activity.edit(pkg) { latest ->
                        if (edit.activity) latest.withActivity(edit.id, null)
                        else latest.withRules(latest.rules().filter { it.id() != edit.id })
                    }) draft = null
                }
            })
        }
    }
}

@Composable
private fun AppDefaultInset(prefKey: String, value: Int, writable: Boolean, save: (Int) -> Unit) {
    var draftDp by rememberSaveable(prefKey) { mutableIntStateOf(value.coerceAtLeast(0)) }
    var dragging by remember(prefKey) { mutableStateOf(false) }
    LaunchedEffect(value, writable, dragging) {
        if (!writable) dragging = false
        if (value >= 0 && !dragging) draftDp = value
    }
    val mode = when (value) {
        NavigationInsetRules.INHERIT -> 0
        NavigationInsetRules.SYSTEM -> 1
        else -> 2
    }
    SettingsChoice("应用默认留白", listOf("跟随全局", "保持原厂", "自定义尺寸"), mode, { next ->
        if (next != mode) {
            dragging = false
            save(when (next) {
                0 -> NavigationInsetRules.INHERIT
                1 -> NavigationInsetRules.SYSTEM
                else -> draftDp
            })
        }
    }, enabled = writable)
    if (mode == 2) {
        val displayed = if (dragging) draftDp else value
        BasicComponent("留白高度", insetLabel(displayed))
        Slider(displayed.toFloat(), { height ->
            dragging = true
            draftDp = height.roundToInt()
        }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics {
            if (writable) setProgress { requested ->
                val dp = requested.roundToInt().coerceIn(0, NavigationBottomInset.MAX_DP)
                if (dp != value) save(dp)
                true
            }
        }, writable,
            0f..NavigationBottomInset.MAX_DP.toFloat(), NavigationBottomInset.MAX_DP - 1, {
                if (dragging && writable && draftDp != value) save(draftDp)
                dragging = false
            })
    }
}

@Composable
private fun InsetActivityPicker(
    app: EnhanceApplication, pkg: String, recorded: List<String>?, dismiss: () -> Unit, pick: (String) -> Unit
) {
    var query by rememberSaveable(pkg) { mutableStateOf("") }
    val declared by produceState<List<InsetActivity>?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            val manager = app.packageManager
            try {
                manager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
                    .activities.orEmpty().mapNotNull { info ->
                        val name = info.targetActivity ?: info.name
                        if (!NavigationInsetRules.validActivity(name)) null
                        else InsetActivity(name, if (info.labelRes != 0 || info.nonLocalizedLabel != null)
                            info.loadLabel(manager).toString() else null)
                    }.distinctBy(InsetActivity::name).sortedBy(InsetActivity::name)
            } catch (_: PackageManager.NameNotFoundException) { emptyList() }
        }
    }
    val list = remember(recorded, declared, query) {
        val byName = declared.orEmpty().associateBy(InsetActivity::name)
        (recorded.orEmpty().map { byName[it] ?: InsetActivity(it, null) } + declared.orEmpty())
            .distinctBy(InsetActivity::name).filter {
                it.name.contains(query.trim(), ignoreCase = true) || it.label?.contains(query.trim(), ignoreCase = true) == true
            }
    }
    WindowDialog(true, "选择 Activity", dismiss) {
        if (recorded != null && recorded.isEmpty())
            BasicComponent("未记录到页面，可从列表选择 Activity。")
        SettingsSearchBar(query, { query = it }, "搜索界面名称或类名", Modifier.fillMaxWidth())
        if (declared == null && list.isEmpty()) SettingsProgress()
        else if (list.isEmpty()) BasicComponent("没有找到匹配的 Activity")
        else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(list, key = InsetActivity::name) { entry ->
                    val description = if (recorded?.contains(entry.name) == true) "刚记录 · ${entry.name}" else entry.name
                    BasicComponent(entry.label ?: entry.name.substringAfterLast('.'), description,
                        onClick = { pick(entry.name) })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton("取消", dismiss) }
    }
}

@Composable
private fun InsetValueDialog(edit: InsetEdit, dismiss: () -> Unit, save: (Int, Boolean?) -> Unit, remove: (() -> Unit)?) {
    val modes = if (edit.activity) listOf(NavigationInsetRules.INHERIT, NavigationInsetRules.SYSTEM, 0)
        else listOf(NavigationInsetRules.SYSTEM, 0)
    var mode by remember(edit) { mutableIntStateOf(if (edit.value < 0) edit.value else 0) }
    var dp by remember(edit) { mutableIntStateOf(edit.value.coerceAtLeast(0)) }
    var fill by remember(edit) { mutableStateOf(edit.fill) }
    val title = if (edit.activity) "Activity 留白" else "控件可见时的留白"
    WindowDialog(true, title, dismiss, if (edit.activity) edit.id else NavigationInsetRules.markerLabel(edit.id)) {
        val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * .48f).coerceIn(112.dp, 360.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(min = minOf(192.dp, maxBodyHeight), max = maxBodyHeight)
                .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsChoice("留白方式", modes.map {
                if (it == 0) "自定义尺寸" else insetLabel(it, edit.activity)
            },
                modes.indexOf(mode), { mode = modes[it] })
            if (mode == 0) {
                Column {
                    BasicComponent("底部留白", insetLabel(dp))
                    Slider(dp.toFloat(), { dp = it.roundToInt() }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), true,
                        0f..NavigationBottomInset.MAX_DP.toFloat(), NavigationBottomInset.MAX_DP - 1, {})
                }
            }
            if (edit.activity) {
                val choices = listOf(null, true, false)
                SettingsChoice("强制取色补底", listOf("跟随应用", "开启", "关闭"), choices.indexOf(fill),
                    { fill = choices[it] })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (remove != null) TextButton("删除", remove, Modifier.weight(1f).heightIn(min = 48.dp))
            TextButton("取消", dismiss, Modifier.weight(1f).heightIn(min = 48.dp))
            TextButton("保存", { save(if (mode == 0) dp else mode, fill) }, Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
}

private fun insetLabel(dp: Int, inheritFromApp: Boolean = false) = when (dp) {
    NavigationInsetRules.INHERIT -> if (inheritFromApp) "跟随应用规则" else "跟随全局"
    NavigationInsetRules.SYSTEM -> "系统原厂"
    else -> "$dp dp"
}
