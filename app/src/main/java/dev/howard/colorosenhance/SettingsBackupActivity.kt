package dev.howard.colorosenhance

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.howard.simpinautounlock.management.SimManagementController.ClearResult
import dev.howard.colorosenhance.SettingsBackup.ImportMode
import dev.howard.colorosenhance.settings.SettingsRoutes
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold

/** Both frontends open the same protected activity. An intent can only open a review screen. */
class SettingsBackupActivity : AppCompatActivity() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.forModule(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[SettingsBackupModel::class.java]
        setContent { BackupScreen(this, model) }
    }

}

internal class SettingsBackupModel(application: android.app.Application) : AndroidViewModel(application) {
    data class State(
        val running: Boolean = false,
        val message: String? = null,
        val issues: List<SettingsBackup.Issue> = emptyList(),
    )

    private val app = application as EnhanceApplication
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    fun export(uri: Uri, scopes: Set<String>) = run(app.getString(R.string.backup_exporting), app.getString(R.string.backup_write_error)) {
        val issues = mutableListOf<SettingsBackup.Issue>()
        val encoded = SettingsBackup.export(app, scopes, issues)
        val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        output.use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
        State(message = if (issues.isEmpty()) app.getString(R.string.backup_exported) else app.resources.getQuantityString(R.plurals.backup_export_partial, issues.size, issues.size), issues = issues)
    }

    fun importSettings(uri: Uri, scopes: Set<String>, navigationMode: ImportMode, notificationMode: ImportMode) =
        run(app.getString(R.string.backup_restoring), app.getString(R.string.backup_read_error)) {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
            val plan = input.use { SettingsBackup.decode(SettingsBackup.read(it), scopes, navigationMode, notificationMode) }
            val result = SettingsBackup.restore(app, plan)
            val restored = result.restored()
            val issues = result.issues()
            val summary = when {
                issues.isNotEmpty() -> app.getString(R.string.backup_restore_partial, restored, issues.size)
                restored != 0 -> app.resources.getQuantityString(R.plurals.backup_restored, restored, restored)
                else -> app.getString(R.string.backup_no_settings)
            }
            State(message = summary, issues = issues)
        }

    fun pickerUnavailable() {
        mutableState.value = State(message = app.getString(R.string.backup_picker_unavailable))
    }

    fun reset(clearPins: Boolean) {
        if (mutableState.value.message != null) return
        mutableState.value = State(running = true, message = "正在恢复默认设置…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try { SettingsReset.apply(app) }
                catch (_: RuntimeException) { SettingsReset.Result.UNCERTAIN }
            }
            finishReset(result, clearPins, { done -> app.simManagement().clearAllForReset(done) }) {
                mutableState.value = State(message = it)
            }
        }
    }

    private fun run(working: String, failure: String, action: () -> State) {
        if (mutableState.value.running) return
        mutableState.value = State(running = true, message = working)
        viewModelScope.launch {
            mutableState.value = withContext(Dispatchers.IO) {
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IOException) {
                    State(message = failure)
                } catch (error: SettingsBackup.BackupException) {
                    State(message = SettingsCatalog.displayLabel(app, error.message))
                } catch (_: RuntimeException) {
                    State(message = failure)
                }
            }
        }
    }
}

internal fun finishReset(result: SettingsReset.Result, clearPins: Boolean,
                         clear: ((ClearResult) -> Unit) -> Unit, report: (String) -> Unit) {
    when (result) {
        SettingsReset.Result.UNAVAILABLE -> return report("无法读取全部设置，未执行重置。请确认 LSPosed 配置服务已连接后重试。")
        SettingsReset.Result.ROLLED_BACK -> return report("保存失败，已恢复原设置。未清除 SIM PIN 凭据。")
        SettingsReset.Result.UNCERTAIN -> return report("部分设置的写入结果无法确认，请重新打开应用核对。未清除 SIM PIN 凭据。")
        SettingsReset.Result.SAVED -> Unit
    }
    val saved = "模块设置已恢复默认，LSPosed 作用域保持不变。"
    val restart = "部分更改需重启手机后生效。"
    if (!clearPins) return report("$saved\n已关闭 SIM 自动解锁，保留了 PIN 凭据和暂存配置。\n$restart")
    fun onCleared(status: ClearResult) {
        val message = when (status) {
            ClearResult.CLEARED -> "已清除两个卡槽的 SIM PIN 凭据和暂存配置。"
            ClearResult.BUSY -> "卡槽正在处理其他操作，未清除 SIM PIN 凭据。"
            ClearResult.PHONE_UNCONFIRMED -> "已清除暂存配置，无法确认电话端的 SIM PIN 凭据已清除。"
            ClearResult.PENDING_UNCONFIRMED -> "已清除电话端的 SIM PIN 凭据，无法确认暂存配置已清除。"
            ClearResult.BOTH_UNCONFIRMED -> "无法确认 SIM PIN 凭据和暂存配置已清除。"
        }
        val retry = if (status == ClearResult.CLEARED) "" else "\n请到「SIM PIN 自动解锁」核对并重试清除。"
        report("$saved\n$message$retry\n$restart")
    }
    try {
        clear(::onCleared)
    } catch (_: RuntimeException) {
        onCleared(ClearResult.BOTH_UNCONFIRMED)
    }
}

@Composable
private fun BackupScreen(activity: SettingsBackupActivity, model: SettingsBackupModel) {
    val app = activity.application as EnhanceApplication
    val state by model.state.collectAsState()
    val appearance = remember(state.running) {
        app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE)
            .getInt(SettingsBackup.APPEARANCE, 0)
    }
    val dark = appearance == 2 || appearance != 1 && isSystemInDarkTheme()
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    if (activity.intent.action == SettingsRoutes.RESET_ACTION) {
        SettingsTheme(app.settingsStyle(), dark, app.usesSystemAccent(), app.settingsAccent()) {
            ResetScreen(activity, state, model::reset)
        }
        return
    }
    val scopes = remember { SettingsBackup.exportScopes() }
    val normalScopes = remember(scopes) {
        scopes.filterNot { it.key() == SettingsBackup.NAVIGATION_INSET_APPS || it.key() == SettingsBackup.NOTIFICATION_APPS }
    }
    var showExportScopes by rememberSaveable { mutableStateOf(false) }
    var showImportScope by rememberSaveable { mutableStateOf(false) }
    var navigationMode by rememberSaveable { mutableStateOf(ImportMode.REPLACE) }
    var notificationMode by rememberSaveable { mutableStateOf(ImportMode.REPLACE) }
    var selectedScopes by rememberSaveable { mutableStateOf(ArrayList(scopes.map { it.key() })) }
    var selectedImportScopes by rememberSaveable { mutableStateOf(ArrayList(normalScopes.map { it.key() })) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.export(uri, selectedScopes.toSet())
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importSettings(uri, selectedImportScopes.toSet(), navigationMode, notificationMode)
    }
    SettingsTheme(app.settingsStyle(), dark, app.usesSystemAccent(), app.settingsAccent()) {
        val colors = SettingsColors
        Scaffold(containerColor = colors.surface,
            topBar = { SettingsToolbar(stringResource(R.string.settings_backup_restore), activity::finish) },
            contentWindowInsets = settingsPageSideInsets()) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).background(colors.surface),
                contentPadding = PaddingValues(SettingsPageGutter, 12.dp, SettingsPageGutter,
                    24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent(stringResource(R.string.backup_export), stringResource(R.string.backup_export_help),
                            enabled = !state.running, onClick = {
                                selectedScopes = ArrayList(scopes.map { it.key() })
                                showExportScopes = true
                            })
                        BasicComponent(stringResource(R.string.backup_import), stringResource(R.string.backup_import_help),
                            enabled = !state.running, onClick = {
                                navigationMode = ImportMode.REPLACE
                                notificationMode = ImportMode.REPLACE
                                selectedImportScopes = ArrayList(normalScopes.map { it.key() })
                                showImportScope = true
                            })
                    }
                }
                state.message?.let { message ->
                    item { Card(Modifier.fillMaxWidth()) { BasicComponent(message) } }
                }
                items(state.issues) { issue ->
                    Card(Modifier.fillMaxWidth()) {
                        val iconPrefix = "状态栏图标 / "
                        val path = if (issue.path().startsWith(iconPrefix))
                            SettingsCatalog.displayLabel(activity, iconPrefix) + issue.path().removePrefix(iconPrefix)
                        else SettingsCatalog.displayLabel(activity, issue.path())
                        BasicComponent(path,
                            SettingsCatalog.displayLabel(activity, issue.reason()))
                    }
                }
            }
        }
        BackupScopeDialog(showImportScope, stringResource(R.string.backup_import), stringResource(R.string.backup_choose_file), dismiss = { showImportScope = false },
            confirmEnabled = selectedImportScopes.isNotEmpty()
                || navigationMode != ImportMode.SKIP || notificationMode != ImportMode.SKIP,
            confirm = {
                showImportScope = false
                try { importPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                catch (_: RuntimeException) { model.pickerUnavailable() }
            }, header = {
                SwitchPreference(selectedImportScopes.size == normalScopes.size, { checked ->
                    selectedImportScopes = if (checked) ArrayList(normalScopes.map { it.key() }) else arrayListOf()
                }, stringResource(R.string.backup_select_normal))
            }) {
            val importModeLabels = listOf(
                stringResource(R.string.backup_skip_rules), stringResource(R.string.backup_replace_rules),
                stringResource(R.string.backup_merge_local), stringResource(R.string.backup_merge_file),
            )
            val importModeHelp = listOf(
                stringResource(R.string.backup_skip_rules_help), stringResource(R.string.backup_replace_rules_help),
                stringResource(R.string.backup_merge_local_help), stringResource(R.string.backup_merge_file_help),
            )
            BasicComponent(stringResource(R.string.backup_per_app_mode),
                tip = importModeLabels.zip(importModeHelp).joinToString("\n\n") { (label, help) -> "$label\n$help" })
            SettingsChoice(stringResource(R.string.backup_navigation_scope), importModeLabels, navigationMode.ordinal,
                { navigationMode = ImportMode.entries[it] })
            SettingsChoice(stringResource(R.string.backup_notification_scope), importModeLabels, notificationMode.ordinal,
                { notificationMode = ImportMode.entries[it] })
            SectionHeading(stringResource(R.string.backup_normal_settings))
            BackupScopeSwitches(normalScopes, selectedImportScopes) { selectedImportScopes = it }
        }
        BackupScopeDialog(showExportScopes, stringResource(R.string.backup_select_export_scopes), stringResource(R.string.backup_continue), dismiss = { showExportScopes = false },
            confirmEnabled = selectedScopes.isNotEmpty(), confirm = {
                showExportScopes = false
                try { export.launch("${BuildConfig.MODULE_NAME}-settings-${LocalDate.now()}.json") }
                catch (_: RuntimeException) { model.pickerUnavailable() }
            }, header = {
                SwitchPreference(selectedScopes.size == scopes.size, { checked ->
                    selectedScopes = if (checked) ArrayList(scopes.map { it.key() }) else arrayListOf()
                }, stringResource(R.string.backup_select_all))
            }) {
            BackupScopeSwitches(scopes, selectedScopes) { selectedScopes = it }
        }
    }
}

@Composable
private fun ResetScreen(activity: SettingsBackupActivity, state: SettingsBackupModel.State, reset: (Boolean) -> Unit) {
    var clearPins by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    BackHandler(enabled = state.running) {}
    Scaffold(containerColor = SettingsColors.surface,
        topBar = { SettingsToolbar(SettingsCatalog.displayLabel(activity, SettingsRoutes.RESET_TITLE), if (state.running) null else activity::finish) },
        contentWindowInsets = settingsPageSideInsets()) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = SettingsPageGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.message != null) {
                Card(Modifier.fillMaxWidth()) { BasicComponent(state.message.lines().joinToString("\n") { SettingsCatalog.displayLabel(activity, it) }) }
                if (!state.running) TextButton(SettingsCatalog.displayLabel(activity, "完成"), activity::finish, Modifier.fillMaxWidth().heightIn(min = 48.dp))
            } else {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(SettingsCatalog.displayLabel(activity, "恢复模块设置"), SettingsCatalog.displayLabel(activity, "关闭所有增强功能，清除自定义图标、磁贴布局和逐应用规则。应用外观、底部导航、入口显示和更新偏好也会恢复默认。"))
                    BasicComponent(SettingsCatalog.displayLabel(activity, "保留 LSPosed 作用域"), SettingsCatalog.displayLabel(activity, "模块启用状态和已勾选的作用域保持不变。不会删除已导出的备份文件。"))
                }
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(clearPins, { clearPins = it }, SettingsCatalog.displayLabel(activity, "同时清除 SIM PIN 凭据"),
                        modifier = Modifier.testTag("reset_clear_pins"),
                        summary = if (clearPins) SettingsCatalog.displayLabel(activity, "删除两个卡槽已保存的 PIN 和暂存配置。设置备份不包含 PIN，清除后无法从备份找回。")
                            else SettingsCatalog.displayLabel(activity, "仅关闭自动解锁，保留两个卡槽已保存的 PIN 和暂存配置。"))
                }
                TextButton(SettingsCatalog.displayLabel(activity, "先备份设置"), { SettingsRoutes.openBackup(activity) }, Modifier.fillMaxWidth().heightIn(min = 48.dp))
                TextButton(SettingsCatalog.displayLabel(activity, SettingsRoutes.RESET_TITLE), { confirm = true },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reset_review"))
            }
        }
    }
    BackupScopeDialog(confirm && state.message == null, SettingsCatalog.displayLabel(activity, "确认恢复默认设置？"),
        if (clearPins) SettingsCatalog.displayLabel(activity, "恢复并清除") else SettingsCatalog.displayLabel(activity, "确认恢复"), dismiss = { confirm = false },
        confirm = { confirm = false; reset(clearPins) }) {
        Text(if (clearPins) SettingsCatalog.displayLabel(activity, "将重置全部模块设置，并永久删除两个卡槽的 SIM PIN 凭据和暂存配置。此操作无法撤销。")
            else SettingsCatalog.displayLabel(activity, "将重置全部模块设置，保留 SIM PIN 凭据和暂存配置。此操作无法撤销。"))
        Text(SettingsCatalog.displayLabel(activity, "LSPosed 作用域保持不变。"))
    }
}

@Composable
private fun BackupScopeSwitches(scopes: List<SettingsBackup.Scope>, selected: List<String>,
                                onSelect: (ArrayList<String>) -> Unit) {
    val activityContext = androidx.compose.ui.platform.LocalContext.current
    scopes.forEach { scope ->
        val key = scope.key()
        val title = when (key) {
            "cloud" -> stringResource(R.string.backup_scope_cloud)
            "battery" -> stringResource(R.string.backup_scope_battery)
            "icons" -> stringResource(R.string.backup_scope_icons)
            SettingsBackup.UI -> stringResource(R.string.backup_scope_ui)
            "integration" -> stringResource(R.string.backup_scope_integration)
            SettingsBackup.MANAGEMENT -> stringResource(R.string.backup_scope_launcher)
            SettingsBackup.UPDATES -> stringResource(R.string.backup_scope_updates)
            SettingsBackup.NAVIGATION_INSET_APPS -> stringResource(R.string.backup_navigation_scope)
            SettingsBackup.NOTIFICATION_APPS -> stringResource(R.string.backup_notification_scope)
            else -> if (key == "control_center") SettingsCatalog.displayLabel(activityContext, scope.title())
                else SettingsLayout.page(key)?.displayTitle(activityContext) ?: SettingsCatalog.displayLabel(activityContext, scope.title())
        }
        SwitchPreference(key in selected, { checked ->
            onSelect(ArrayList(if (checked) selected + key else selected - key))
        }, title)
    }
}

@Composable
private fun BackupScopeDialog(
    show: Boolean,
    title: String,
    confirmLabel: String,
    dismiss: () -> Unit,
    confirm: () -> Unit,
    confirmEnabled: Boolean = true,
    header: (@Composable () -> Unit)? = null,
    options: @Composable ColumnScope.() -> Unit,
) {
    WindowDialog(show, title, dismiss) {
        val bodyHeight = (LocalConfiguration.current.screenHeightDp * .54f).dp.coerceAtMost(400.dp)
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = bodyHeight),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                header?.invoke()
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp), content = options)
            }
            AdaptiveButtonRow {
                TextButton(stringResource(R.string.cancel), dismiss, Modifier.heightIn(min = 48.dp))
                TextButton(confirmLabel, confirm, Modifier.heightIn(min = 48.dp), enabled = confirmEnabled)
            }
        }
    }
}
