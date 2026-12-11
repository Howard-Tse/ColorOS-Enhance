package dev.howard.colorosenhance

import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SettingsApplication(val pkg: String, val name: String, val enabled: Boolean = true)

@Composable
internal fun installedSettingsApplications(): State<List<SettingsApplication>?> {
    val context = LocalContext.current.applicationContext
    return produceState<List<SettingsApplication>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val manager = context.packageManager
                val collator = Collator.getInstance()
                manager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0)).map {
                    SettingsApplication(it.packageName, it.loadLabel(manager).toString().ifBlank { it.packageName }, it.enabled)
                }.sortedWith { a, b -> collator.compare(a.name, b.name).takeIf { it != 0 } ?: a.pkg.compareTo(b.pkg) }
            }.getOrDefault(emptyList())
        }
    }
}

@Composable
internal fun SettingsApplicationIcon(pkg: String) {
    val context = LocalContext.current.applicationContext
    val icon by produceState<ImageBitmap?>(null, context, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(88, 88).asImageBitmap() }.getOrNull()
        }
    }
    val bitmap = icon
    if (bitmap == null) SettingsIcon("features", null, Modifier.size(36.dp))
    else Image(bitmap, contentDescription = null, Modifier.size(36.dp))
}
