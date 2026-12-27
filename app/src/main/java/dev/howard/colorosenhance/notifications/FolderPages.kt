package dev.howard.colorosenhance.notifications

import dev.howard.colorosenhance.R
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.ContentResolver
import android.net.Uri
import dev.howard.colorosenhance.icons.IconImport
import kotlinx.coroutines.*
import dev.howard.colorosenhance.notifications.NotificationFolders.*
import java.util.UUID

internal enum class FolderPage { HOME, SIDEBAR, PREVIEW, EDIT, PICKER, ICON }
internal enum class FolderConfirmation { DISCARD, DELETE }
internal const val KEEP = ""

internal fun Folder.updated(name: String = name(), glyph: String = glyph(), enabled: Boolean = enabled(),
                            summary: Summary = summary(), rule: Rule = rule(), includeNonClearable: Boolean = includeNonClearable(),
                            icon: FolderIcon? = icon(), showWhenEmpty: Boolean = showWhenEmpty()) =
    Folder(id(), name, glyph, enabled, summary, rule, includeNonClearable, icon, showWhenEmpty)

internal fun Rule.updated(op: Op = op(), negative: Boolean = negative(),
                          values: List<String> = values(), children: List<Rule> = children()) =
    Rule(field(), op, negative, values, children)

internal fun Rule.replace(path: List<Int>, next: Rule): Rule {
    if (path.isEmpty()) return next
    val index = path.first()
    return updated(children = children().toMutableList().apply {
        this[index] = this[index].replace(path.drop(1), next)
    })
}

internal fun Rule.problem(): Int? = when {
    group() && children().isEmpty() -> R.string.rule_missing
    group() -> children().firstNotNullOfOrNull { it.problem() }
    flag() || op() == Op.PRESENT -> null
    values().isEmpty() -> R.string.rule_empty
    values().any { it.length > 256 } -> R.string.rule_limit
    field() == Field.DAY && values().any { it.length != 1 || it.first() !in '1'..'7' } -> R.string.rule_day
    field() == Field.TIME && values().any { !timeRange.matches(it) } -> R.string.rule_time
    else -> null
}
private val timeRange = Regex("([01][0-9]|2[0-3]):[0-5][0-9]-([01][0-9]|2[0-3]):[0-5][0-9]")

internal class FolderSelection(val path: List<Int>, val rule: Rule) {
    val initial = rule.values().toSet()
    var choices by mutableStateOf(initial)
    var query by mutableStateOf("")
    var source by mutableStateOf<String?>(null)
    fun toggle(id: String, on: Boolean) { choices = if (on) choices + id else choices - id }
}

/** Retains drafts over rotation. Only the explicit commit writes the shared configuration. */
internal class FolderPages : ViewModel() {
    var page by mutableStateOf(FolderPage.HOME)
    var confirmation by mutableStateOf<FolderConfirmation?>(null)
    var original by mutableStateOf(BUILTIN)
        private set
    var draft by mutableStateOf(BUILTIN)
    var iconDraft by mutableStateOf(BUILTIN)
    var importFailed by mutableStateOf(false)
    private var importJob by mutableStateOf<Job?>(null)
    val importing get() = importJob != null
    var revision by mutableLongStateOf(0)
        private set
    var selection by mutableStateOf<FolderSelection?>(null)
        private set
    val dirty get() = draft != original
    val keep get() = draft.id() == KEEP

    fun edit(folder: Folder, expected: Long) {
        importJob?.cancel()
        importJob = null
        original = folder
        draft = folder
        revision = expected
        confirmation = null
        selection = null
        page = FolderPage.EDIT
    }

    fun create(expected: Long, copy: Folder? = null, copyName: String = copy?.name().orEmpty()) {
        val name = copyName.take(40)
        edit(Folder(UUID.randomUUID().toString(), name, copy?.glyph().orEmpty(), copy == null,
            copy?.summary() ?: Summary.ICONS, copy?.rule() ?: NONE, copy?.includeNonClearable() ?: false,
            copy?.icon(), copy?.showWhenEmpty() ?: false), expected)
    }

    fun pickIcon() {
        iconDraft = draft
        importFailed = false
        page = FolderPage.ICON
    }

    fun importIcon(resolver: ContentResolver, uri: Uri) {
        if (page != FolderPage.ICON || importing) return
        importFailed = false
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val image = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use { IconImport.thumbnail(it, FolderIcon.Picture.MAX_CHARS) }
                        ?: error("Missing image")
                }
                iconDraft = iconDraft.updated(icon = FolderIcon.Picture(image))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                importFailed = true
            } finally {
                if (importJob == coroutineContext.job) importJob = null
            }
        }
        importJob = job
        job.start()
    }

    fun acceptIcon() {
        if (page != FolderPage.ICON || importing) return
        draft = draft.updated(glyph = iconDraft.glyph(), icon = iconDraft.icon())
        page = FolderPage.EDIT
    }

    fun pick(path: List<Int>, rule: Rule) {
        selection = FolderSelection(path, rule)
        page = FolderPage.PICKER
    }

    fun acceptSelection() {
        val picker = selection ?: return
        val chosen = picker.rule.updated(values = picker.choices.toList())
        draft = draft.updated(rule = draft.rule().replace(picker.path, chosen))
        page = FolderPage.EDIT
    }

    fun back(exit: () -> Unit) {
        if (confirmation != null) { confirmation = null; return }
        when (page) {
            FolderPage.HOME -> exit()
            FolderPage.ICON -> {
                importJob?.cancel()
                importJob = null
                iconDraft = draft
                page = FolderPage.EDIT
            }
            FolderPage.PICKER -> {
                val picker = selection
                if (picker?.source != null) picker.source = null else page = FolderPage.EDIT
            }
            FolderPage.EDIT -> if (dirty) confirmation = FolderConfirmation.DISCARD else page = FolderPage.HOME
            else -> page = FolderPage.HOME
        }
    }

    fun problem(): Int? = when {
        keep && draft.rule() == NONE -> null
        !keep && draft.name().isBlank() -> R.string.rule_name
        draft.builtin() -> null
        else -> draft.rule().problem()
    }

    fun merged(config: NotificationFolders): NotificationFolders {
        if (keep) return NotificationFolders(config.rail(), config.folders(), draft.rule(), config.sidebar())
        val value = draft.updated(name = draft.name().trim())
        val list = config.folders().toMutableList()
        val index = list.indexOfFirst { it.id() == value.id() }
        if (index < 0) list.add(value) else list[index] = value
        return NotificationFolders(config.rail(), list, config.keep(), config.sidebar())
    }
}
