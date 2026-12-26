package dev.howard.colorosenhance.notifications

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal object NotificationAppLabels {
    @JvmStatic fun label(context: Context, pkg: String): String = runCatching {
        val manager = context.packageManager
        manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}

private data class Channel(val id: String, val name: String?)
private data class Instance(val serial: Int, val label: String)
private data class ChannelData(val channels: List<Channel>, val instances: List<Instance>, val message: String)
private val mainInstance = Instance(NotificationCloudRules.MAIN_APP, "本体")
private val conversion = NotificationCloudRules.Mode.entries.map(NotificationCloudRules::label)

@Composable
internal fun NotificationApplicationList(rules: NotificationCloudRules, writable: Boolean, open: (String) -> Unit,
                                         modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var onlyConfigured by rememberSaveable { mutableStateOf(false) }
    val installed by installedSettingsApplications()
    val apps = installed
    if (apps == null) {
        Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
        return
    }
    val configured = remember(rules) {
        rules.allowed() + rules.denied() + rules.appFloating().keys + rules.appCapsule().keys +
            rules.overrides().keys.map { it.substringBefore('/') } + rules.clones().keys.map { it.substringAfter(':') }
    }
    val entries = remember(apps, configured, query, onlyConfigured) {
        apps
            .filter { NotificationCloudRules.validPackage(it.pkg) && (!onlyConfigured || it.pkg in configured) &&
                (it.name.contains(query.trim(), ignoreCase = true) || it.pkg.contains(query.trim(), ignoreCase = true)) }
            .sortedBy { it.pkg !in configured }
    }
    LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(SettingsAppListGutter, 8.dp, SettingsAppListGutter, 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("search") {
            SettingsSearchBar(query, { query = it }, SettingsCatalog.displayLabel(context, "搜索应用名称或包名"))
        }
        item("filter") {
            SettingsTabs(listOf(SettingsCatalog.displayLabel(context, "全部应用"), SettingsCatalog.displayLabel(context, "已配置")), if (onlyConfigured) 1 else 0, { onlyConfigured = it == 1 })
        }
        if (entries.isEmpty()) item("empty") {
            BasicComponent(if (onlyConfigured && query.isBlank()) SettingsCatalog.displayLabel(context, "还没有已配置的应用") else SettingsCatalog.displayLabel(context, "没有匹配的应用"))
        }
        items(entries, key = { it.pkg }) { app ->
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(app.name, app.pkg.takeUnless { it == app.name }, enabled = writable,
                    startAction = { SettingsApplicationIcon(app.pkg) }, onClick = { open(app.pkg) },
                    endActions = {
                        if (app.pkg in configured) Text(SettingsCatalog.displayLabel(context, "已配置"), color = SettingsColors.onSurfaceVariantSummary)
                        Text("›", color = SettingsColors.onSurfaceVariantSummary)
                    })
            }
        }
    }
}

@Composable
internal fun NotificationSelectionDialog(rules: NotificationCloudRules, close: () -> Unit, save: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val installed by installedSettingsApplications()
    val initial: Set<String> = if (rules.denylist()) rules.denied() else rules.allowed()
    var selected by remember(rules) { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var tooMany by remember { mutableStateOf(false) }
    val entries = remember(installed, query, initial) {
        val apps = installed.orEmpty().filter { NotificationCloudRules.validPackage(it.pkg) }
        val known = apps.mapTo(hashSetOf()) { it.pkg }
        (apps + (initial - known).sorted().map { SettingsApplication(it, it) })
            .filter { it.name.contains(query.trim(), true) || it.pkg.contains(query.trim(), true) }
            .sortedBy { it.pkg !in initial }
    }
    val dialogBodyHeight = (LocalConfiguration.current.screenHeightDp * .68f).dp.coerceAtMost(476.dp)
    WindowDialog(true, if (rules.denylist()) SettingsCatalog.displayLabel(context, "选择黑名单应用") else SettingsCatalog.displayLabel(context, "选择白名单应用"), close) {
        Column(Modifier.fillMaxWidth().height(dialogBodyHeight)) {
            SettingsSearchBar(query, { query = it }, SettingsCatalog.displayLabel(context, "搜索应用名称或包名"))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (installed == null) SettingsProgress()
                else if (entries.isEmpty()) BasicComponent(SettingsCatalog.displayLabel(context, "没有匹配的应用"))
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.pkg }) { app ->
                        val checked = app.pkg in selected
                        SettingsAppSelectionRow(app.name, app.pkg, checked, {
                            selected = if (it) selected + app.pkg else selected - app.pkg
                            tooMany = false
                        }) { SettingsApplicationIcon(app.pkg) }
                    }
                }
            }
            if (tooMany) Text(SettingsCatalog.displayLabel(context, "规则过多，请减少所选应用后重试。"), color = SettingsColors.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(resources.getString(R.string.cancel), close, Modifier.weight(1f))
                TextButton(resources.getString(R.string.save), {
                    try {
                        val key = if (rules.denylist()) "denied" else "allowed"
                        save(rules.with(key, org.json.JSONArray(selected.sorted())).encode())
                        close()
                    } catch (_: IllegalArgumentException) { tooMany = true }
                }, Modifier.weight(1f), enabled = installed != null)
            }
        }
    }
}

@Composable
internal fun NotificationApplicationDetail(pkg: String, initial: NotificationCloudRules, writable: Boolean,
                                           onSave: (NotificationCloudRules) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var draft by remember(initial, pkg) { mutableStateOf(initial) }
    var requestedSerial by rememberSaveable(pkg) { mutableIntStateOf(NotificationCloudRules.MAIN_APP) }
    var refresh by remember { mutableIntStateOf(0) }
    var channelEditor by remember { mutableStateOf<String?>(null) }
    val main by channelMetadata(context, pkg, NotificationCloudRules.MAIN_APP, refresh)
    val known = remember(main) { listOf(mainInstance) + main?.instances.orEmpty().distinctBy { it.serial } }
    val selected = known.indexOfFirst { it.serial == requestedSerial }
    LaunchedEffect(main, selected) {
        if (main != null && selected < 0) {
            channelEditor = null
            requestedSerial = NotificationCloudRules.MAIN_APP
        }
    }
    if (main == null && selected < 0) {
        Box(modifier, contentAlignment = Alignment.Center) { SettingsProgress() }
        return
    }
    val serial = known[selected.coerceAtLeast(0)].serial
    val clone = draft.cloneRule(pkg, serial)
    val cloneData by channelMetadata(context, pkg, serial, refresh, enabled = serial != NotificationCloudRules.MAIN_APP)
    val data = if (serial == NotificationCloudRules.MAIN_APP) main else cloneData
    val rule = clone?.app() ?: draft.mainRule(pkg)
    val inherit = serial != NotificationCloudRules.MAIN_APP && clone?.inherit() != false
    fun update(value: NotificationCloudRules.AppRule, follows: Boolean = inherit) {
        draft = if (serial != NotificationCloudRules.MAIN_APP)
            draft.editClone(pkg, serial, NotificationCloudRules.CloneRule(follows, value))
        else {
            val overrides = value.channels().mapKeys { (channel, _) -> "$pkg/$channel" }.toMutableMap()
            value.mode()?.let { overrides[pkg] = it }
            draft.editApp(pkg, value.allowed(), value.denied(), value.floating(), overrides, value.capsule())
        }
    }
    Column(modifier.imePadding().padding(horizontal = SettingsAppListGutter)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("instance") {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(NotificationAppLabels.label(context, pkg), pkg,
                        startAction = { SettingsApplicationIcon(pkg) })
                    if (known.size > 1) SettingsChoice(SettingsCatalog.displayLabel(context, "应用实例"), known.map { if (it.serial == NotificationCloudRules.MAIN_APP) SettingsCatalog.displayLabel(context, it.label) else it.label }, selected.coerceAtLeast(0), {
                        channelEditor = null
                        requestedSerial = known[it].serial
                    })
                    if (serial != NotificationCloudRules.MAIN_APP)
                        SwitchPreference(inherit, { follows ->
                            val instance = if (!follows && clone == null)
                                rule.copy(capsule = NotificationCloudRules.CapsuleAppearance.INHERIT) else rule
                            update(instance, follows)
                        }, SettingsCatalog.displayLabel(context, "跟随本体配置"), enabled = writable)
                }
            }
            if (!inherit) {
                item("rules") {
                    SectionHeading(SettingsCatalog.displayLabel(context, "转换规则"))
                    Card(Modifier.fillMaxWidth()) {
                        val list = if (draft.denylist()) SettingsCatalog.displayLabel(context, "全局使用黑名单") else SettingsCatalog.displayLabel(context, "全局使用白名单")
                        SwitchPreference(rule.allowed(), { update(rule.copy(allowed = it)) },
                            SettingsCatalog.displayLabel(context, "加入白名单"), enabled = writable, summary = list.takeUnless { draft.denylist() })
                        SwitchPreference(rule.denied(), { update(rule.copy(denied = it)) },
                            SettingsCatalog.displayLabel(context, "加入黑名单"), enabled = writable, summary = list.takeIf { draft.denylist() })
                        SettingsChoice(SettingsCatalog.displayLabel(context, "默认转换方式"), listOf(SettingsCatalog.displayLabel(context, "按通知种类")) + SettingsCatalog.displayLabels(context, conversion), (rule.mode()?.ordinal ?: -1) + 1,
                            { update(rule.copy(mode = NotificationCloudRules.Mode.entries.getOrNull(it - 1))) }, enabled = writable)
                        SettingsChoice(SettingsCatalog.displayLabel(context, "卡片浮窗按钮"), listOf(SettingsCatalog.displayLabel(context, "跟随全局"), SettingsCatalog.displayLabel(context, "开启"), SettingsCatalog.displayLabel(context, "关闭")), (rule.floating()?.ordinal ?: -1) + 1,
                            { update(rule.copy(floating = NotificationCloudRules.Floating.entries.getOrNull(it - 1))) }, enabled = writable)
                    }
                }
                item("capsule_appearance") {
                    SectionHeading(SettingsCatalog.displayLabel(context, "胶囊外观"))
                    Card(Modifier.fillMaxWidth()) {
                        val capsule = rule.capsule()
                        SettingsChoice(SettingsCatalog.displayLabel(context, "胶囊左侧图标"), listOf(SettingsCatalog.displayLabel(context, "跟随全局")) + SettingsCatalog.displayLabels(context, NotificationSettingsOptions.CAPSULE_ICONS),
                            (capsule.icon()?.ordinal ?: -1) + 1, {
                                update(rule.copy(capsule = NotificationCloudRules.CapsuleAppearance(
                                    NotificationCloudRules.CapsuleIcon.entries.getOrNull(it - 1), capsule.text())))
                            }, enabled = writable)
                        SettingsChoice(SettingsCatalog.displayLabel(context, "胶囊右侧内容"), listOf(SettingsCatalog.displayLabel(context, "跟随全局")) + SettingsCatalog.displayLabels(context, NotificationSettingsOptions.CAPSULE_TEXT),
                            (capsule.text()?.ordinal ?: -1) + 1, {
                                update(rule.copy(capsule = NotificationCloudRules.CapsuleAppearance(
                                    capsule.icon(), NotificationCloudRules.CapsuleText.entries.getOrNull(it - 1))))
                            }, enabled = writable)
                    }
                }
                item("channels") {
                    SectionHeading(SettingsCatalog.displayLabel(context, "通知渠道"))
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent(SettingsCatalog.displayLabel(context, "添加渠道规则"), SettingsCatalog.displayLabel(context, "渠道规则优先于应用默认设置"), enabled = writable,
                            onClick = { channelEditor = "" }, endActions = { Text("+", color = SettingsColors.primary) })
                        BasicComponent(SettingsCatalog.displayLabel(context, "刷新通知渠道"), data?.message ?: SettingsCatalog.displayLabel(context, "正在查询…"), onClick = { refresh++ })
                    }
                }
                items(rule.channels().entries.sortedBy { it.key }, key = { it.key }) { (id, mode) ->
                    val label = data?.channels?.firstOrNull { it.id == id }?.name
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent(label ?: id, if (label != null && label != id) "$id · ${SettingsCatalog.displayLabel(context, NotificationCloudRules.label(mode))}"
                            else SettingsCatalog.displayLabel(context, NotificationCloudRules.label(mode)), enabled = writable, onClick = { channelEditor = id })
                    }
                }
            }
        }
        TextButton(context.getString(R.string.save), { onSave(draft) }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
            enabled = writable && draft != initial)
    }
    channelEditor?.takeIf { selected >= 0 }?.let { id ->
        ChannelRuleDialog(pkg, id, rule.channels()[id], data?.channels.orEmpty(), writable, close = { channelEditor = null },
            save = { channel, mode ->
                val channels = LinkedHashMap(rule.channels())
                if (id.isNotEmpty()) channels.remove(id)
                channels[channel] = mode
                update(rule.copy(channels = channels))
                channelEditor = null
            }, remove = {
                update(rule.copy(channels = rule.channels() - id))
                channelEditor = null
            })
    }
}

private fun NotificationCloudRules.AppRule.copy(
    allowed: Boolean = allowed(), denied: Boolean = denied(), floating: NotificationCloudRules.Floating? = floating(),
    mode: NotificationCloudRules.Mode? = mode(), channels: Map<String, NotificationCloudRules.Mode> = channels(),
    capsule: NotificationCloudRules.CapsuleAppearance = capsule()
) = NotificationCloudRules.AppRule(allowed, denied, floating, mode, channels, capsule)

@Composable
private fun ChannelRuleDialog(pkg: String, id: String, current: NotificationCloudRules.Mode?, channels: List<Channel>,
                              writable: Boolean, close: () -> Unit, save: (String, NotificationCloudRules.Mode) -> Unit,
                              remove: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var field by remember(id) { mutableStateOf(id) }
    var mode by remember(id) { mutableIntStateOf(current?.ordinal ?: NotificationCloudRules.Mode.CAPSULE.ordinal) }
    var error by remember { mutableStateOf<String?>(null) }
    WindowDialog(true, if (id.isEmpty()) SettingsCatalog.displayLabel(context, "添加渠道规则") else SettingsCatalog.displayLabel(context, "编辑渠道规则"), close) {
        Column(Modifier.imePadding().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (channels.isNotEmpty()) SettingsChoice(SettingsCatalog.displayLabel(context, "选择渠道"), listOf(SettingsCatalog.displayLabel(context, "手动输入")) + channels.mapIndexed { index, channel ->
                channel.name ?: resources.getString(R.string.notification_app_unnamed_channel, index + 1)
            }, channels.indexOfFirst { it.id == field } + 1, { index ->
                if (index > 0) field = channels[index - 1].id
                error = null
            })
            TextField(field, { field = it; error = null }, SettingsCatalog.displayLabel(context, "渠道 ID"), Modifier.fillMaxWidth(), singleLine = true)
            SettingsChoice(SettingsCatalog.displayLabel(context, "渠道转换方式"), SettingsCatalog.displayLabels(context, conversion), mode, { mode = it })
            error?.let { Text(it, color = SettingsColors.error) }
            if (id.isNotEmpty()) TextButton(SettingsCatalog.displayLabel(context, "移除规则"), remove, Modifier.fillMaxWidth(), enabled = writable)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(resources.getString(R.string.cancel), close, Modifier.weight(1f))
                TextButton(resources.getString(R.string.settings_confirm), {
                    val text = field.trim()
                    error = when {
                        text.isEmpty() -> SettingsCatalog.displayLabel(context, "请选择或填写渠道 ID")
                        pkg.length + text.length > 590 -> SettingsCatalog.displayLabel(context, "渠道 ID 过长")
                        else -> null
                    }
                    if (error == null) save(text, NotificationCloudRules.Mode.entries[mode])
                }, Modifier.weight(1f), enabled = writable)
            }
        }
    }
}

@Composable
private fun channelMetadata(context: Context, pkg: String, serial: Int, refresh: Int, enabled: Boolean = true): State<ChannelData?> =
    produceState<ChannelData?>(null, context, pkg, serial, refresh, enabled) {
        value = null
        if (!enabled) return@produceState
        val args = Bundle().apply { putString("package", pkg); putInt("serial", serial) }
        for (attempt in 0..12) {
            val reply = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.call(NotificationMetadataProvider.URI,
                    if (attempt == 0) "request" else "read", null, args) }.getOrNull()
            } ?: break
            if (reply.getBoolean("ready")) {
                val ids = reply.getStringArray("ids").orEmpty()
                val labels = reply.getStringArray("labels").orEmpty()
                val source = reply.getString("source", "已查到通知渠道")
                val channels = ids.zip(labels) { id, text ->
                    Channel(id, text.takeIf { it.isNotBlank() && (source != "当前通知" || it != id) })
                }
                val names = reply.getStringArray("clone_labels").orEmpty()
                val instances = (reply.getIntArray("clone_serials") ?: IntArray(0)).toList().zip(names) { id, text -> Instance(id, text) }
                    .filter { it.serial >= 0 }
                value = ChannelData(channels, instances, if (channels.isEmpty()) SettingsCatalog.displayLabel(context, "暂无渠道，可让应用发送通知后刷新")
                    else SettingsCatalog.displayLabel(context, source))
                return@produceState
            }
            if (attempt < 12) delay(300)
        }
        value = ChannelData(emptyList(), emptyList(), SettingsCatalog.displayLabel(context, "未收到渠道列表，可以手动输入 ID"))
    }
