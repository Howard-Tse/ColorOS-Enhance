package dev.howard.colorosenhance.notifications

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.*
import dev.howard.colorosenhance.R
import dev.howard.colorosenhance.notifications.NotificationFolders.Folder
import dev.howard.colorosenhance.notifications.NotificationFolders.BUILTIN

@Composable
internal fun iconDescription(folder: Folder): String = when (val icon = folder.displayIcon()) {
    is FolderIcon.Symbol -> stringResource(icon.title)
    is FolderIcon.Picture -> stringResource(R.string.folder_icon_imported)
    null -> folder.glyph().ifBlank { stringResource(R.string.folder_icon_initial) }
}

@Composable
internal fun FolderIconPreview(folder: Folder, ink: Color = SettingsColors.onSurface) {
    val context = LocalContext.current
    val painter = remember(context, folder, ink) {
        FolderIconPainter(context, ink.toArgb()).apply { bind(context, folder) }
    }
    Canvas(Modifier.size(36.dp)) {
        painter.draw(drawContext.canvas.nativeCanvas, size.width, size.height, 22.dp.toPx(), false)
    }
}

@Composable
internal fun FolderIconPage(modifier: Modifier, pages: FolderPages, writable: Boolean, conflict: Boolean) {
    val context = LocalContext.current
    val folder = pages.iconDraft
    val enabled = writable && !pages.importing
    val picture = folder.icon() as? FolderIcon.Picture
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && enabled) pages.importIcon(context.contentResolver, uri)
    }
    fun choose(next: Folder) {
        pages.importFailed = false
        pages.iconDraft = next
    }
    FolderList(modifier) {
        if (!writable) item {
            FolderNote(stringResource(if (conflict) R.string.folder_conflict else R.string.folder_read_only), error = true)
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                val name = folder.displayName(context).ifBlank { stringResource(R.string.folder_new) }
                BasicComponent(name, iconDescription(folder).takeUnless { it == name },
                    startAction = { FolderIconPreview(folder) },
                    endActions = {
                        TextButton(stringResource(R.string.folder_icon_reset), {
                            choose(folder.updated(glyph = if (folder.builtin()) BUILTIN.glyph() else "", icon = null))
                        }, enabled = enabled)
                    })
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(stringResource(R.string.folder_icon_import), stringResource(R.string.folder_icon_formats),
                    enabled = enabled, endActions = {
                        if (pages.importing) SettingsProgress() else Text("›", color = SettingsColors.onSurfaceVariantSummary)
                    }, onClick = { picker.launch(arrayOf("image/png", "image/webp", "image/jpeg", "image/svg+xml")) })
                if (picture != null) SwitchPreference(picture.image().tint(), {
                    choose(folder.updated(icon = FolderIcon.Picture(picture.image().withTint(it))))
                }, stringResource(R.string.folder_icon_tint), summary = stringResource(R.string.folder_icon_tint_help),
                    enabled = enabled)
            }
        }
        if (pages.importFailed) item { FolderNote(stringResource(R.string.folder_icon_invalid), error = true) }
        item { SectionHeading(stringResource(R.string.folder_icon_library)) }
        item {
            Card(Modifier.fillMaxWidth()) {
                SymbolGrid(folder, enabled) { choose(folder.updated(icon = it)) }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                TextField(if (folder.displayIcon() == null) folder.glyph() else "", {
                    val text = it.trim().take(8).dropLastWhile(Char::isHighSurrogate)
                    choose(folder.updated(glyph = text, icon = null))
                }, stringResource(R.string.folder_icon_text), Modifier.fillMaxWidth(), singleLine = true, enabled = enabled)
            }
        }
    }
}

@Composable
private fun SymbolGrid(folder: Folder, enabled: Boolean, choose: (FolderIcon.Symbol) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(10.dp)) {
        val columns = (maxWidth / 70.dp).toInt().coerceIn(2, 7)
        Column(Modifier.selectableGroup()) {
            FolderIcon.Symbol.entries.chunked(columns).forEach { symbols ->
                Row(Modifier.fillMaxWidth()) {
                    symbols.forEach { symbol ->
                        val selected = folder.displayIcon() == symbol
                        val color = if (selected) SettingsColors.primary else SettingsColors.onSurface
                        Column(Modifier.weight(1f).padding(2.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (selected) color.copy(alpha = .12f) else Color.Transparent)
                            .selectable(selected, enabled = enabled, role = Role.RadioButton) { choose(symbol) }
                            .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            FolderIconPreview(folder.updated(icon = symbol), color)
                            Text(stringResource(symbol.title), color = color, fontSize = 12.sp)
                        }
                    }
                    repeat(columns - symbols.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
