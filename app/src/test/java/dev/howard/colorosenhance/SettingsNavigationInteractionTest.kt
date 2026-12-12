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
import androidx.compose.runtime.mutableStateOf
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
import com.howard.batterypercentweight.TypographySettings
import dev.howard.colorosenhance.icons.IconImport
import dev.howard.colorosenhance.icons.IconPreviewRenderer
import dev.howard.colorosenhance.icons.IconStyles
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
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
    @get:Rule val composeTeardown = ComposeTeardownRule()

    @Test fun iconListShowsImportedCountAndOpensGridWithEnhancementOff() {
        val png = ByteArrayOutputStream()
        Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.MAGENTA)
            compress(Bitmap.CompressFormat.PNG, 100, png)
            recycle()
        }
        val image = IconImport.read(png.toByteArray().inputStream(), false)
        val styles = IconStyles.STOCK.withImage("wifi", "warning", image)
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
                val activity = controller.get()
                val renderer = IconPreviewRenderer(activity, TypographySettings.defaults())
                val slot = mutableStateOf("")
                val selection = mutableStateOf("warning")
                activity.setContent {
                    SettingsTheme(style, dark = style == SettingsPresentation.MIUIX, systemAccent = false) {
                        CompositionLocalProvider(LocalSquircleEnabled provides false) {
                            if (slot.value.isEmpty()) IconStyleList(Modifier, listOf("wifi"), renderer, styles,
                                shadeSlots = listOf("clock", "wifi"), shadeOnly = emptySet(), startInShade = false,
                                toggleShade = { _, _ -> error("Unexpected rule change") },
                                searching = false, enabled = true, active = false, toggle = { error("Unexpected toggle") },
                                preset = { error("Unexpected preset") }, open = { slot.value = it })
                            else IconStateGrid(renderer, styles, slot.value, IconStyles.states(slot.value), selection.value) {
                                selection.value = it
                            }
                        }
                    }
                }
                fun root() = checkNotNull(activity.layoutFrame().composeRoot()).semanticsOwner.rootSemanticsNode
                val row = root().children.flatMap { it.clickableNodes() }.first {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { label -> label.text == "自定义 · 1/5" } == true
                }
                assertTrue(row.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals("wifi", slot.value)
                val grid = root()
                assertTrue(grid.button("已连接，互联网不可用").config[SemanticsProperties.Selected])
                assertTrue(grid.button("2 格").config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals("2", selection.value)
                assertTrue(root().button("2 格").config[SemanticsProperties.Selected])
                assertEquals(image, styles.image("wifi", "warning"))
            }
        }
    }

    @Test fun mergedIconRulesUseRealSlotsAndLeaveArtworkAlone() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
                val activity = controller.get()
                val renderer = IconPreviewRenderer(activity, TypographySettings.defaults())
                val selected = mutableStateOf(setOf("clock"))
                val active = mutableStateOf(true)
                activity.setContent {
                    SettingsTheme(style, dark = false, systemAccent = false) {
                        CompositionLocalProvider(LocalSquircleEnabled provides false) {
                            IconStyleList(Modifier, listOf("network","battery"), renderer, IconStyles.STOCK,
                                searching = false, enabled = true, active = active.value, shadeSlots = listOf("clock","battery"),
                                shadeOnly = selected.value, startInShade = true, toggleShade = { slot, on ->
                                    selected.value = if (on) selected.value + slot else selected.value - slot
                                }, toggle = { active.value = it }, preset = { error("Unexpected preset") },
                                open = { error("Unexpected navigation") })
                        }
                    }
                }
                fun nodes(): Sequence<SemanticsNode> {
                    val root = checkNotNull(activity.layoutFrame().composeRoot()).semanticsOwner.rootSemanticsNode
                    return generateSequence(listOf(root)) { layer -> layer.flatMap { it.children }.takeIf { it.isNotEmpty() } }.flatten()
                }
                fun rule(slot: String) = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "shade_only.$slot" }
                assertTrue(nodes().none { it.config.getOrNull(SemanticsProperties.TestTag) == "shade_only.network" })
                assertTrue(rule("battery").config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(setOf("clock","battery"), selected.value)
                assertTrue(rule("clock").config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(setOf("battery"), selected.value)
                active.value = false
                val disabled = rule("battery").config
                assertTrue(disabled.getOrNull(SemanticsActions.OnClick) == null || disabled.contains(SemanticsProperties.Disabled))
                assertEquals(setOf("battery"), selected.value)
            }
        }
    }

    private fun SemanticsNode.clickableNodes(): List<SemanticsNode> =
        listOfNotNull(takeIf { it.config.getOrNull(SemanticsActions.OnClick) != null }) +
            children.flatMap { it.clickableNodes() }

    @Test fun selectingALateDualSignalTileKeepsItInTheCollapsedGrid() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val renderer = IconPreviewRenderer(activity, TypographySettings.defaults())
            val slot = "stacked_mobile"
            val selected = mutableStateOf("4-3")
            var collapsed = 0
            activity.setContent {
                SettingsTheme(SettingsPresentation.MATERIAL, dark = false, systemAccent = false) {
                    IconStateGrid(renderer, IconStyles.STOCK, slot, IconStyles.states(slot), selected.value,
                        onCollapse = { collapsed++ }) { selected.value = it }
                }
            }
            fun root() = checkNotNull(activity.layoutFrame().composeRoot()).semanticsOwner.rootSemanticsNode
            val expand = root().clickableNodes().first {
                it.config.getOrNull(SemanticsProperties.Text)?.any { label -> label.text.contains("36") } == true
            }
            assertTrue(expand.config[SemanticsActions.OnClick].action!!.invoke())
            val title = stateTitle(slot, "sos-0")
            assertTrue(root().button(title).config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals("sos-0", selected.value)
            assertEquals(1, collapsed)
            assertTrue(root().button(title).config[SemanticsProperties.Selected])
        }
    }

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
