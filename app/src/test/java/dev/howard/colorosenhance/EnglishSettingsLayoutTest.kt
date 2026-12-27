package dev.howard.colorosenhance

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class, qualifiers = "en-rUS")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnglishSettingsLayoutTest {
    @get:Rule val teardown = ComposeTeardownRule()

    @Test fun resetExplanationScrollsWithoutPushingActionsOffScreen() {
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            showSettingsLayout(style, 248, 1.5f, {
                Column(Modifier.height(360.dp)) {
                    SettingsConfirmation(SettingsCatalog.displayLabel(LocalContext.current, FreeTileProfiles.Action.ALL.message), {}) {}
                }
            }) { nodes ->
                val content = nodes()
                val scroll = content.firstOrNull {
                    (it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f) > 0f
                }
                assertNotNull("$style " + content.measuredText().joinToString { "${it.size} ${it.layoutInput.text}" }, scroll)
                for (label in listOf("Cancel", "Confirm")) {
                    val button = content.first { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text == label }
                    assertTrue(label, button.boundsInRoot.top > checkNotNull(scroll).boundsInRoot.bottom && button.boundsInRoot.bottom <= 360f)
                }
                for (layout in content.measuredText()) assertFalse(layout.layoutInput.text.text, layout.isClipped())
            }
        }
    }

    @Test fun englishControlsFitAtPhoneWidths() {
        val problems = sortedSetOf<String>()
        for (style in listOf(SettingsPresentation.MIUIX, SettingsPresentation.MATERIAL)) {
            for ((width, scale) in listOf(360 to 1f, 320 to 1.5f)) {
                showSettingsLayout(style, width, scale, {
                    val context = LocalContext.current
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsBottomBar(1, 0, false, {})
                        SettingsBottomBar(1, 0, true, {})
                        for (tab in rootTabs) SettingsToolbar(stringResource(tab.title))
                        for (route in listOf("cloud_notifications", "cloud_media", SettingsLayout.DOCK_ADVANCED,
                            "cloud_capsule", "navigation", SettingsLayout.FOLDERS, SettingsLayout.TILE_ICONS)) {
                            SettingsToolbar(SettingsLayout.page(route).displayTitle(context), {}) {
                                SettingsIcon("overflow", null, Modifier.size(48.dp))
                            }
                            val labels = SettingsCatalog.displayLabels(context, SettingsPresentation.tabs(route))
                            if (labels.isNotEmpty()) SettingsTabs(labels, 0, {}, Modifier.padding(horizontal = 16.dp))
                        }
                        Column(Modifier.padding(horizontal = 36.dp)) {
                            AdaptiveButtonRow(firstWeight = 1.6f, gap = 8.dp) {
                                TextButton(stringResource(R.string.restore_defaults), {})
                                TextButton(stringResource(R.string.cancel), {})
                                TextButton(stringResource(R.string.save), {})
                            }
                            AdaptiveButtonRow {
                                TextButton(stringResource(R.string.cancel), {})
                                TextButton(stringResource(R.string.sim_pin_save_enable), {})
                            }
                        }
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            SettingsTabs(listOf(stringResource(R.string.inset_all_apps), stringResource(R.string.inset_configured_apps)), 0, {})
                            for (label in listOf(R.string.folder_search, R.string.search_features,
                                R.string.inset_search_activities, R.string.icon_text_search_icons_or_rules,
                                R.string.tile_search, R.string.icon_text_search_icons)) {
                                SettingsSearchBar("", {}, stringResource(label), Modifier.padding(horizontal = 4.dp))
                            }
                            SettingsChoice("Language", AppLanguage.entries.map { stringResource(it.label()) }, 2, {})
                            SettingsChoice("Landscape layout", listOf("Independent layout"), 0, {})
                            SettingsChoice("Back gesture indicator", listOf("Follow system appearance"), 0, {})
                            SwitchPreference(true, {}, stringResource(R.string.folder_protect),
                                summary = stringResource(R.string.folder_protect_help))
                            BasicComponent(stringResource(R.string.folder_order), "1 of 20")
                            TilePresetActions(123, 123, true, {}, {})
                        }
                    }
                }) { nodes ->
                    val layouts = nodes().measuredText()
                    assertTrue("Missing text layouts", layouts.size >= 40)
                    for (layout in layouts.filter { it.isClipped() }) {
                        problems.add("$style $width ${layout.size} ${layout.layoutInput.text.text}")
                    }
                }
                showSettingsLayout(style, width, scale, {
                    Column(Modifier.padding(horizontal = 36.dp)) {
                        TileGlyphPicker("bt", true, "Bluetooth", true, {}, {})
                    }
                }) { nodes ->
                    val layouts = nodes().measuredText()
                    assertTrue("No icon labels", layouts.size >= 4)
                    for (layout in layouts.filter { it.isClipped() }) {
                        problems.add("tile picker $style $width ${layout.size} ${layout.layoutInput.text.text}")
                    }
                }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
