package dev.howard.colorosenhance

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.controlcenter.TileGlyph
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles
import org.robolectric.shadows.ShadowDialog
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TileSettingsLayoutTest {
    @get:Rule val teardown = ComposeTeardownRule()

    @Test fun layoutSheetSeparatesCopyFromResetsAndClosesWithoutWriting() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            var selected: FreeTileProfiles.Action? = null
            var cancelled = false
            showSettingsLayout(style, 320, 1.25f, {
                TileLayoutSheet(FreeTileProfiles.Action.values().toList(), { cancelled = true }) { selected = it }
            }) { nodes ->
                nodes()
                val sheet = checkNotNull(ShadowDialog.getLatestDialog()).window!!.decorView
                val content = sheet.settingsNodes(320)
                assertTrue(content.label("布局同步").boundsInRoot.top < content.label("重置布局").boundsInRoot.top)
                assertFalse(content.measuredText().any { it.isClipped() })
                content.click("取消")
                assertTrue(cancelled)
                assertNull(selected)
            }
        }
    }

    @Test fun narrowGlassCardKeepsBadgeAndFreeEditingHint() {
        val hint = "需先在「磁贴与媒体」中开启自由编辑磁贴。"
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            showSettingsLayout(style, 280, 1.4f, {
                GlassSwitch("控制中心", hint, null, false, false) {}
            }) { nodes ->
                val text = nodes().measuredText()
                assertEquals(1, text.count { it.layoutInput.text.text == "实验版" })
                assertTrue(text.any { it.layoutInput.text.text == hint })
                for (layout in text) assertFalse("$style ${layout.layoutInput.text}", layout.isClipped())
            }
        }
    }

    @Test fun pairedActionsStayOnOneLineOrStackTogether() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            for ((width, scale) in listOf(320 to 1f, 230 to 1.6f)) {
                var action = ""
                showSettingsLayout(style, width, scale, {
                    TilePresetActions(123, 9, true, { action = "apply" }, { action = "reset" })
                }) { nodes ->
                    val row = nodes()
                    val apply = row.singleLine("应用 iOS 27")
                    val reset = row.singleLine("全部还原")
                    if (width == 320) assertTrue(abs(apply.center.y - reset.center.y) <= 1f)
                    else assertTrue(apply.bottom < reset.top)
                    row.singleLine("可应用 123 项")
                    row.singleLine("已修改 9 项")
                    row.click("应用 iOS 27")
                    assertEquals("apply", action)
                    row.click("全部还原")
                    assertEquals("reset", action)
                }
            }
        }
    }

    @Test fun longConfirmationScrollsIndependentlyOfItsActions() {
        val names = List(60) { "第三方应用的磁贴 $it" }
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            showSettingsLayout(style, 280, 1.3f, { TileConfirmation(true, names, 3, true, {}, {}) }) { nodes ->
                val content = nodes()
                val scroll = content.first { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
                assertTrue(scroll.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f)
                val cancel = content.singleLine("取消")
                assertTrue(cancel.top > scroll.boundsInRoot.bottom)
                assertTrue(abs(content.singleLine("应用").center.y - cancel.center.y) <= 1f)
            }
        }
    }

    @Test fun pickerShowsSelectionEmptySearchAndWorkingActions() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            var choice = ""
            showSettingsLayout(style, 280, 1f, {
                TileGlyphPicker("bt", true, "Bluetooth", true, { choice = "cancel" }) {
                    choice = it?.name ?: "inherit"
                }
            }) { nodes ->
                val picker = nodes()
                assertTrue(picker.any { it.config.getOrNull(SemanticsProperties.Selected) == true })
                picker.click("蓝牙")
                assertEquals(TileGlyph.Bluetooth.name, choice)
                val field = picker.first { it.config.getOrNull(SemanticsActions.SetText) != null }
                field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("no_such_tile"))
                val empty = nodes()
                assertNotNull(empty.label("没有匹配的图标"))
                empty.singleLine("沿用未激活")
                empty.click("沿用未激活")
                assertEquals("inherit", choice)
                empty.click("取消")
                assertEquals("cancel", choice)
            }
        }
    }

    @Test fun shortPickerLeavesRoomToScrollAndColorActionsStayTogether() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            showSettingsLayout(style, 232, 1.5f, {
                Column(Modifier.height(158.dp)) {
                    TileGlyphPicker("wifi", false, "WiFi", true, {}, {})
                }
                AdaptiveButtonRow(firstWeight = 1.5f, gap = 8.dp) {
                    TextButton("跟随系统", {})
                    TextButton("取消", {})
                    TextButton("保存", {})
                }
            }) { nodes ->
                val content = nodes()
                assertTrue(content.any { node ->
                    val scroll = node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                    scroll != null && node.boundsInRoot.height == 158f && scroll.maxValue() > 0f
                })
                val colors = content.filter { it.boundsInRoot.top >= 158f }
                val follow = colors.singleLine("跟随系统")
                val cancel = colors.singleLine("取消")
                val save = colors.singleLine("保存")
                assertTrue(follow.bottom < cancel.top && cancel.bottom < save.top)
            }
        }
    }

    private fun List<SemanticsNode>.label(name: String) = first {
        it.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == name
    }

    private fun List<SemanticsNode>.singleLine(name: String) = label(name).let { node ->
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results))
        assertEquals(name, 1, results.single().lineCount)
        val text = results.single()
        assertEquals(name, name.length, text.getLineEnd(0, visibleEnd = true))
        assertFalse(name, text.isLineEllipsized(0))
        assertTrue(name, text.getLineRight(0) <= text.size.width + 1f)
        node.boundsInRoot.also { assertTrue(it.width > 0f && it.height > 0f) }
    }

    private fun List<SemanticsNode>.click(name: String) {
        val button = generateSequence(label(name)) { it.parent }.first {
            it.config.getOrNull(SemanticsActions.OnClick) != null
        }
        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
    }
}
