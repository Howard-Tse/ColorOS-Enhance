package dev.howard.colorosenhance

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import java.time.Duration
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled

internal fun showSettingsLayout(style: String, width: Int, scale: Float, content: @Composable () -> Unit,
                 check: (() -> List<SemanticsNode>) -> Unit) {
    Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
        val activity = controller.get()
        activity.setContent {
            SettingsTheme(style, dark = true, systemAccent = false) {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale), LocalSquircleEnabled provides false) {
                    Column { content() }
                }
            }
        }
        check { activity.window.decorView.settingsNodes(width) }
    }
}

internal fun View.settingsNodes(width: Int): List<SemanticsNode> {
    repeat(5) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        layout(0, 0, width, 720)
    }
    val root = checkNotNull(composeRoot()).semanticsOwner.unmergedRootSemanticsNode
    return generateSequence(listOf(root)) { parents ->
        parents.flatMap { it.children }.takeIf { it.isNotEmpty() }
    }.flatten().toList()
}

internal fun List<SemanticsNode>.measuredText() = flatMap { node ->
    val result = mutableListOf<TextLayoutResult>()
    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(result)
    result
}

internal fun TextLayoutResult.isClipped(): Boolean {
    val last = lineCount - 1
    if (last < 0 || getLineEnd(last) != layoutInput.text.length || didOverflowHeight) return true
    // Centered text can be offset within the paragraph. Compare the ink width, independent of its origin.
    return (0..last).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1f }
}

private fun View.composeRoot(): RootForTest? {
    if (this is RootForTest) return this
    val group = this as? ViewGroup ?: return null
    return (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
}
