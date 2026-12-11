package dev.howard.colorosenhance.updates

import android.content.Context
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import dev.howard.colorosenhance.BuildConfig
import dev.howard.colorosenhance.EnhanceApplication
import dev.howard.colorosenhance.BasicComponent
import dev.howard.colorosenhance.Card
import dev.howard.colorosenhance.SettingsColors
import dev.howard.colorosenhance.SettingsPageGutter
import dev.howard.colorosenhance.SettingsPresentation
import dev.howard.colorosenhance.SettingsTheme
import dev.howard.colorosenhance.SettingsToolbar
import dev.howard.colorosenhance.SwitchPreference
import dev.howard.colorosenhance.Text
import dev.howard.colorosenhance.TextButton
import dev.howard.colorosenhance.settingsPageSideInsets
import top.yukonga.miuix.kmp.basic.Scaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared manual update screen for both frontends. */
class UpdateActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { UpdateScreen(this) }
    }
}

@Composable
private fun UpdateScreen(activity: UpdateActivity) {
    val app = activity.application as EnhanceApplication
    val appearance = remember { activity.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE).getInt("appearance", 0).coerceIn(0, 2) }
    val lightBars = when (appearance) { 1 -> true; 2 -> false; else -> !isSystemInDarkTheme() }
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    var request by rememberSaveable { mutableIntStateOf(0) }
    var showUpdatePrompts by remember { mutableStateOf(app.updatePromptsEnabled()) }
    var includePrereleases by remember { mutableStateOf(app.prefersPrereleases()) }
    var loading by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<GitHubUpdateClient.Result?>(null) }
    LaunchedEffect(request, includePrereleases) {
        val selectedChannel = includePrereleases
        loading = true
        result = null
        val checked = withContext(Dispatchers.IO) { GitHubUpdateClient().check(selectedChannel) }
        result = checked
        app.launchUpdates().manualResult(selectedChannel, checked)
        loading = false
    }
    SettingsTheme(app.settingsStyle(), dark = !lightBars, app.usesSystemAccent(), app.settingsAccent()) {
        val colors = SettingsColors
        Box(Modifier.fillMaxSize().background(colors.surface)) {
            Scaffold(containerColor = colors.surface, topBar = { SettingsToolbar("检查更新", activity::finish)
            }, contentWindowInsets = settingsPageSideInsets()) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(SettingsPageGutter, 12.dp, SettingsPageGutter,
                        32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item("channel") {
                        Card(Modifier.fillMaxWidth()) {
                            SwitchPreference(showUpdatePrompts, { enabled ->
                                app.setUpdatePromptsEnabled(enabled)
                                showUpdatePrompts = enabled
                            }, "启动时提醒新版本", summary = "发现新版本时弹窗提醒。")
                            SwitchPreference(includePrereleases, { include ->
                                app.setPreferPrereleases(include)
                                includePrereleases = include
                                result = null
                                loading = true
                            }, "优先检查预发布版本", summary = "开启后从 GitHub 源码仓库检查预发布版和正式版。关闭时只检查正式版。")
                        }
                    }
                    item("status") {
                        Card(Modifier.fillMaxWidth()) {
                            val release = result?.release()
                            val channel = if (release?.prerelease() == true) "预发布版" else "正式版"
                            val title = when {
                                loading -> "正在检查…"
                                release == null -> "检查未完成"
                                release.newerThan(BuildConfig.VERSION_CODE.toLong()) ->
                                    "${if (release.prerelease()) "发现预发布版" else "发现新版本"} ${release.versionName()}"
                                else -> "暂无更新"
                            }
                            BasicComponent(title = title, summary = "当前版本 ${BuildConfig.VERSION_NAME}" +
                                if (release == null) "" else " · 可用$channel ${release.versionName()}")
                            if (!loading && release == null) Text(result?.error().orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 14.sp)
                            TextButton(if (loading) "正在检查…" else "重新检查", { if (!loading) request++ }, Modifier.fillMaxWidth().padding(12.dp))
                            if (!loading && release != null && release.newerThan(BuildConfig.VERSION_CODE.toLong()))
                                TextButton("在浏览器中下载 APK", { UpdateLinks.browser(activity, release.apkUrl()) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                        }
                    }
                    val release = result?.release()
                    if (release != null && release.hasNotes()) item("notes") {
                        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
                            Text("版本说明", fontSize = 18.sp)
                            ReleaseNotesText(release, Modifier.padding(top = 12.dp))
                        }
                    }
                    item("links") {
                        Card(Modifier.fillMaxWidth()) {
                            val pageUrl = release?.pageUrl() ?: if (includePrereleases) ReleaseInfo.SOURCE_RELEASES_URL else ReleaseInfo.RELEASES_URL
                            BasicComponent(title = "查看发布页", summary = if (pageUrl.startsWith(ReleaseInfo.SOURCE_RELEASES_URL)) "GitHub · 源码仓库" else "GitHub · LSPosed 模块仓库", onClick = {
                                UpdateLinks.browser(activity, pageUrl)
                            })
                            BasicComponent(title = "GitHub 仓库", summary = "源码、使用说明与问题反馈", onClick = { UpdateLinks.repository(activity) })
                            BasicComponent(title = "酷安反馈", onClick = { UpdateLinks.coolapkFeedback(activity) })
                            BasicComponent(title = "QQ 交流群", summary = "模块交流与问题反馈",
                                onClick = { UpdateLinks.joinQqGroup(activity) })
                        }
                    }
                    item("privacy") {
                        BasicComponent(title = "关于更新检查", summary = "手动检查也会显示已跳过的版本。",
                            tip = "通过 HTTPS 访问 GitHub。GitHub 会收到请求的 IP 地址，模块配置与设备标识不会随请求发送。APK 在浏览器中下载，由安装器确认安装。")
                    }
                }
            }
        }
    }
}
