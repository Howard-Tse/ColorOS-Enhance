package dev.howard.colorosenhance

import android.content.Context
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.howard.colorosenhance.SettingsBackup.ImportMode
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold

/** The same file picker and result screen serve both settings frontends. */
class SettingsBackupActivity : AppCompatActivity() {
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

    fun export(uri: Uri, scopes: Set<String>) = run("正在导出设置…", "无法写入文件，请换一个保存位置后重试。") {
        val issues = mutableListOf<SettingsBackup.Issue>()
        val encoded = SettingsBackup.export(app, scopes, issues)
        val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        output.use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
        State(message = if (issues.isEmpty()) "设置已导出。" else "已部分导出，跳过 ${issues.size} 项。", issues = issues)
    }

    fun importSettings(uri: Uri, scopes: Set<String>, navigationMode: ImportMode, notificationMode: ImportMode) =
        run("正在恢复设置…", "无法读取配置文件。") {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
            val plan = input.use { SettingsBackup.decode(SettingsBackup.read(it), scopes, navigationMode, notificationMode) }
            val result = SettingsBackup.restore(app, plan)
            val restored = result.restored()
            val issues = result.issues()
            val summary = when {
                issues.isNotEmpty() -> "已恢复 ${restored} 项，${issues.size} 项未导入。"
                restored != 0 -> "已恢复 ${restored} 项。"
                else -> "文件中没有可恢复的设置。"
            }
            State(message = summary, issues = issues)
        }

    fun pickerUnavailable() {
        mutableState.value = State(message = "无法打开系统文件选择器。")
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
                    State(message = error.message)
                } catch (_: RuntimeException) {
                    State(message = failure)
                }
            }
        }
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
            topBar = { SettingsToolbar("设置备份与恢复", activity::finish) },
            contentWindowInsets = settingsPageSideInsets()) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).background(colors.surface),
                contentPadding = PaddingValues(SettingsPageGutter, 12.dp, SettingsPageGutter,
                    24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent("导出设置", "备份可包含自定义图片、文字与逐应用规则，请妥善保管。",
                            enabled = !state.running, onClick = {
                                selectedScopes = ArrayList(scopes.map { it.key() })
                                showExportScopes = true
                            })
                        BasicComponent("导入设置", "选择文件并覆盖其中可识别的设置。",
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
                    Card(Modifier.fillMaxWidth()) { BasicComponent(issue.path(), issue.reason()) }
                }
            }
        }
        BackupScopeDialog(showImportScope, "导入设置", "选择文件", dismiss = { showImportScope = false },
            confirmEnabled = selectedImportScopes.isNotEmpty()
                || navigationMode != ImportMode.SKIP || notificationMode != ImportMode.SKIP,
            confirm = {
                showImportScope = false
                try { importPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                catch (_: RuntimeException) { model.pickerUnavailable() }
            }, header = {
                SwitchPreference(selectedImportScopes.size == normalScopes.size, { checked ->
                    selectedImportScopes = if (checked) ArrayList(normalScopes.map { it.key() }) else arrayListOf()
                }, "全选普通设置")
            }) {
            BasicComponent("逐应用规则导入方式", tip = importModeHelp)
            SettingsChoice(SettingsBackup.NAVIGATION_INSET_APPS_TITLE, importModeLabels, navigationMode.ordinal,
                { navigationMode = ImportMode.entries[it] })
            SettingsChoice(SettingsBackup.NOTIFICATION_APPS_TITLE, importModeLabels, notificationMode.ordinal,
                { notificationMode = ImportMode.entries[it] })
            SectionHeading("普通设置")
            BackupScopeSwitches(normalScopes, selectedImportScopes) { selectedImportScopes = it }
        }
        BackupScopeDialog(showExportScopes, "选择导出范围", "继续", dismiss = { showExportScopes = false },
            confirmEnabled = selectedScopes.isNotEmpty(), confirm = {
                showExportScopes = false
                try { export.launch("${BuildConfig.MODULE_NAME}-settings-${LocalDate.now()}.json") }
                catch (_: RuntimeException) { model.pickerUnavailable() }
            }, header = {
                SwitchPreference(selectedScopes.size == scopes.size, { checked ->
                    selectedScopes = if (checked) ArrayList(scopes.map { it.key() }) else arrayListOf()
                }, "全选")
            }) {
            BackupScopeSwitches(scopes, selectedScopes) { selectedScopes = it }
        }
    }
}

@Composable
private fun BackupScopeSwitches(scopes: List<SettingsBackup.Scope>, selected: List<String>,
                                onSelect: (ArrayList<String>) -> Unit) {
    scopes.forEach { scope ->
        val key = scope.key()
        SwitchPreference(key in selected, { checked ->
            onSelect(ArrayList(if (checked) selected + key else selected - key))
        }, scope.title())
    }
}

private val importModeLabels = listOf("不导入", "覆盖导入", "合并 · 本地优先", "合并 · 文件优先")
private val importModeHelp = """
    不导入
    保留当前规则。

    覆盖导入
    用文件中的规则替换对应范围，文件中的空名单也会恢复。

    合并 · 本地优先
    保留双方独有的规则，遇到冲突时用本地规则。

    合并 · 文件优先
    保留双方独有的规则，遇到冲突时用文件中的规则。
""".trimIndent()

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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("取消", dismiss, Modifier.weight(1f).heightIn(min = 48.dp))
                TextButton(confirmLabel, confirm, Modifier.weight(1f).heightIn(min = 48.dp), enabled = confirmEnabled)
            }
        }
    }
}
