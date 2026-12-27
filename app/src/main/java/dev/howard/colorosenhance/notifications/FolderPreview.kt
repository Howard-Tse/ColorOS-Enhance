package dev.howard.colorosenhance.notifications

import androidx.compose.ui.res.stringResource
import dev.howard.colorosenhance.R
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.notifications.NotificationFolderSamples.Action
import dev.howard.colorosenhance.notifications.NotificationFolderSamples.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun FolderPreview(modifier: Modifier, preferRail: Boolean) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val names = listOf(stringResource(R.string.preview_rules), stringResource(R.string.preview_list), stringResource(R.string.preview_rail))
    var mode by rememberSaveable { mutableStateOf(if (preferRail) Mode.RAIL else Mode.LIST) }
    var current by remember { mutableStateOf<Mode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) }
    val canUpdate = !busy && current == mode
    suspend fun readMode() = withContext(Dispatchers.IO) {
        runCatching { NotificationFolderSamples.current(context) }.getOrNull()
    }
    LaunchedEffect(Unit) {
        current = readMode()
        current?.let { mode=it }
    }
    fun send(action: Action) {
        if (busy) return
        busy = true
        settings = false
        scope.launch {
            try {
                val batches = if (action==Action.MORE) 6 else 1
                for (i in 0 until batches) {
                    if (i>0) delay(1150)
                    if (batches>1) notice = resources.getString(R.string.preview_batch, i + 1)
                    val result=withContext(Dispatchers.IO) { NotificationFolderSamples.run(context,mode,action,i) }
                    notice = resources.getString(result.message)
                    settings=result.requiresSettings()
                    if (result!=NotificationFolderSamples.Result.UPDATED) break
                }
                delay(400)
                current=readMode()
            } finally { busy=false }
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) send(Action.START)
        else { notice=resources.getString(R.string.preview_permission); settings=true }
    }
    FolderList(modifier) {
        item {
            Card(Modifier.fillMaxWidth()) {
                SettingsChoice(stringResource(R.string.preview_mode), names, mode.ordinal, { mode = Mode.entries[it]; notice = "" }, enabled = !busy)
                BasicComponent(if (current == null) stringResource(R.string.preview_send) else stringResource(R.string.preview_resend),
                    stringResource(R.string.preview_silent), enabled = !busy, onClick = {
                        val permission = Manifest.permission.POST_NOTIFICATIONS
                        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) send(Action.START)
                        else request.launch(permission)
                    })
                if (current != null) BasicComponent(stringResource(R.string.preview_clear), enabled = !busy, onClick = { send(Action.CLEAR) })
            }
        }
        if (notice.isNotBlank()) item { FolderNote(notice) }
        if (settings) item {
            TextButton(stringResource(R.string.preview_open), {
                runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    .onFailure { notice = resources.getString(R.string.preview_check) }
            }, Modifier.fillMaxWidth())
        }
        item {
            FolderNote(if (mode == Mode.RULES) stringResource(R.string.preview_rules_help)
                else stringResource(R.string.preview_sample_help))
        }
        if (mode == Mode.RAIL) item {
            FolderNote(stringResource(R.string.preview_rail_help))
        }
        if (current == mode) {
            item { SectionHeading(stringResource(R.string.preview_change)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(stringResource(R.string.preview_progress), enabled = canUpdate, onClick = { send(Action.UPDATE) })
                    BasicComponent(stringResource(R.string.preview_move), enabled = canUpdate, onClick = { send(Action.MOVE) })
                    BasicComponent(stringResource(R.string.preview_withdraw), enabled = canUpdate, onClick = { send(Action.WITHDRAW) })
                    BasicComponent(stringResource(R.string.preview_repost), enabled = canUpdate, onClick = { send(Action.REPOST) })
                }
            }
            item { SectionHeading(stringResource(R.string.preview_more)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(stringResource(R.string.preview_group), enabled = canUpdate, onClick = { send(Action.GROUP) })
                    BasicComponent(stringResource(R.string.preview_ongoing), enabled = canUpdate, onClick = { send(Action.PIN) })
                    BasicComponent(if (mode == Mode.RULES) stringResource(R.string.preview_batches) else stringResource(R.string.preview_folders),
                        stringResource(R.string.preview_total), enabled = canUpdate, onClick = { send(Action.MORE) })
                }
            }
        }
    }
}
