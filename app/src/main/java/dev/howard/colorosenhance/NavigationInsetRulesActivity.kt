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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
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
import top.yukonga.miuix.kmp.basic.Scaffold

abstract class NavigationInsetSettingsActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.forModule(base))
    }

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
        if (result.status() != "ok") message(getString(R.string.inset_save_failed))
        reload()
        return result.status() == "ok"
    }

    internal fun openAccessibility() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        catch (_: RuntimeException) { message(getString(R.string.inset_accessibility_unavailable)) }
    }

    internal fun selectControl(pkg: String) {
        if (!NavigationInsetAccessibilityService.beginCapture(pkg)) {
            message(getString(R.string.inset_accessibility_disconnected))
            return
        }
        openTarget(pkg, getString(R.string.inset_target_control_prompt))
    }

    internal fun recordActivities(pkg: String) {
        if (!NavigationInsetMarkerProvider.beginActivityCapture(this, pkg)) return
        recording = true
        openTarget(pkg, getString(R.string.inset_target_activity_prompt))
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
    InsetSettingsPage(activity, stringResource(R.string.settings_navigation_inset_per_app)) { padding ->
        val body = Modifier.fillMaxSize().padding(padding)
        if (installed == null) {
            Box(body, contentAlignment = Alignment.Center) { SettingsProgress() }
            return@InsetSettingsPage
        }
        LazyColumn(body.imePadding(), state = if (onlyConfigured) configuredListState else allListState,
            contentPadding = insetListPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state?.values()?.get(NavigationBottomInset.ENABLED) != true) item("disabled") {
                BasicComponent(stringResource(R.string.inset_disabled), stringResource(R.string.inset_disabled_help))
            }
            item("scope_hint") {
                Card {
                    BasicComponent(stringResource(R.string.inset_apply_window), stringResource(R.string.inset_first_use))
                    BasicComponent(stringResource(R.string.inset_import_presets), stringResource(R.string.inset_import_presets_help),
                        enabled = !preset.working && state?.writable() == true,
                        onClick = { focus.clearFocus(); presets.load() })
                    if (preset.preview == null) {
                        if (preset.working) SettingsProgress()
                        else preset.message?.let { BasicComponent(SettingsCatalog.displayLabel(activity, it)) }
                    }
                }
            }
            item("search") { SettingsSearchBar(query, { query = it }, stringResource(R.string.inset_search_apps)) }
            item("filter") {
                SettingsTabs(listOf(stringResource(R.string.inset_all_apps), stringResource(R.string.inset_configured_apps)), if (onlyConfigured) 1 else 0, { onlyConfigured = it == 1 })
            }
            if (entries.isEmpty()) item("empty") {
                BasicComponent(if (onlyConfigured && query.isBlank()) stringResource(R.string.inset_no_configured_apps) else stringResource(R.string.inset_no_apps))
            }
            items(entries, key = SettingsApplication::pkg) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(entry.name, entry.pkg + "\n" + insetAppRuleSummary(rules.apps()[entry.pkg], activity),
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

internal fun insetAppRuleSummary(profile: NavigationInsetRules.Profile?, context: android.content.Context? = null): String {
    fun label(value: String) = if (context == null) value else SettingsCatalog.displayLabel(context, value)
    if (profile == null) return label("未配置")
    return buildList {
        add(when (profile.dp()) {
            NavigationInsetRules.INHERIT -> label("跟随全局")
            NavigationInsetRules.SYSTEM -> label("保持原厂")
            else -> context?.getString(R.string.inset_format_spacing_size, insetLabel(profile.dp(), context = context))
                ?: "自定义留白尺寸 ${insetLabel(profile.dp())}"
        })
        val count = profile.rules().size + profile.activityNames().size
        if (count > 0) add(context?.resources?.getQuantityString(R.plurals.inset_format_count, count, count) ?: "$count 条规则")
        if (profile.defaultFooterFill()) add(label("强制取色补底"))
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
            item("app_section") { SectionHeading(stringResource(R.string.inset_app_defaults)) }
            item("default") {
                Card {
                    AppDefaultInset(prefKey = pkg, value = profile.dp(), writable = writable) { dp ->
                        activity.edit(pkg) { it.withDefault(dp) }
                    }
                    SwitchPreference(profile.defaultFooterFill(), { enabled ->
                        activity.edit(pkg) { it.withDefaultFooterFill(enabled) }
                    }, stringResource(R.string.inset_app_footer_fill),
                        summary = stringResource(R.string.inset_app_footer_fill_help),
                        enabled = writable)
                }
            }
            item("activity_section") { SectionHeading(stringResource(R.string.inset_activity_rules)) }
            item("activity_actions") {
                Card {
                    BasicComponent(stringResource(R.string.inset_choose_activity), stringResource(R.string.inset_choose_activity_help),
                        enabled = writable, onClick = { recorded = null; chooseActivity = true })
                    BasicComponent(stringResource(R.string.inset_floating_activity_picker), stringResource(R.string.inset_floating_activity_picker_help),
                        enabled = writable, onClick = { activity.recordActivities(pkg) })
                }
            }
            items(profile.activityNames().toList(), key = { "activity:" + it }) { name ->
                Card {
                    val edit = InsetEdit.forActivity(name, profile)
                    val fill = when (edit.fill) {
                        true -> activity.getString(R.string.inset_format_fill_enabled)
                        false -> activity.getString(R.string.inset_format_fill_disabled)
                        null -> ""
                    }
                    BasicComponent(name.substringAfterLast('.'), "Activity · ${insetLabel(edit.value, edit.activity, activity)}$fill",
                        enabled = writable, onClick = { draft = edit })
                }
            }
            item("control_section") { SectionHeading(stringResource(R.string.inset_control_rules)) }
            item("control_action") {
                Card {
                    if (activity.accessibilityReady) {
                        BasicComponent(stringResource(R.string.inset_choose_control), stringResource(R.string.inset_choose_control_help),
                            enabled = writable, onClick = { activity.selectControl(pkg) })
                    } else {
                        BasicComponent(stringResource(R.string.inset_enable_matching_service), stringResource(R.string.inset_matching_service_help),
                            onClick = activity::openAccessibility)
                    }
                }
            }
            if (profile.activityNames().isNotEmpty() && profile.rules().isNotEmpty()) item("kind_priority") {
                BasicComponent(stringResource(R.string.inset_control_priority))
            }
            if (profile.rules().size > 1) item("priority") { BasicComponent(stringResource(R.string.inset_multiple_controls)) }
            items(profile.rules(), key = { it.id() }) { rule ->
                Card {
                    BasicComponent(NavigationInsetRules.markerLabel(activity, rule.id()), insetLabel(rule.dp(), context = activity),
                        enabled = writable, onClick = { draft = InsetEdit(rule.id(), rule.dp()) })
                    if (profile.rules().firstOrNull()?.id() != rule.id()) {
                        TextButton(stringResource(R.string.inset_increase_priority), {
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
    LaunchedEffect(value) { if (value >= 0) draftDp = value }
    val mode = when (value) {
        NavigationInsetRules.INHERIT -> 0
        NavigationInsetRules.SYSTEM -> 1
        else -> 2
    }
    SettingsChoice(stringResource(R.string.inset_default_app_inset), listOf(stringResource(R.string.inset_follow_global), stringResource(R.string.inset_keep_stock), stringResource(R.string.inset_custom_size)), mode, { next ->
        if (next != mode) {
            save(when (next) {
                0 -> NavigationInsetRules.INHERIT
                1 -> NavigationInsetRules.SYSTEM
                else -> draftDp
            })
        }
    }, enabled = writable)
    if (mode == 2) {
        NumberSetting(stringResource(R.string.inset_inset_height), value, insetScale, writable, tag = "留白高度") { height, done ->
            if (done && height != value) save(height)
        }
    }
}

private val insetScale = NumberScale(0..NavigationBottomInset.MAX_DP, 0, "dp")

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
    WindowDialog(true, stringResource(R.string.inset_choose_activity), dismiss) {
        if (recorded != null && recorded.isEmpty())
            BasicComponent(stringResource(R.string.inset_not_recorded))
        SettingsSearchBar(query, { query = it }, stringResource(R.string.inset_search_activities), Modifier.fillMaxWidth())
        if (declared == null && list.isEmpty()) SettingsProgress()
        else if (list.isEmpty()) BasicComponent(stringResource(R.string.inset_no_activities))
        else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(list, key = InsetActivity::name) { entry ->
                    val description = if (recorded?.contains(entry.name) == true) stringResource(R.string.inset_just_recorded, entry.name) else entry.name
                    BasicComponent(entry.label ?: entry.name.substringAfterLast('.'), description,
                        onClick = { pick(entry.name) })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(stringResource(R.string.cancel), dismiss) }
    }
}

@Composable
private fun InsetValueDialog(edit: InsetEdit, dismiss: () -> Unit, save: (Int, Boolean?) -> Unit, remove: (() -> Unit)?) {
    val modes = if (edit.activity) listOf(NavigationInsetRules.INHERIT, NavigationInsetRules.SYSTEM, 0)
        else listOf(NavigationInsetRules.SYSTEM, 0)
    var mode by remember(edit) { mutableIntStateOf(if (edit.value < 0) edit.value else 0) }
    var dp by remember(edit) { mutableIntStateOf(edit.value.coerceAtLeast(0)) }
    var fill by remember(edit) { mutableStateOf(edit.fill) }
    val title = if (edit.activity) stringResource(R.string.inset_activity_inset) else stringResource(R.string.inset_control_inset)
    WindowDialog(true, title, dismiss, if (edit.activity) edit.id else NavigationInsetRules.markerLabel(edit.id)) {
        val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * .48f).coerceIn(112.dp, 360.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(min = minOf(192.dp, maxBodyHeight), max = maxBodyHeight)
                .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsChoice(stringResource(R.string.inset_inset_mode), modes.map {
                if (it == 0) stringResource(R.string.inset_custom_size) else insetLabel(it, edit.activity, androidx.compose.ui.platform.LocalContext.current)
            },
                modes.indexOf(mode), { mode = modes[it] })
            if (mode == 0) {
                NumberSetting(stringResource(R.string.inset_bottom_inset), dp, insetScale, tag = "底部留白") { height, _ -> dp = height }
            }
            if (edit.activity) {
                val choices = listOf(null, true, false)
                SettingsChoice(stringResource(R.string.inset_force_color_fill), listOf(stringResource(R.string.inset_follow_app), stringResource(R.string.inset_fill_on), stringResource(R.string.inset_fill_off)), choices.indexOf(fill),
                    { fill = choices[it] })
            }
        }
        AdaptiveButtonRow(Modifier.padding(top = 12.dp), gap = 8.dp) {
            if (remove != null) TextButton(stringResource(R.string.inset_delete), remove, Modifier.heightIn(min = 48.dp))
            TextButton(stringResource(R.string.cancel), dismiss, Modifier.heightIn(min = 48.dp))
            TextButton(stringResource(R.string.save), { save(if (mode == 0) dp else mode, fill) }, Modifier.heightIn(min = 48.dp))
        }
    }
}

private fun insetLabel(dp: Int, inheritFromApp: Boolean = false, context: android.content.Context? = null) = (when (dp) {
    NavigationInsetRules.INHERIT -> if (inheritFromApp) "跟随应用规则" else "跟随全局"
    NavigationInsetRules.SYSTEM -> "系统原厂"
    else -> "$dp dp"
}).let { if (context == null) it else SettingsCatalog.displayLabel(context, it) }
