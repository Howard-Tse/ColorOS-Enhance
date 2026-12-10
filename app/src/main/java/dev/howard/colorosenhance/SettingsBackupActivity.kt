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
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
        val encoded = SettingsBackup.export(app, scopes)
        val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        output.use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
        State(message = "设置已导出。")
    }

    fun importSettings(uri: Uri) = run("正在恢复设置…", "无法读取配置文件。") {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
        val plan = input.use { SettingsBackup.decode(SettingsBackup.read(it)) }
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
    var showExportScopes by rememberSaveable { mutableStateOf(false) }
    var selectedScopes by rememberSaveable { mutableStateOf(ArrayList(scopes.map { it.key() })) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.export(uri, selectedScopes.toSet())
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importSettings(uri)
    }
    SettingsTheme(app.settingsStyle(), dark, app.usesSystemAccent(), app.settingsAccent()) {
        val colors = SettingsColors
        Scaffold(containerColor = colors.surface,
            topBar = { SettingsToolbar("设置备份与恢复", activity::finish) },
            contentWindowInsets = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).background(colors.surface),
                contentPadding = PaddingValues(20.dp, 12.dp, 20.dp,
                    24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent("导出设置", "将普通设置保存为 JSON 文件。",
                            enabled = !state.running, onClick = {
                                selectedScopes = ArrayList(scopes.map { it.key() })
                                showExportScopes = true
                            })
                        BasicComponent("导入设置", "选择文件并覆盖其中可识别的设置。",
                            enabled = !state.running, onClick = {
                                try { importPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                                catch (_: RuntimeException) { model.pickerUnavailable() }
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
        WindowDialog(showExportScopes, "选择导出范围", { showExportScopes = false }) {
            val allSelected = selectedScopes.size == scopes.size
            SwitchPreference(allSelected, { checked ->
                selectedScopes = if (checked) ArrayList(scopes.map { it.key() }) else arrayListOf()
            }, "全选")
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                scopes.forEach { scope ->
                    val key = scope.key()
                    SwitchPreference(key in selectedScopes, { checked ->
                        selectedScopes = ArrayList(if (checked) selectedScopes + key else selectedScopes - key)
                    }, scope.title())
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton("取消", { showExportScopes = false })
                TextButton("继续", {
                    showExportScopes = false
                    try { export.launch("ColorOS-Enhance-settings-${LocalDate.now()}.json") }
                    catch (_: RuntimeException) { model.pickerUnavailable() }
                }, enabled = selectedScopes.isNotEmpty())
            }
        }
    }
}
