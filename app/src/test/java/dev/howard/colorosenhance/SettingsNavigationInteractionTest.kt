package dev.howard.colorosenhance

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsNavigationInteractionTest {
    @Test fun toolbarGlyphsAreCenteredInTheirButtonsAndSlightlyInsideTheCardEdges() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            for (gutter in listOf(SettingsPageGutter, SettingsAppListGutter)) {
                Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
                    val activity = controller.get()
                    var option: LayoutCoordinates? = null
                    activity.setContent {
                        SettingsTheme(style, dark = false, systemAccent = false) {
                            CompositionLocalProvider(LocalSquircleEnabled provides false) {
                                Column {
                                    SettingsToolbar("设置", {}, contentGutter = gutter) {
                                        SettingsRestartMenu("navigation", true) {}
                                    }
                                    Box(Modifier.fillMaxWidth().padding(horizontal = gutter)
                                        .height(8.dp).background(Color.Red).onGloballyPositioned { option = it })
                                }
                            }
                        }
                    }
                    val root = activity.layoutFrame()
                    val semantics = checkNotNull(root.composeRoot()).semanticsOwner.rootSemanticsNode
                    val back = semantics.button("返回").boundsInWindow
                    val menu = semantics.button("重启选项").boundsInWindow
                    val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                    try {
                        root.draw(Canvas(bitmap))
                        val start = option!!.localToWindow(Offset.Zero).x
                        val end = start + option.size.width
                        val density = activity.resources.displayMetrics.density
                        val backInk = bitmap.inkWithin(back)
                        val menuInk = bitmap.inkWithin(menu)
                        for ((button, ink) in listOf(back to backInk, menu to menuInk)) {
                            assertTrue("$style button $button", abs(button.width - 48 * density) <= 1f)
                            assertTrue("$style button $button", abs(button.height - 48 * density) <= 1f)
                            assertTrue("$style glyph $ink vs button $button", abs(ink.center.x - button.center.x) <= 1.5f)
                            assertTrue("$style glyph $ink vs button $button", abs(ink.center.y - button.center.y) <= 1.5f)
                        }
                        val inset = (if (gutter == SettingsPageGutter) 3f else 6.5f) * density
                        assertTrue("$style back edge ${backInk.left - start}", abs(backInk.left - start - inset) <= 2f)
                        assertTrue("$style menu edge ${end - menuInk.right}", abs(end - menuInk.right - inset) <= 2f)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun View.composeRoot(): RootForTest? {
        if (this is RootForTest) return this
        return (this as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
        }
    }

    private fun SemanticsNode.button(label: String): SemanticsNode =
        generateSequence(listOf(this)) { nodes -> nodes.flatMap { it.children }.takeIf { it.isNotEmpty() } }
            .flatten().first { it.config.getOrNull(SemanticsActions.OnClick) != null &&
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true }

    private fun Bitmap.inkWithin(bounds: Rect): Rect {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in floor(bounds.top).toInt().coerceAtLeast(0) until ceil(bounds.bottom).toInt().coerceAtMost(height)) {
            for (x in floor(bounds.left).toInt().coerceAtLeast(0) until ceil(bounds.right).toInt().coerceAtMost(width)) {
                val pixel = getPixel(x, y)
                if (android.graphics.Color.alpha(pixel) > 180 && android.graphics.Color.red(pixel) < 100) {
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x)
                    bottom = maxOf(bottom, y)
                }
            }
        }
        assertTrue("No visible glyph in $bounds", right >= left && bottom >= top)
        return Rect(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
    }

    private fun ComponentActivity.layoutFrame(waitMillis: Long = 60): View {
        val looper = shadowOf(Looper.getMainLooper())
        val root = window.decorView
        repeat((waitMillis / 16 + 2).toInt()) {
            Snapshot.sendApplyNotifications()
            looper.idleFor(Duration.ofMillis(16))
            root.measure(View.MeasureSpec.makeMeasureSpec(430, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 430, 720)
        }
        return root
    }
}
