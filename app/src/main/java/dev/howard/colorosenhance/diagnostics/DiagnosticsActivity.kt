package dev.howard.colorosenhance.diagnostics

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.howard.colorosenhance.BasicComponent
import dev.howard.colorosenhance.BuildConfig
import dev.howard.colorosenhance.Card
import dev.howard.colorosenhance.EnhanceApplication
import dev.howard.colorosenhance.LocalFloatingSettingsBar
import dev.howard.colorosenhance.SectionHeading
import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.migration.PackageActivation
import dev.howard.colorosenhance.SettingsChoice
import dev.howard.colorosenhance.SettingsColors
import dev.howard.colorosenhance.SettingsCoordinator
import dev.howard.colorosenhance.SettingsLayout
import dev.howard.colorosenhance.SettingsPageGutter
import dev.howard.colorosenhance.SettingsPresentation
import dev.howard.colorosenhance.SettingsTheme
import dev.howard.colorosenhance.SettingsToolbar
import dev.howard.colorosenhance.SwitchPreference
import dev.howard.colorosenhance.Text
import dev.howard.colorosenhance.MainActivity
import dev.howard.colorosenhance.settingsPageSideInsets
import dev.howard.colorosenhance.navigation.NavigationAppearance
import dev.howard.colorosenhance.navigation.NavigationLongPress
import dev.howard.colorosenhance.icons.DynamicStatusEvents
import dev.howard.colorosenhance.icons.StatusIconConfig
import dev.howard.colorosenhance.icons.IconStyleCatalog
import dev.howard.colorosenhance.notifications.NotificationCloudRules
import dev.howard.colorosenhance.notifications.NotificationSettingsOptions
import android.content.Intent
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold

class DiagnosticsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DiagnosticsScreen(this) }
    }
}

internal data class PointStatus(val point: DiagnosticPoint, val configured: Boolean?, val lamp: StatusLamp, val summary: String)
internal data class FeatureStatus(val route: String, val key: String, val title: String, val lamp: StatusLamp,
                                 val points: List<PointStatus>, val tab: Int = 0, val section: String? = null,
                                 val selection: String? = null)
internal data class ModuleStatus(val environment: String, val service: String, val rows: List<PointStatus>,
                                val features: List<FeatureStatus>, val safety: Map<DiagnosticPoint, DiagnosticStore.Latest>,
                                val settings: List<String>)
private data class ExportOptions(val duration: Duration, val interfaces: Boolean)
private val reportRanges = listOf("15 分钟" to Duration.ofMinutes(15), "1 小时" to Duration.ofHours(1), "24 小时" to Duration.ofHours(24))
private val reportTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX").withZone(ZoneId.systemDefault())

internal fun status(app: EnhanceApplication, settings: SettingsCoordinator = app.settings()): ModuleStatus {
    val store = DiagnosticStore.get(app)
    val boot = DiagnosticStore.boot(app)
    val reports = store.latest()
    val details = store.latestDetails()
    // Crash protection reports have no preferences. A disconnected group must not hide the other reports.
    val inputs = (SettingsCatalog.GROUPS.map { it.key() } + "integration").mapNotNull { group ->
        val state = settings.read(group) ?: return@mapNotNull null
        if (state.writable() && state.revision() >= 0) group to state.values() else null
    }.toMap()
    val config = DiagnosticSettings(inputs)
    val rows = DiagnosticPoint.entries.map { point ->
        val configured = config.configured(point)
        val report = reports[point]
        val matching = report != null && report.boot() == boot && report.update() == store.appUpdated()
        val live = matching && DiagnosticProvider.live(point)
        val runtime = when {
            report == null -> "暂无运行报告"
            !matching -> "上次版本或开机记录 · ${report.signal().state().label}"
            !live -> "上次报告 · ${report.signal().state().label}"
            else -> report.signal().state().label
        }
        val last = report?.let { "\n${reportTime.format(Instant.ofEpochMilli(it.signal().time()))}" }.orEmpty()
        val detail = if (live) details[point]?.takeIf { recent ->
            recent.time() + 1_000 >= report.signal().time() && recent.state() == report.signal().state()
        }?.detail().orEmpty() else ""
        val summary = runtime + (if (detail.isBlank()) "" else " · $detail") + last
        val state = if (live) report.signal().state() else null
        val lamp = if (configured == true && report != null && !live) StatusLamp.PREVIOUS
            else StatusLamp.resolve(configured, state)
        PointStatus(point, configured, lamp, summary)
    }
    val bySetting = rows.groupBy { it.point.group to it.point.key }
    val remaining = SettingsLayout.routes().minus("home").filter { SettingsLayout.page(it) != null }
    val features = buildList {
        for (route in remaining) {
            val page = SettingsLayout.page(route) ?: continue
            val values = inputs[page.group()]
            if (route == page.group()) {
                val master = bySetting[page.group() to "enabled"].orEmpty()
                val enabled = values?.let { it["enabled"] == true }
                add(FeatureStatus(route, "enabled", SettingsCatalog.masterTitle(SettingsCatalog.find(page.group(), app)),
                    StatusLamp.summarize(enabled, master.map { it.lamp }), master))
            }
            val items = SettingsLayout.items(app, route)
            if (route == "icons_styles") {
                for (row in rows.filter { it.point.group == "icons" && it.point.extended() &&
                    it.point != DiagnosticPoint.ICON_WAKE && it.point != DiagnosticPoint.ICON_LOCK_ORDER &&
                    it.point != DiagnosticPoint.ICON_HOME_ORDER }) {
                    add(FeatureStatus(route, row.point.key, row.point.label, row.lamp, listOf(row)))
                }
                val slots = items.map { it.key().removePrefix(StatusIconConfig.PREFIX) }
                for (slot in (slots + IconStyleCatalog.slots(slots) + DynamicStatusEvents.keys()).distinct()) {
                    val enabled = values?.let { config.display.enabled() &&
                        (config.display.display(slot) != 0 || config.styles.changed(slot)) }
                    add(FeatureStatus(route, StatusIconConfig.PREFIX + slot, IconStyleCatalog.title(slot),
                        StatusLamp.summarize(enabled, emptyList()), emptyList(), selection = config.iconSubtitle(slot)))
                }
                continue
            }
            for (item in items) {
                if (item.key() == NavigationLongPress.GOOGLE_SCREEN || item.key() == "notification_capsule_max_dp") continue
                if (values != null && !item.visible(values)) continue
                val key = if (page.group() == "navigation" && item.key() == NavigationAppearance.OPACITY_ENABLED)
                    NavigationAppearance.ENABLED else item.key()
                val points = bySetting[page.group() to key].orEmpty()
                val bounds = item.key() == "notification_capsule_min_dp"
                val enabled = if (bounds) config.configured(DiagnosticPoint.CAPSULE_BOUNDS) else config.item(page.group(), item)
                val selected = when {
                    values == null -> null
                    bounds -> "最小 ${values[item.key()] as? Int ?: 120} dp · 最大 " +
                        ((values["notification_capsule_max_dp"] as? Int)?.takeIf { it > 0 }?.let { "$it dp" } ?: "跟随系统")
                    item.options().isNotEmpty() -> item.options().getOrNull(item.selectedOption(values))
                    else -> null
                }
                add(FeatureStatus(route, item.key(), if (bounds) "通知胶囊长度" else item.title(),
                    StatusLamp.summarize(enabled, points.map { it.lamp }), points,
                    SettingsPresentation.itemTab(route, item), item.section(), selected))
                if (route == "icons" && key == DiagnosticPoint.ICON_HOME_ORDER.key) {
                    val panel = rows.first { it.point == DiagnosticPoint.ICON_SHADE_HANDOFF }
                    add(FeatureStatus(route, panel.point.key, panel.point.label, panel.lamp, listOf(panel)))
                }
            }
            if (route == "cloud_notifications") {
                val rules = NotificationCloudRules.from(values.orEmpty())
                for (option in NotificationSettingsOptions.ALL) {
                    val enabled = values?.let { it["enabled"] == true && it[NotificationCloudRules.ENABLED] == true
                        && option.available(rules) && (!option.toggle() || option.selection(rules) == 1) }
                    add(FeatureStatus(route, option.key(), option.title(), StatusLamp.summarize(enabled, emptyList()), emptyList(),
                        SettingsPresentation.notificationTab(option.section(), option.key()), option.section(), if (!option.toggle() && values != null) option.description(rules) else null))
                }
            }
        }
        val integration = bySetting["integration" to "show_entry"].orEmpty()
        add(FeatureStatus("integration", "show_entry", "系统设置入口",
            StatusLamp.summarize(integration.firstOrNull()?.configured, integration.map { it.lamp }), integration))
    }

    val service = app.frameworkService()
    val activation = when (service?.let { PackageActivation.state(it::getRemotePreferences) }) {
        PackageActivation.State.READY -> "激活标记已就绪"
        PackageActivation.State.LEGACY_READY -> "旧版激活标记待迁移"
        PackageActivation.State.BLOCKED, PackageActivation.State.LEGACY_BLOCKED -> "激活标记已关闭"
        PackageActivation.State.MISSING -> "激活标记缺失"
        PackageActivation.State.UNREADABLE -> "激活标记不可读"
        null -> null
    }
    val connection = if (activation == null) "LSPosed 服务未连接" else "LSPosed 服务已连接 · $activation"
    return ModuleStatus(DiagnosticEnvironment.summary(), connection, rows, features,
        reports.filterKeys { it.isCrashGuard }, config.summary())
}

@Composable
private fun DiagnosticsScreen(activity: DiagnosticsActivity) {
    val app = activity.application as EnhanceApplication
    val appearance = remember { app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE).getInt("appearance", 0) }
    val lightBars = when (appearance) { 1 -> true; 2 -> false; else -> !isSystemInDarkTheme() }
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    SettingsTheme(app.settingsStyle(), dark = !lightBars, app.usesSystemAccent(), app.settingsAccent()) {
        Scaffold(modifier = Modifier.fillMaxSize().background(SettingsColors.surface),
            containerColor = SettingsColors.surface,
            topBar = { SettingsToolbar("模块状态", activity::finish) },
            contentWindowInsets = settingsPageSideInsets()) { padding ->
            ModuleStatusContent(activity, Modifier.fillMaxSize().padding(padding)) { route, tab ->
                activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("group", route).putExtra("feature_tab", tab))
            }
        }
    }
}

@Composable
internal fun ModuleStatusContent(activity: AppCompatActivity, modifier: Modifier, open: (String, Int) -> Unit) {
    val app = activity.application as EnhanceApplication
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<ModuleStatus?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var showDisabled by rememberSaveable { mutableStateOf(false) }
    var includeInterfaces by rememberSaveable { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    val retryRequests = remember { mutableStateMapOf<DiagnosticPoint.Scope, Long>() }
    val retryInProgress = remember { mutableStateMapOf<DiagnosticPoint.Scope, Boolean>() }
    DisposableEffect(app) {
        val observer = Runnable { revision++ }
        val handler = Handler(Looper.getMainLooper())
        val reportObserver = Runnable {
            handler.removeCallbacks(observer)
            handler.postDelayed(observer, 300)
        }
        app.observe(observer)
        DiagnosticProvider.observe(reportObserver)
        onDispose {
            app.removeObserver(observer)
            DiagnosticProvider.removeObserver(reportObserver)
            handler.removeCallbacks(observer)
        }
    }
    LaunchedEffect(revision) {
        val result = withContext(Dispatchers.IO) { runCatching { status(app) } }
        snapshot = result.getOrNull()
        loadFailed = result.isFailure
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val options = ExportOptions(reportRanges[range].second, includeInterfaces)
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val current = status(app)
                    val now = System.currentTimeMillis()
                    val events = DiagnosticStore.get(app).recent(now, options.duration.toMillis())
                    val sdk = SeedlingSdkDiagnostics.request(app, options.interfaces)
                    val grantedScopes = runCatching { app.frameworkService()?.scope?.toSet() }.getOrNull()
                    val report = buildString {
                        appendLine("${BuildConfig.MODULE_NAME} · 模块诊断")
                        appendLine("格式 4")
                        appendLine("导出时间 ${reportTime.format(Instant.ofEpochMilli(now))}")
                        appendLine(current.service)
                        appendLine()
                        append(DiagnosticEnvironment.describe(app, sdk))
                        appendLine("\n崩溃保护")
                        for (point in DiagnosticPoint.entries.filter { it.isCrashGuard }) {
                            val last = current.safety[point]?.signal()
                            val state = when (last?.state()) {
                                DiagnosticPoint.State.SAFE_MODE -> "已暂停模块功能"
                                DiagnosticPoint.State.READY -> "保护已启用"
                                DiagnosticPoint.State.PARTIAL -> "保护部分不可用"
                                else -> "暂无运行报告"
                            }
                            appendLine("${point.scope.label} · $state" +
                                (last?.let { " · ${reportTime.format(Instant.ofEpochMilli(it.time()))}" }.orEmpty()))
                        }
                        appendLine("\n配置摘要（仅选项与数量）")
                        current.settings.forEach { appendLine(it) }
                        appendLine("\n功能状态（已配置表示没有独立运行探针）")
                        current.features.filter { it.lamp != StatusLamp.OFF && !it.key.startsWith(StatusIconConfig.PREFIX) }
                            .forEach { appendLine("${it.route} / ${it.title} · ${it.lamp.label}") }
                        appendLine("\n关键 Hook 状态")
                        for (host in DiagnosticPoint.Scope.entries) {
                            val permission = when (grantedScopes?.contains(host.requestName())) {
                                true -> "已授权"
                                false -> "未授权"
                                null -> "授权未知"
                            }
                            val live = if (DiagnosticProvider.live(host)) "当前进程已报告" else "当前进程尚未确认"
                            appendLine("${host.label} (${host.packageName}) · $permission · $live")
                            current.rows.filter { it.point.scope == host && !it.point.isCrashGuard }.forEach {
                                val configuration = when (it.configured) { true -> "开启"; false -> "关闭"; null -> "未确认" }
                                appendLine("  ${it.point.name} ${it.point.label} · 配置$configuration · ${it.summary.replace('\n', ' ')}")
                            }
                        }
                        appendLine("\n最近事件（最近 ${options.duration.toMinutes()} 分钟，${events.size} 条）")
                        for (entry in events) {
                            append("${reportTime.format(Instant.ofEpochMilli(entry.time()))} ${entry.point().scope.label} ${entry.point().name} ${entry.state().name}")
                            if (entry.detail().isNotEmpty()) append(" · ${entry.detail()}")
                            appendLine()
                        }
                        if (options.interfaces) {
                            appendLine("\ninterfaces/ 包含已安装系统组件中选定的 DEX 类、成员和关键指令的符号引用。")
                            appendLine("候选类缺失可能是固件差异，接口清单与 Hook 的实际运行状态应一起查看。")
                        }
                    }
                    val output = checkNotNull(app.contentResolver.openOutputStream(uri, "wt"))
                    ZipOutputStream(output).use { zip ->
                        zip.putNextEntry(ZipEntry("diagnostics.txt"))
                        zip.write(report.toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                        val components = if (options.interfaces) DiagnosticInterfaces.write(app, zip, sdk) else 0
                        if (options.interfaces) "${events.size} 条事件，$components 个组件的接口"
                        else "${events.size} 条事件"
                    }
                }
            }
            saving = false
            Toast.makeText(activity, result.fold({ "诊断包已保存（$it）" }, { "保存诊断包失败" }), Toast.LENGTH_SHORT).show()
        }
    }
    val features = snapshot?.features.orEmpty().filter { showDisabled || it.lamp != StatusLamp.OFF }
    val expanded = rememberSaveable { mutableStateOf(listOf("cloud")) }
    fun toggle(route: String) {
        expanded.value = if (route in expanded.value) expanded.value - route else expanded.value + route
    }
    val padding = if (LocalFloatingSettingsBar.current) 112.dp else 24.dp
    LazyColumn(modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter,
            padding + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        item("module") { Card(Modifier.fillMaxWidth()) {
            BasicComponent(title = snapshot?.service ?: if (loadFailed) "状态暂不可用" else "正在读取…",
                summary = snapshot?.environment.orEmpty())
            BasicComponent(title = "刷新状态", summary = "已配置表示选项已开启，已生效表示当前进程已实际触发。", onClick = { revision++ })
            SwitchPreference(showDisabled, { showDisabled = it }, "同时显示未开启的功能")
        } }
        if (snapshot != null && features.isEmpty()) item("empty") {
            BasicComponent(title = "没有已开启的功能", summary = "可开启上方选项查看全部。")
        }
        for ((title, groups) in listOf("界面与显示" to SettingsLayout.DISPLAY_GROUPS,
            "系统与安全" to SettingsLayout.SYSTEM_GROUPS + "integration")) {
            val visible = groups.filter { route -> features.any { belongsTo(it.route, route) } }
            if (visible.isNotEmpty()) {
                item("title:$title") { SectionHeading(title) }
                visible.forEach { route ->
                    item("status:$route") {
                        Card(Modifier.fillMaxWidth()) {
                            StatusBranch(route, features, expanded.value, ::toggle, open, 0)
                        }
                    }
                }
            }
        }
        item("crash_safety_heading") { SectionHeading("安全模式") }
        item("crash_safety") { Card(Modifier.fillMaxWidth()) {
            for (point in DiagnosticPoint.entries.filter { it.isCrashGuard }) {
                val last = snapshot?.safety?.get(point)?.signal()
                val paused = last?.state() == DiagnosticPoint.State.SAFE_MODE
                val retryPending = paused && retryRequests[point.scope] == last.time()
                val summary = when {
                    retryPending -> "下次重载此作用域时重试"
                    paused -> "检测到连续崩溃，已暂停此作用域的模块功能"
                    last?.state() == DiagnosticPoint.State.READY -> "2 分钟内连续崩溃 3 次，下次启动时暂停模块功能"
                    last?.state() == DiagnosticPoint.State.PARTIAL -> "崩溃保护部分不可用，可查看诊断日志"
                    else -> "等待此作用域上报"
                }
                BasicComponent(title = point.scope.label, summary = summary)
                if (paused && !retryPending) {
                    BasicComponent(title = "下次启动时重试", enabled = retryInProgress[point.scope] != true,
                        onClick = {
                            retryInProgress[point.scope] = true
                            scope.launch {
                                val saved = withContext(Dispatchers.IO) {
                                    runCatching {
                                        app.frameworkService()?.getRemotePreferences(CrashLoopPolicy.PREFERENCES)
                                            ?.edit()?.putString(CrashLoopPolicy.retryKey(point.scope),
                                                java.util.UUID.randomUUID().toString())?.commit() == true
                                    }.getOrDefault(false)
                                }
                                retryInProgress.remove(point.scope)
                                if (saved) retryRequests[point.scope] = last.time()
                                Toast.makeText(activity, if (saved) "已安排重试，重载此作用域后生效"
                                    else "无法写入 LSPosed 配置，请检查模块连接", Toast.LENGTH_SHORT).show()
                            }
                        })
                }
            }
        } }
        item("export_heading") { SectionHeading("诊断") }
        item("export") { Card(Modifier.fillMaxWidth()) {
            SettingsChoice("日志范围", reportRanges.map { "最近 ${it.first}" }, range, { range = it })
            SwitchPreference(includeInterfaces, { includeInterfaces = it }, "同时导出系统接口",
                summary = "附加参与适配的系统接口。",
                tip = "记录系统组件中选定的类、方法签名、字段和代码引用。")
            BasicComponent(title = if (saving) "正在保存…" else "保存诊断包", enabled = !saving,
                summary = "将版本、运行状态和最近日志保存为 ZIP。",
                onClick = { picker.launch("${BuildConfig.MODULE_NAME}-diagnostics.zip") })
        } }
    }
}

@Composable
private fun StatusBranch(route: String, features: List<FeatureStatus>, expanded: List<String>,
                         toggle: (String) -> Unit, open: (String, Int) -> Unit, depth: Int) {
    val page = SettingsLayout.page(route)
    val direct = features.filter { it.route == route }
    val children = SettingsLayout.children(route).filter { child -> features.any { belongsTo(it.route, child.route()) } }
    if (direct.isEmpty() && children.isEmpty()) return
    val group = features.filter { belongsTo(it.route, route) }
    val summary = StatusLamp.entries.mapNotNull { lamp ->
        group.count { it.lamp == lamp }.takeIf { it > 0 }?.let { "$it ${lamp.label}" }
    }.joinToString(" · ")
    val indent = Modifier.padding(start = (depth * 12).dp)
    BasicComponent(title = page?.title() ?: "模块集成", summary = summary, modifier = indent, onClick = { toggle(route) },
        endActions = { Text(if (route in expanded) "⌄" else "›") })
    if (route !in expanded) return
    direct.sortedBy { it.tab }.forEach { feature ->
        val id = "$route/${feature.key}"
        val location = feature.section.takeIf { direct.count { row -> row.title == feature.title } > 1 }
        BasicComponent(title = feature.title, summary = feature.selection ?: location, modifier = Modifier.padding(start = ((depth + 1) * 12).dp),
            endActions = { StatusLight(feature.lamp) }, onClick = { toggle(id) })
        if (id in expanded) {
            if (feature.points.isEmpty()) BasicComponent(title = "配置状态",
                summary = "此选项随所属功能运行，未单独追踪触发情况。", modifier = Modifier.padding(start = ((depth + 2) * 12).dp))
            else feature.points.forEach { row ->
                BasicComponent(title = row.point.label, summary = "${row.point.scope.label} · ${row.summary}",
                    modifier = Modifier.padding(start = ((depth + 2) * 12).dp), endActions = { StatusLight(row.lamp) })
            }
            if (page != null) BasicComponent(title = "打开对应设置",
                modifier = Modifier.padding(start = ((depth + 2) * 12).dp), onClick = { open(route, feature.tab) })
        }
    }
    children.forEach { child -> StatusBranch(child.route(), features, expanded, toggle, open, depth + 1) }
}

private fun belongsTo(route: String, ancestor: String): Boolean {
    var target = route
    while (true) {
        if (target == ancestor) return true
        target = SettingsLayout.page(target)?.parent() ?: return false
    }
}

@Composable
private fun StatusLight(lamp: StatusLamp) {
    val dark = SettingsColors.surface.luminance() < .5f
    val color = when (lamp) {
        StatusLamp.ON -> if (dark) Color(0xff78d7a5) else Color(0xff18754d)
        StatusLamp.WAIT -> if (dark) Color(0xffffc762) else Color(0xff996700)
        StatusLamp.FAIL, StatusLamp.PARTIAL -> SettingsColors.error
        else -> SettingsColors.onSurfaceVariantSummary
    }
    if (lamp == StatusLamp.ON || lamp == StatusLamp.WAIT || lamp == StatusLamp.FAIL || lamp == StatusLamp.PARTIAL) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
    }
    Text(lamp.label, color = color, fontSize = 12.sp)
}
