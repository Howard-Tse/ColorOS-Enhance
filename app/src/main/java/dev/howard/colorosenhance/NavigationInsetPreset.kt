package dev.howard.colorosenhance

import android.app.Application
import android.content.res.AssetManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.howard.colorosenhance.navigation.NavigationFollowModule
import dev.howard.colorosenhance.navigation.NavigationInsetRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

internal object NavigationInsetPreset {
    const val ASSET = "navigation-inset-presets.json"
    data class Conflict(val pkg: String, val rule: String, val local: String, val incoming: String)
    data class Merge(val rules: NavigationInsetRules, val conflicts: List<Conflict>)

    fun read(assets: AssetManager): NavigationInsetRules = assets.open(ASSET).use { decode(SettingsBackup.read(it)) }

    fun decode(text: String): NavigationInsetRules {
        val reader = JSONTokener(text.removePrefix("\uFEFF"))
        val root = reader.nextValue()
        require(root is JSONObject && reader.nextClean() == '\u0000') { "作者配置格式无效。" }
        val rules = NavigationInsetRules.parse(root.toString())
            ?: throw IllegalArgumentException("作者配置中的留白规则无效。")
        require(rules.apps().isNotEmpty()) { "作者配置中没有可导入的应用规则。" }
        return rules
    }

    fun merge(current: NavigationInsetRules, incoming: NavigationInsetRules, overwrite: Boolean,
              compareAppDefaults: Boolean = false): Merge {
        val conflicts = mutableListOf<Conflict>()
        val profiles = LinkedHashMap(current.apps())
        for ((pkg, provided) in incoming.apps()) {
            val saved = profiles[pkg]
            if (saved == null) {
                profiles[pkg] = provided
                continue
            }
            fun <T : Any> choose(rule: String, local: T?, added: T?, display: (T) -> String): T? {
                if (added == null || added == local) return local
                if (local == null) return added
                conflicts += Conflict(pkg, rule, display(local), display(added))
                return if (overwrite) added else local
            }
            val inherit = NavigationInsetRules.INHERIT
            val dp = choose("应用默认留白",
                saved.dp().takeIf { compareAppDefaults || it != inherit },
                provided.dp().takeIf { compareAppDefaults || it != inherit },
                { if (it == inherit) "跟随全局" else presetInsetLabel(it) }) ?: inherit
            val defaultFill = if (compareAppDefaults) {
                choose("应用默认强制取色补底", saved.defaultFooterFill(), provided.defaultFooterFill(),
                    { if (it) "开启" else "关闭" }) == true
            } else saved.defaultFooterFill() || provided.defaultFooterFill()
            val activities = LinkedHashMap(saved.activities())
            val fills = LinkedHashMap(saved.footerOverrides())
            for (name in provided.activityNames()) {
                choose("$name · 留白", activities[name], provided.activities()[name], ::presetInsetLabel)?.let {
                    activities[name] = it
                }
                choose("$name · 补底取色", fills[name], provided.footerOverrides()[name], { if (it) "开启" else "关闭" })?.let {
                    fills[name] = it
                }
            }
            val markers = mergeMarkers(pkg, saved.rules(), provided.rules(), overwrite, conflicts)
            profiles[pkg] = NavigationInsetRules.Profile(dp, markers, activities,
                defaultFill, fills)
        }
        return Merge(NavigationInsetRules(profiles), conflicts)
    }

    private fun mergeMarkers(pkg: String, saved: List<NavigationInsetRules.Rule>, provided: List<NavigationInsetRules.Rule>,
                             overwrite: Boolean, conflicts: MutableList<Conflict>): List<NavigationInsetRules.Rule> {
        val local = saved.associateBy { it.id() }
        val incoming = provided.associateBy { it.id() }
        val localOrder = local.keys.filter { it in incoming }
        val incomingOrder = incoming.keys.filter { it in local }
        val reorder = localOrder != incomingOrder
        if (reorder) {
            fun describe(order: List<String>) = order.joinToString(" → ", transform = NavigationInsetRules::markerLabel)
            conflicts += Conflict(pkg, "控件优先级", describe(localOrder), describe(incomingOrder))
        }
        val replacementOrder = incomingOrder.iterator()
        val merged = saved.map { savedRule ->
            val id = savedRule.id()
            val placed = if (overwrite && reorder && id in incoming) local.getValue(replacementOrder.next()) else savedRule
            val supplied = incoming[placed.id()] ?: return@map placed
            if (placed.dp() == supplied.dp()) return@map placed
            conflicts += Conflict(pkg, "控件 · ${NavigationInsetRules.markerLabel(placed.id())}",
                presetInsetLabel(placed.dp()), presetInsetLabel(supplied.dp()))
            if (overwrite) supplied else placed
        }
        return merged + provided.filter { it.id() !in local }
    }

    private fun presetInsetLabel(dp: Int) = if (dp == NavigationInsetRules.SYSTEM) "保持原厂" else "$dp dp"
}

internal class NavigationInsetPresetModel(application: Application) : AndroidViewModel(application) {
    data class Preview(val original: NavigationInsetRules, val incoming: NavigationInsetRules,
                       val merge: NavigationInsetPreset.Merge)
    data class State(val working: Boolean = false, val message: String? = null, val preview: Preview? = null)

    private val app = application as EnhanceApplication
    private val stateValue = MutableStateFlow(State())
    val state = stateValue.asStateFlow()

    fun load() = run("无法读取作者的留白配置。") {
        State(preview = preview(readRules(), NavigationInsetPreset.read(app.assets)))
    }

    fun apply(overwrite: Boolean) {
        val selected = stateValue.value.preview ?: return
        run("无法保存规则，请检查 LSPosed 配置服务。", selected) {
            val state = writableSettings()
            val current = readRules(state)
            if (current != selected.original) return@run reviewAgain(current, selected.incoming)
            val merged = if (overwrite) NavigationInsetPreset.merge(current, selected.incoming, true) else selected.merge
            if (merged.rules == current) return@run State(message = "没有需要更新的留白规则。")
            val encoded = merged.rules.encode()
            require(NavigationInsetRules.parse(encoded) != null) { "合并后超出规则数量或文件大小限制。" }
            val result = app.settings().write(NavigationFollowModule.GROUP, NavigationInsetRules.KEY, encoded, state.revision())
            when (result.status()) {
                "ok" -> State(message = "留白规则已导入。")
                "conflict" -> reviewAgain(readRules(), selected.incoming)
                else -> State(message = "无法确认规则已保存，请检查配置服务后重试。", preview = selected)
            }
        }
    }

    fun dismiss() {
        if (!stateValue.value.working) stateValue.value = State()
    }

    private fun writableSettings(): SettingsCoordinator.State {
        val state = app.settings().read(NavigationFollowModule.GROUP)
        require(state?.writable() == true) { "无法读取当前规则，请检查 LSPosed 配置服务。" }
        return state
    }

    private fun readRules(state: SettingsCoordinator.State = writableSettings()): NavigationInsetRules {
        val encoded = state.values()[NavigationInsetRules.KEY] ?: return NavigationInsetRules.from(null)
        return (encoded as? String)?.let(NavigationInsetRules::parse)
            ?: throw IllegalArgumentException("当前留白规则无法读取，请先检查配置。")
    }

    private fun preview(current: NavigationInsetRules, incoming: NavigationInsetRules) =
        Preview(current, incoming, NavigationInsetPreset.merge(current, incoming, false))

    private fun reviewAgain(current: NavigationInsetRules, incoming: NavigationInsetRules) =
        State(message = "当前规则已变化，请重新确认。", preview = preview(current, incoming))

    private fun run(failure: String, preview: Preview? = null, work: () -> State) {
        if (stateValue.value.working) return
        stateValue.value = State(working = true, preview = preview)
        viewModelScope.launch {
            stateValue.value = withContext(Dispatchers.IO) {
                try { work() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (invalid: IllegalArgumentException) { State(message = invalid.message ?: failure, preview = preview) }
                catch (_: Exception) { State(message = failure, preview = preview) }
            }
        }
    }
}

@Composable
internal fun InsetPresetPreview(model: NavigationInsetPresetModel, state: NavigationInsetPresetModel.State,
                                apps: List<SettingsApplication>) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val preview = state.preview ?: return
    val conflicts = preview.merge.conflicts
    WindowDialog(true, SettingsCatalog.displayLabel(context, if (conflicts.isEmpty()) "导入留白规则" else "应用留白规则冲突"), model::dismiss,
        if (conflicts.isEmpty()) {
            val count = preview.incoming.apps().size
            resources.getQuantityString(R.plurals.inset_format_import_apps, count, count)
        } else resources.getQuantityString(R.plurals.inset_format_conflicts, conflicts.size, conflicts.size)) {
        state.message?.let { BasicComponent(SettingsCatalog.displayLabel(context, it)) }
        if (conflicts.isNotEmpty()) {
            val labels = remember(apps) { apps.associate { it.pkg to it.name } }
            val listHeight = (LocalConfiguration.current.screenHeightDp * .44f).dp.coerceAtMost(340.dp)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = listHeight)) {
                items(conflicts) { conflict ->
                    val name = labels[conflict.pkg] ?: conflict.pkg
                    val rule = when {
                        conflict.rule.endsWith(" · 留白") -> resources.getString(R.string.inset_format_activity_spacing,
                            conflict.rule.removeSuffix(" · 留白"))
                        conflict.rule.endsWith(" · 补底取色") -> resources.getString(R.string.inset_format_activity_fill,
                            conflict.rule.removeSuffix(" · 补底取色"))
                        conflict.rule.startsWith("控件 · ") -> resources.getString(R.string.inset_format_control_label,
                            conflict.rule.removePrefix("控件 · "))
                        else -> SettingsCatalog.displayLabel(context, conflict.rule)
                    }
                    BasicComponent("$name · $rule", resources.getString(R.string.inset_format_conflict_values,
                        SettingsCatalog.displayLabel(context, conflict.local), SettingsCatalog.displayLabel(context, conflict.incoming)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(resources.getString(R.string.cancel), model::dismiss, Modifier.weight(1f), enabled = !state.working)
            if (conflicts.isNotEmpty())
                TextButton(SettingsCatalog.displayLabel(context, "跳过"), { model.apply(false) }, Modifier.weight(1f), enabled = !state.working)
            TextButton(SettingsCatalog.displayLabel(context, if (conflicts.isEmpty()) "导入" else "覆盖"), { model.apply(true) },
                Modifier.weight(1f), enabled = !state.working)
        }
    }
}
