package dev.howard.colorosenhance.settings

import android.app.Application
import android.content.ContextWrapper
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import dev.howard.colorosenhance.AppLanguage
import dev.howard.colorosenhance.ComposeTeardownRule
import dev.howard.colorosenhance.LocalizedText
import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.SettingsPresentation
import dev.howard.colorosenhance.isClipped
import dev.howard.colorosenhance.measuredText
import dev.howard.colorosenhance.settingsNodes
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class, qualifiers = "zh-rCN-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmbeddedSettingsLayoutTest {
    @get:Rule val teardown = ComposeTeardownRule()

    @Test fun englishNotificationTabsRenderInsideChineseSettings() = renderEnglishTab("cloud_notifications", 0)

    @Test fun englishControlCenterAppearanceRendersInBothStyles() = renderEnglishTab("control_center", 1)

    private fun renderEnglishTab(route: String, tab: Int) {
        val previous = LocalizedText.bridgeLanguage()
        val fixture = NativeSettingsPageTest.Fixture(route, true)
        fixture.page.start()
        try {
            fixture.backend.connected()
            for (group in fixture.backend.requestedGroups()) {
                fixture.backend.replyGroup(group, NativeSettingsPageTest.config(1, true).apply {
                    if (group == "control_center") getBundle("values")!!.apply {
                        putBoolean("free_edit", true)
                    }
                    putString("settings_style", SettingsPresentation.MATERIAL)
                    putString(AppLanguage.KEY, "en")
                })
            }
            Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().use { controller ->
                val activity = controller.get()
                val host = object : ContextWrapper(activity) {
                    override fun getPackageName() = "com.android.settings"
                    override fun createPackageContext(pkg: String, flags: Int) = baseContext
                }
                val parent = FrameLayout(activity)
                val list = FrameLayout(host)
                parent.addView(list, FrameLayout.LayoutParams(-1, -1))
                activity.setContentView(parent)
                val content = checkNotNull(EmbeddedSettingsContent.mount(list, route, {}))
                try {
                    val labels = SettingsCatalog.displayLabels(host, SettingsPresentation.tabs(route))
                    assertTrue(labels.size >= 2)
                    fixture.page.selectTab(tab)
                    for (style in listOf(SettingsPresentation.MATERIAL, SettingsPresentation.MIUIX)) {
                        content.render(style, tab, fixture.page.embeddedGroups(), false)
                        val layouts = parent.settingsNodes(320).measuredText()
                        val texts = layouts.map { it.layoutInput.text.text }
                        assertTrue("$style $texts", texts.containsAll(labels) && texts.size > labels.size)
                        if (route == "control_center") assertEquals("$style $texts", 1, texts.count { it == "Experimental" })
                        assertFalse("$style $texts", texts.any { text -> text.any { it in '\u4e00'..'\u9fff' } })
                        for (layout in layouts) assertFalse("$style ${layout.layoutInput.text}", layout.isClipped())
                    }
                    assertEquals("zh", host.resources.configuration.locales[0].language)
                } finally {
                    content.close()
                }
            }
        } finally {
            fixture.page.stop()
            ((fixture.host.getContext() as ContextWrapper).baseContext as android.app.Activity).finish()
            LocalizedText.useBridgeLanguage(previous)
        }
    }
}
