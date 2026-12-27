package dev.howard.colorosenhance.notifications

import androidx.compose.ui.res.stringResource
import dev.howard.colorosenhance.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.notifications.NotificationFolders.Field

@Composable
internal fun FolderPicker(modifier: Modifier, selection: FolderSelection) {
    val installed by installedSettingsApplications()
    val field = selection.rule.field()
    val query = selection.query.trim()
    val apps = remember(installed, query, selection) {
        installed.orEmpty().filter { it.name.contains(query, true) || it.pkg.contains(query, true) }
            .sortedBy { it.pkg !in selection.initial }
    }
    val source = selection.source
    val list = rememberLazyListState()
    val contentPadding = PaddingValues(SettingsAppListGutter, 8.dp, SettingsAppListGutter, 28.dp)
    val body = modifier.navigationBarsPadding().imePadding()
    if (source == null) {
        LazyColumn(body, state = list, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("search") { SettingsSearchBar(selection.query, { selection.query = it }, stringResource(R.string.folder_search)) }
            item("count") { SectionHeading(stringResource(R.string.folder_count, selection.choices.size)) }
            if (installed == null) item { SettingsProgress() }
            else if (apps.isEmpty()) item { BasicComponent(stringResource(R.string.folder_no_match)) }
            items(apps, key = { it.pkg }) { app ->
                Card(Modifier.fillMaxWidth()) {
                    if (field == Field.APP) SettingsAppSelectionRow(app.name, app.pkg, app.pkg in selection.choices,
                        { selection.toggle(app.pkg, it) }) { SettingsApplicationIcon(app.pkg) }
                    else BasicComponent(app.name, app.pkg, onClick = { selection.source = app.pkg },
                        startAction = { SettingsApplicationIcon(app.pkg) },
                        endActions = { Text("›", color = SettingsColors.onSurfaceVariantSummary) })
                }
            }
        }
    } else key(source) {
        val context = LocalContext.current
        val main by channelMetadata(context, source, NotificationCloudRules.MAIN_APP, 0)
        val instances = listOf(Instance(NotificationCloudRules.MAIN_APP, stringResource(R.string.folder_original))) + main?.instances.orEmpty()
        var index by rememberSaveable { mutableIntStateOf(0) }
        val serial = instances[index.coerceIn(instances.indices)].serial
        val isChannel = field == Field.CHANNEL
        val clone by channelMetadata(context, source, serial, 0, serial >= 0 && isChannel)
        val data = if (serial >= 0) clone else main
        LazyColumn(body, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(installed?.firstOrNull { it.pkg == source }?.name ?: source,
                        stringResource(R.string.folder_count, selection.choices.size), startAction = { SettingsApplicationIcon(source) })
                    if (isChannel) SettingsChoice(stringResource(R.string.folder_app_instance), instances.map { it.label }, index, { index = it })
                }
            }
            if (!isChannel) items(instances) { inst ->
                val id = "${inst.serial}:$source"
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(id in selection.choices, { selection.toggle(id, it) }, inst.label)
                }
            } else {
                item { FolderNote(data?.message ?: stringResource(R.string.folder_loading)) }
                items(data?.channels.orEmpty()) { channel ->
                    val id = "$serial:$source/${channel.id}"
                    Card(Modifier.fillMaxWidth()) {
                        SwitchPreference(id in selection.choices, { selection.toggle(id, it) },
                            channel.name ?: channel.id, summary = channel.id)
                    }
                }
            }
        }
    }
}
