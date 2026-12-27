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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import dev.howard.colorosenhance.BuildConfig
import dev.howard.colorosenhance.R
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
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(dev.howard.colorosenhance.AppLanguage.forModule(base))
    }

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
        val checked = withContext(Dispatchers.IO) { GitHubUpdateClient().check(selectedChannel, activity) }
        result = checked
        app.launchUpdates().manualResult(selectedChannel, checked)
        loading = false
    }
    SettingsTheme(app.settingsStyle(), dark = !lightBars, app.usesSystemAccent(), app.settingsAccent()) {
        val colors = SettingsColors
        Box(Modifier.fillMaxSize().background(colors.surface)) {
            Scaffold(containerColor = colors.surface, topBar = { SettingsToolbar(stringResource(R.string.settings_check_updates), activity::finish)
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
                            }, stringResource(R.string.update_launch_reminder), summary = stringResource(R.string.update_launch_reminder_help))
                            SwitchPreference(includePrereleases, { include ->
                                app.setPreferPrereleases(include)
                                includePrereleases = include
                                result = null
                                loading = true
                            }, stringResource(R.string.update_prefer_prereleases), summary = stringResource(R.string.update_prefer_prereleases_help))
                        }
                    }
                    item("status") {
                        Card(Modifier.fillMaxWidth()) {
                            val release = result?.release()
                            val title = when {
                                loading -> stringResource(R.string.update_checking)
                                release == null -> stringResource(R.string.update_check_incomplete)
                                release.newerThan(BuildConfig.VERSION_CODE.toLong()) ->
                                    stringResource(if (release.prerelease()) R.string.settings_found_prerelease
                                        else R.string.settings_found_release, release.versionName())
                                else -> stringResource(R.string.update_none)
                            }
                            val summary = if (release == null) {
                                stringResource(R.string.settings_current_version, BuildConfig.VERSION_NAME)
                            } else {
                                val versions = if (release.prerelease()) R.string.update_versions_prerelease
                                    else R.string.update_versions_stable
                                stringResource(versions, BuildConfig.VERSION_NAME, release.versionName())
                            }
                            BasicComponent(title = title, summary = summary)
                            if (!loading && release == null) Text(result?.error().orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 14.sp)
                            TextButton(if (loading) stringResource(R.string.update_checking) else stringResource(R.string.update_recheck), { if (!loading) request++ }, Modifier.fillMaxWidth().padding(12.dp))
                            if (!loading && release != null && release.newerThan(BuildConfig.VERSION_CODE.toLong()))
                                TextButton(stringResource(R.string.update_download_browser), { UpdateLinks.browser(activity, release.apkUrl()) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                        }
                    }
                    val release = result?.release()
                    if (release != null && release.hasNotes()) item("notes") {
                        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
                            Text(stringResource(R.string.update_release_notes), fontSize = 18.sp)
                            ReleaseNotesText(release, Modifier.padding(top = 12.dp))
                        }
                    }
                    item("links") {
                        Card(Modifier.fillMaxWidth()) {
                            val pageUrl = release?.pageUrl() ?: if (includePrereleases) ReleaseInfo.SOURCE_RELEASES_URL else ReleaseInfo.RELEASES_URL
                            BasicComponent(title = stringResource(R.string.update_publication_page), summary = if (pageUrl.startsWith(ReleaseInfo.SOURCE_RELEASES_URL)) stringResource(R.string.update_source_repository) else stringResource(R.string.update_module_repository), onClick = {
                                UpdateLinks.browser(activity, pageUrl)
                            })
                            BasicComponent(title = stringResource(R.string.settings_github_repository), summary = stringResource(R.string.settings_github_repository_help), onClick = { UpdateLinks.repository(activity) })
                            BasicComponent(title = stringResource(R.string.settings_coolapk_feedback), onClick = { UpdateLinks.coolapkFeedback(activity) })
                            BasicComponent(title = stringResource(R.string.settings_qq_group), summary = stringResource(R.string.settings_qq_group_help),
                                onClick = { UpdateLinks.joinQqGroup(activity) })
                        }
                    }
                    item("privacy") {
                        BasicComponent(title = stringResource(R.string.update_about), summary = stringResource(R.string.update_manual_help),
                            tip = stringResource(R.string.update_privacy))
                    }
                }
            }
        }
    }
}
