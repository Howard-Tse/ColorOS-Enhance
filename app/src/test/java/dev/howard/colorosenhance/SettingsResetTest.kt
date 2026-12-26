package dev.howard.colorosenhance

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import com.howard.simpinautounlock.management.SimManagementController.ClearResult
import dev.howard.colorosenhance.settings.SettingsRoutes
import java.time.Duration
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = EnhanceApplication::class)
class SettingsResetTest {
    @get:Rule val composeTeardown = ComposeTeardownRule()

    @Test fun onlyExplicitOptInAfterSuccessfulSettingsResetCanDeleteCredentials() {
        for (outcome in SettingsReset.Result.entries) {
            for (clear in listOf(false, true)) {
                val messages = mutableListOf<String>()
                var pending: ((ClearResult) -> Unit)? = null
                finishReset(outcome, clear, { pending = it }, messages::add)
                if (outcome == SettingsReset.Result.SAVED && clear) {
                    assertTrue(messages.isEmpty())
                    checkNotNull(pending)(ClearResult.PHONE_UNCONFIRMED)
                    assertTrue(messages.single().contains("无法确认电话端"))
                } else {
                    assertNull(pending)
                    assertTrue(messages.single().isNotEmpty())
                }
            }
        }
    }

    @Test @Config(qualifiers = "zh-rCN")
    fun resetReviewIgnoresIntentExtrasAndCancellationLeavesSettingsUntouched() {
        val app = RuntimeEnvironment.getApplication() as EnhanceApplication
        val prefs = app.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE)
        val intent = Intent(app, SettingsBackupActivity::class.java).setAction(SettingsRoutes.RESET_ACTION)
            .putExtra("clearPins", true).putExtra("confirmed", true)
        assertEquals("android.permission.WRITE_SECURE_SETTINGS", app.packageManager.getActivityInfo(intent.component!!, 0).permission)
        for (style in listOf(SettingsPresentation.MATERIAL, SettingsPresentation.MIUIX)) {
            prefs.edit().putString(SettingsPresentation.STYLE, style).commit()
            Robolectric.buildActivity(SettingsBackupActivity::class.java, intent).setup().visible().use { controller ->
                val activity = controller.get()
                val model = ViewModelProvider(activity)[SettingsBackupModel::class.java]
                val view = activity.window.decorView
                val nodes = view.nodes()
                assertTrue(nodes.any { it.hasText("仅关闭自动解锁") })
                nodes.first { it.config.getOrNull(SemanticsProperties.ToggleableState) != null && it.canClick() }.click()
                val selected = view.nodes()
                assertTrue(selected.any { it.hasText("清除后无法从备份找回") })
                selected.first { it.hasText(SettingsRoutes.RESET_TITLE) && it.canClick() }.click()
                view.nodes()
                val dialog = checkNotNull(ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                val buttons = dialog.window!!.decorView.nodes()
                assertTrue(buttons.any { it.hasText("恢复并清除") })
                buttons.first { it.hasText("取消") && it.canClick() }.click()
                view.nodes()
                assertNull(model.state.value.message)
                assertEquals(style, app.settingsStyle())
            }
        }
    }

    private fun SemanticsNode.hasText(text: String) =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains(text) } == true
    private fun SemanticsNode.canClick() = config.getOrNull(SemanticsActions.OnClick)?.action != null
    private fun SemanticsNode.click() = assertTrue(config[SemanticsActions.OnClick].action!!.invoke())

    private fun View.composeRoot(): RootForTest? = if (this is RootForTest) this else (this as? ViewGroup)?.let {
        (0 until it.childCount).firstNotNullOfOrNull { index -> it.getChildAt(index).composeRoot() }
    }

    private fun View.nodes(): List<SemanticsNode> {
        repeat(6) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            measure(View.MeasureSpec.makeMeasureSpec(430, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY))
            layout(0, 0, 430, 840)
        }
        val root = checkNotNull(composeRoot()).semanticsOwner.rootSemanticsNode
        return generateSequence(listOf(root)) { nodes -> nodes.flatMap { it.children }.takeIf { it.isNotEmpty() } }
            .flatten().toList()
    }
}
