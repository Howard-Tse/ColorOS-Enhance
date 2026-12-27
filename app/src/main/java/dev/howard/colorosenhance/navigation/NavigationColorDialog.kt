package dev.howard.colorosenhance.navigation

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.howard.colorosenhance.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import dev.howard.colorosenhance.LocalMaterialSettings
import dev.howard.colorosenhance.NumberScale
import dev.howard.colorosenhance.NumberSliderLayout
import kotlin.math.roundToInt
import dev.howard.colorosenhance.SettingsColors
import dev.howard.colorosenhance.Text
import dev.howard.colorosenhance.TextButton
import dev.howard.colorosenhance.TextField
import dev.howard.colorosenhance.WindowDialog
import java.util.Locale
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.basic.SliderDefaults.SliderHapticEffect

private const val HUE_DEGREES = 360f

@Composable
internal fun NavigationColorDialog(
    option: NavigationAppearance.ColorOption,
    initial: String,
    dismiss: () -> Unit,
    save: (String) -> Unit,
) {
    val darkBackground = option.key() == NavigationAppearance.DARK_BACKGROUND
    val dockColor = dev.howard.colorosenhance.dock.DockConfig.defaultColor(option.key())
    val systemPreview = dockColor.ifEmpty { if (darkBackground) "#FFFFFF" else "#000000" }
    val defaultColor = remember(systemPreview) { HandleHsv.fromHex(systemPreview) }
    var input by remember(initial, option) { mutableStateOf(initial) }
    var color by remember(initial, option) {
        mutableStateOf(if (initial.isEmpty()) defaultColor else HandleHsv.fromHex(initial))
    }
    val valid = NavigationAppearance.normalizeColor(input)

    WindowDialog(true, dev.howard.colorosenhance.SettingsCatalog.displayLabel(
        androidx.compose.ui.platform.LocalContext.current, option.title()), dismiss) {
        Column(
            Modifier.imePadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(34.dp).background(
                    if (darkBackground) Color(0xff202124) else Color(0xfff3f4f6),
                    RoundedCornerShape(12.dp),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(102.dp).height(if (dockColor.isEmpty()) 4.dp else 24.dp)
                    .background(Color(color.argb()), RoundedCornerShape(50)))
            }
            HandleColorSliders(color, defaultColor) {
                color = it
                input = String.format(Locale.ROOT, "#%06X", it.argb() and 0x00ffffff)
            }
            TextField(
                value = input,
                onValueChange = { value ->
                    input = value
                    NavigationAppearance.normalizeColor(value)?.let {
                        color = if (it.isEmpty()) defaultColor else HandleHsv.fromHex(it)
                    }
                },
                label = "#RRGGBB",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
            )
            if (valid == null) {
                Text(stringResource(R.string.inset_invalid_hex), fontSize = 12.sp, color = SettingsColors.error)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(if (dockColor.isEmpty()) stringResource(R.string.appearance_follow_system) else stringResource(R.string.restore_defaults), {
                    input = ""
                    color = defaultColor
                }, Modifier.weight(1.5f), enabled = valid != "")
                TextButton(stringResource(R.string.cancel), dismiss, Modifier.weight(1f))
                TextButton(stringResource(R.string.save), {
                    if (valid != null) {
                        dismiss()
                        save(valid)
                    }
                }, Modifier.weight(1f), enabled = valid != null)
            }
        }
    }
}

@Composable
private fun HandleColorSliders(color: HandleHsv, default: HandleHsv, change: (HandleHsv) -> Unit) {
    val material = LocalMaterialSettings.current
    val haptics = SliderHapticEffect.Edge
    // Miuix displays the hue in degrees and reports the slider position as a fraction.
    val changeHue: (Float) -> Unit = { change(color.withHueFraction(it)) }
    val degree = NumberScale(0..3600, (default.hue * 10).roundToInt(), "°", divisor = 10)
    val percent = NumberScale(0..1000, (default.saturation * 1000).roundToInt(), "%", divisor = 10)
    Column {
        NumberSliderLayout(stringResource(R.string.inset_hue), degree, (color.hue * 10).roundToInt(), true, compact = true,
            commit = { changeHue(it / 3600f) }, reset = { change(color.copy(hue = default.hue)) }) {
            if (material) {
                MaterialColorSlider(color.hueFraction, 0f..1f, Color(HandleHsv(color.hue, 1f, 1f).argb()), changeHue)
            } else HsvHueSlider(color.hue, changeHue, haptics)
        }

        NumberSliderLayout(stringResource(R.string.inset_saturation), percent, (color.saturation * 1000).roundToInt(), true, compact = true,
            commit = { change(color.copy(saturation = it / 1000f)) }) {
            if (material) {
                MaterialColorSlider(color.saturation, 0f..1f, Color(color.copy(value = 1f).argb())) {
                    change(color.copy(saturation = it))
                }
            } else HsvSaturationSlider(color.hue, color.saturation, { change(color.copy(saturation = it)) }, haptics)
        }

        NumberSliderLayout(stringResource(R.string.inset_brightness), percent.copy(default = (default.value * 1000).roundToInt()),
            (color.value * 1000).roundToInt(), true, compact = true, commit = { change(color.copy(value = it / 1000f)) }) {
            if (material) {
                MaterialColorSlider(color.value, 0f..1f, Color(color.argb())) {
                    change(color.copy(value = it))
                }
            } else HsvValueSlider(color.hue, color.saturation, color.value, { change(color.copy(value = it)) }, haptics)
        }
    }
}

@Composable
private fun MaterialColorSlider(value: Float, range: ClosedFloatingPointRange<Float>, tint: Color,
                                change: (Float) -> Unit) {
    Slider(value, change, Modifier.fillMaxWidth(), valueRange = range,
        colors = SliderDefaults.colors(activeTrackColor = tint))
}

internal data class HandleHsv(val hue: Float, val saturation: Float, val value: Float) {
    val hueFraction: Float get() = hue / HUE_DEGREES

    fun withHueFraction(fraction: Float): HandleHsv = copy(
        hue = fraction * HUE_DEGREES,
        // Make a picked hue visible when starting from an achromatic color.
        saturation = if (saturation == 0f || value == 0f) 1f else saturation,
        value = if (value == 0f) 1f else value,
    )

    fun argb(): Int = AndroidColor.HSVToColor(floatArrayOf(hue % HUE_DEGREES, saturation, value))

    companion object {
        fun fromHex(hex: String): HandleHsv {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(hex.toColorInt(), hsv)
            return HandleHsv(hsv[0], hsv[1], hsv[2])
        }
    }
}
