package dev.howard.colorosenhance

import android.content.ComponentName
import dev.howard.colorosenhance.navigation.NavigationInsetRules
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = EnhanceApplication::class)
class NavigationInsetSettingsPageTest {
    @get:Rule val composeTeardown = ComposeTeardownRule()

    @Test fun opensDetailOnTheSameTaskAndLeavesBackToTheSystem() {
        Robolectric.buildActivity(NavigationInsetRulesActivity::class.java).setup().use { list ->
            val activity = list.get()
            activity.openApp("com.example.reader")
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(ComponentName(activity, NavigationInsetAppActivity::class.java), intent.component)
            assertEquals("com.example.reader", intent.getStringExtra(NavigationInsetAppActivity.PACKAGE))
            assertEquals(0, intent.flags)
            val detailInfo = activity.packageManager.getActivityInfo(intent.component!!, 0)
            assertFalse(detailInfo.exported)
            Robolectric.buildActivity(NavigationInsetAppActivity::class.java, intent).setup().use { detail ->
                assertFalse(detail.get().onBackPressedDispatcher.hasEnabledCallbacks())
                assertFalse(detail.get().isFinishing)
            }
        }
    }

    @Test fun configuredAndUnconfiguredAppsKeepTheirNamesPackagesAndRuleSummary() {
        val configured = "com.example.reader"
        val other = "com.example.chat"
        val restored = "com.example.backup"
        val profile = NavigationInsetRules.Profile(0, listOf(NavigationInsetRules.Rule("list", 8)))
            .withActivity("$configured.Article", 2).withDefaultFooterFill(true)
        val rules = NavigationInsetRules(mapOf(configured to profile, restored to NavigationInsetRules.Profile(4, emptyList())))
        val apps = listOf(SettingsApplication(other, "聊天"), SettingsApplication(configured, "阅读"))
        assertEquals(listOf(configured, restored, other), insetAppEntries(apps, rules, "module.app", false, "").map { it.pkg })
        assertEquals(listOf("阅读", restored), insetAppEntries(apps, rules, "module.app", true, "").map { it.name })
        assertEquals(listOf(other), insetAppEntries(apps, rules, "module.app", false, "EXAMPLE.CHAT").map { it.pkg })
        assertEquals("自定义留白尺寸 0 dp · 2 条规则 · 强制取色补底", insetAppRuleSummary(profile))
        assertEquals("未配置", insetAppRuleSummary(null))
    }

    @Test fun presetConflictsCanBeSkippedOrOverwrittenWithoutRemovingOtherRules() {
        val pkg = "com.example.reader"
        val home = "$pkg.Home"
        val detail = "$pkg.Article"
        val unrelated = "$pkg.Archive"
        val local = NavigationInsetRules(mapOf(pkg to NavigationInsetRules.Profile(8, listOf(
            NavigationInsetRules.Rule("toolbar", 8), NavigationInsetRules.Rule("archive", 3), NavigationInsetRules.Rule("list", 0)
        )).withActivity(home, 8, false).withActivity(unrelated, 6)))
        val author = NavigationInsetRules(mapOf(pkg to NavigationInsetRules.Profile(0, listOf(
            NavigationInsetRules.Rule("list", 0), NavigationInsetRules.Rule("toolbar", 0), NavigationInsetRules.Rule("footer", 1)
        )).withActivity(home, NavigationInsetRules.INHERIT, true).withActivity(detail, 0)))
        assertEquals(author, NavigationInsetPreset.decode(author.encode()))
        val keeping = NavigationInsetPreset.merge(local, author, false)
        val replaced = NavigationInsetPreset.merge(local, author, true)
        assertEquals(setOf("应用默认留白", "$home · 补底取色", "控件优先级", "控件 · toolbar"),
            keeping.conflicts.map { it.rule }.toSet())
        val kept = keeping.rules.apps().getValue(pkg)
        val applied = replaced.rules.apps().getValue(pkg)
        assertEquals(8, kept.dp())
        assertEquals(0, applied.dp())
        assertEquals(listOf("toolbar", "archive", "list", "footer"), kept.rules().map { it.id() })
        assertEquals(listOf("list", "archive", "toolbar", "footer"), applied.rules().map { it.id() })
        assertEquals(mapOf(home to 8, unrelated to 6, detail to 0), applied.activities())
        assertEquals(applied.activities(), kept.activities())
        assertEquals(false, kept.footerOverrides()[home])
        assertEquals(true, applied.footerOverrides()[home])
    }

    @Test fun bundledAuthorRulesAreSavedEvenWhenTheAppsAreNotInstalled() {
        val application = RuntimeEnvironment.getApplication()
        val author = NavigationInsetPreset.read(application.assets)
        val empty = NavigationInsetRules.from(null)
        val first = NavigationInsetPreset.merge(empty, author, false)
        assertTrue(author.apps().isNotEmpty())
        assertTrue(first.conflicts.isEmpty())
        assertEquals(author, first.rules)
        val configured = insetAppEntries(emptyList(), first.rules, application.packageName, true, "")
        assertEquals(author.apps().keys, configured.map { it.pkg }.toSet())
        assertTrue(configured.all { it.name == it.pkg })
        assertEquals(first, NavigationInsetPreset.merge(first.rules, author, false))
    }
}
