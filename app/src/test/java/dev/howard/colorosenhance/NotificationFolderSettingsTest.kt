package dev.howard.colorosenhance

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import dev.howard.colorosenhance.notifications.*
import dev.howard.colorosenhance.notifications.NotificationFolders.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class, qualifiers = "zh-rCN-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationFolderSettingsTest {
    @get:org.junit.Rule val teardown = ComposeTeardownRule()

    private val appRule = Rule(Field.APP, Op.EQUALS, false, listOf("example.app"), emptyList())
    private val nested = Rule(Field.ANY, Op.EQUALS, false, emptyList(), listOf(appRule, appRule))
    private val folder = Folder("work", "工作", "工", true, Summary.COUNT, nested)
    private val config = NotificationFolders(true, listOf(BUILTIN, folder), NONE, Sidebar.DEFAULT)

    @Test fun backNavigatesToTheApplicationListThenRestoresTheUnmodifiedDraft() {
        val pages = FolderPages()
        pages.edit(folder, 12)
        pages.pick(listOf(1), appRule)
        val selection = pages.selection!!
        selection.source = "example.app"
        selection.toggle("example.new", true)
        pages.back { fail() }
        assertNull(selection.source)
        assertEquals(FolderPage.PICKER, pages.page)
        pages.back { fail() }
        assertEquals(FolderPage.EDIT, pages.page)
        assertFalse(pages.dirty)
        assertEquals(folder, pages.draft)
    }

    @Test fun acceptingNestedChoicesChangesOneBranchAndRetainsAllOtherConfiguration() {
        val pages = FolderPages()
        pages.edit(folder, 12)
        pages.pick(listOf(1), appRule)
        pages.selection!!.toggle("example.new", true)
        pages.acceptSelection()
        assertEquals(FolderPage.EDIT, pages.page)
        assertTrue(pages.dirty)
        assertEquals(12L, pages.revision)
        val result = pages.merged(config)
        assertEquals(appRule, result.get("work").rule().children()[0])
        assertEquals(listOf("example.app", "example.new"), result.get("work").rule().children()[1].values())
        assertEquals(result, NotificationFolders.parse(result.encode()))
        pages.back { fail() }
        assertEquals(FolderConfirmation.DISCARD, pages.confirmation)
        pages.back { fail() }
        assertEquals(FolderPage.EDIT, pages.page)
        assertTrue(pages.dirty)
    }

    @Test fun copyAndKeepUseIndependentDraftsAndRejectMalformedValues() {
        val pages = FolderPages()
        pages.create(7, folder)
        assertFalse(pages.draft.enabled())
        assertNotEquals(folder.id(), pages.draft.id())
        assertEquals(folder.rule(), pages.draft.rule())
        assertEquals(3, pages.merged(config).folders().size)
        pages.edit(Folder(KEEP, "排除", "", true, Summary.COUNT, NONE), 7)
        assertNull(pages.problem())
        assertEquals(config, pages.merged(config))
        pages.draft = pages.draft.updated(rule = Rule(Field.TIME, Op.EQUALS, false, listOf("25:61-07:00"), emptyList()))
        assertNotNull(pages.problem())
        pages.draft = pages.draft.updated(rule = appRule)
        assertEquals(appRule, pages.merged(config).keep())
        assertEquals(config.folders(), pages.merged(config).folders())
    }

    @Test fun iconChoicesAreDraftsAndSurviveCopiesAndRuleChanges() {
        val pages = FolderPages()
        pages.edit(folder, 1)
        pages.pickIcon()
        pages.iconDraft = folder.updated(icon = FolderIcon.Symbol.MAIL)
        pages.back { fail() }
        assertFalse(pages.dirty)
        pages.pickIcon()
        pages.iconDraft = folder.updated(icon = FolderIcon.Symbol.MUSIC)
        pages.acceptIcon()
        assertTrue(pages.dirty)
        pages.draft = pages.draft.updated(name = "收件箱", enabled = false, rule = appRule, showWhenEmpty = true)
        assertEquals(FolderIcon.Symbol.MUSIC, pages.merged(config).get("work").icon())
        pages.create(1, pages.draft)
        assertEquals(FolderIcon.Symbol.MUSIC, pages.draft.icon())
        assertTrue(pages.draft.showWhenEmpty())
        pages.edit(BUILTIN, 1)
        pages.draft = pages.draft.updated(name = "  动态提醒  ", showWhenEmpty = true)
        pages.pickIcon()
        pages.iconDraft = BUILTIN.updated(icon = FolderIcon.Symbol.SHIELD)
        pages.acceptIcon()
        val cloud = pages.merged(config).get(CLOUD)
        assertEquals(FolderIcon.Symbol.SHIELD, cloud.displayIcon())
        assertEquals("动态提醒", cloud.name())
        assertTrue(cloud.builtin() && cloud.showWhenEmpty())
        pages.draft = pages.draft.updated(name = " ")
        assertEquals(R.string.rule_name, pages.problem())
    }

    @Test fun bothThemesSupportNavigationAndSaveWithoutAStackOfDialogs() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
                val activity = controller.get()
                val pages = FolderPages()
                val state = mutableStateOf(SettingsCoordinator.State(5L, mapOf(KEY to config.encode()), true))
                var saved: NotificationFolders? = null
                activity.setContent {
                    SettingsTheme(style, dark = false, systemAccent = false) {
                        CompositionLocalProvider(LocalSquircleEnabled provides false) {
                            FolderSettings(state.value, pages, { fail() }, {}) { data, expected ->
                                assertEquals(5L, expected)
                                saved = data
                                true
                            }
                        }
                    }
                }
                fun click(title: String) {
                    val nodes = activity.nodes()
                    // Material switches put the toggle action on the enclosing row.
                    val node = nodes.asSequence().filter { it.hasText(title) }
                        .flatMap { sequenceOf(it, it.parent).filterNotNull() }
                        .firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null }
                    assertNotNull("$style missing $title " + nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }, node)
                    assertTrue(node!!.config[SemanticsActions.OnClick].action!!.invoke())
                }
                click("侧栏设置")
                assertEquals(FolderPage.SIDEBAR, pages.page)
                assertTrue(activity.nodes().any { it.hasText("侧栏样式") })
                assertTrue(activity.nodes().any { it.hasText("防止误触返回") })
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(FolderPage.HOME, pages.page)
                click("新建收纳夹")
                assertEquals(FolderPage.EDIT, pages.page)
                assertTrue(activity.nodes().any { it.hasText("保存") })
                assertFalse(pages.draft.showWhenEmpty())
                click("始终显示在侧栏")
                assertTrue(pages.draft.showWhenEmpty())
                pages.draft = pages.draft.updated(name = "日程", rule = appRule)
                click("侧栏图标")
                assertEquals(FolderPage.ICON, pages.page)
                click("邮件")
                assertNull(pages.draft.icon())
                click("确定")
                assertEquals(FolderIcon.Symbol.MAIL, pages.draft.icon())
                assertNull(saved)
                click("选择应用")
                assertEquals(FolderPage.PICKER, pages.page)
                pages.selection!!.toggle("new.app", true)
                assertTrue(activity.nodes().any { it.hasText("已选择 2 项") })
                click("确定")
                assertEquals(FolderPage.EDIT, pages.page)
                assertEquals(listOf("example.app", "new.app"), pages.draft.rule().values())
                assertTrue(activity.nodes().any { it.hasText("保存") })
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(FolderConfirmation.DISCARD, pages.confirmation)
                pages.back { fail() }
                click("保存")
                assertEquals("日程", saved!!.folders().last().name())
                assertEquals(FolderIcon.Symbol.MAIL, saved.folders().last().icon())
                assertTrue(saved.folders().last().showWhenEmpty())
                assertEquals(FolderPage.HOME, pages.page)
                click("预览通知收纳")
                assertTrue(activity.nodes().any { it.hasText("发送 4 条样例") })
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(FolderPage.HOME, pages.page)
                pages.edit(BUILTIN, 5)
                assertTrue(activity.nodes().any { it.hasText("侧栏图标") })
                click("始终显示在侧栏")
                val field = activity.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("动态提醒")))
                click("侧栏图标")
                click("邮件")
                click("确定")
                assertEquals("动态提醒", pages.draft.name())
                click("恢复默认名称")
                assertEquals(BUILTIN.name(), pages.draft.name())
                assertEquals(FolderIcon.Symbol.MAIL, pages.draft.icon())
                assertTrue(pages.draft.showWhenEmpty())
                pages.edit(folder, 5)
                state.value = SettingsCoordinator.State(6L, mapOf(KEY to config.encode()), true)
                assertTrue(activity.nodes().any { it.hasText("配置已更新，请返回后重新编辑。") })
            }
        }
    }

    private fun SemanticsNode.hasText(title: String) =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == title } == true

    private fun View.composeRoot(): RootForTest? {
        if (this is RootForTest) return this
        return (this as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
        }
    }

    private fun ComponentActivity.nodes(): List<SemanticsNode> {
        val view = window.decorView
        val frame = android.graphics.Bitmap.createBitmap(360, 780, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(frame)
        repeat(22) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(780, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 780)
            // AnimatedContent publishes the new semantics after placement and drawing.
            if (it % 5 == 0) view.draw(canvas)
        }
        frame.recycle()
        return generateSequence(listOf(checkNotNull(view.composeRoot()).semanticsOwner.rootSemanticsNode)) {
            parents -> parents.flatMap { it.children }.takeIf { it.isNotEmpty() }
        }.flatten().toList()
    }
}
