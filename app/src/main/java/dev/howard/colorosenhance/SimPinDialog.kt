package dev.howard.colorosenhance

import android.app.Activity
import android.content.ContextWrapper
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider

@Composable
internal fun SimPinDialog(slot: Int, action: String, onDismiss: () -> Unit,
                         enabled: Boolean = true, onSave: (String, String) -> Unit) {
    val context = LocalContext.current
    val hostWindow = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window
    }
    var windowPrepared by remember(hostWindow) { mutableStateOf(false) }
    DisposableEffect(hostWindow) {
        // WindowDialog inherits FLAG_SECURE from its host during creation and recomposition.
        val addedSecure = hostWindow != null && hostWindow.attributes.flags and FLAG_SECURE == 0
        if (addedSecure) hostWindow.addFlags(FLAG_SECURE)
        windowPrepared = true
        onDispose { if (addedSecure) hostWindow.clearFlags(FLAG_SECURE) }
    }
    WindowDialog(
        show = windowPrepared,
        title = stringResource(R.string.sim_pin_dialog_title, slot + 1, action),
        summary = stringResource(R.string.sim_pin_dialog_help),
        onDismissRequest = onDismiss,
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window == null || window.attributes.flags and FLAG_SECURE == 0) {
            Text(stringResource(R.string.sim_secure_window_unavailable), color = SettingsColors.error)
            TextButton(stringResource(R.string.sim_close), onDismiss, Modifier.fillMaxWidth())
        } else {
            ProtectSimPinContent(view)
            SimPinFields(slot, enabled, onDismiss, onSave)
        }
    }
}

@Composable
private fun SimPinFields(slot: Int, enabled: Boolean, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var pin by remember(slot) { mutableStateOf("") }
    var confirmation by remember(slot) { mutableStateOf("") }
    var error by remember(slot) { mutableStateOf<Int?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun close() {
        pin = ""
        confirmation = ""
        error = null
        keyboard?.hide()
        focus.clearFocus()
        onDismiss()
    }

    fun save() {
        if (!enabled) return
        if (pin.length !in 4..8) {
            error = R.string.sim_pin_enter_required
            return
        }
        if (pin != confirmation) {
            error = R.string.sim_pin_confirm_mismatch
            return
        }
        val first = pin
        val second = confirmation
        close()
        onSave(first, second)
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextField(
            value = pin,
            onValueChange = {
                if (it.length <= 8 && it.all { digit -> digit in '0'..'9' }) {
                    pin = it
                    error = null
                } else error = R.string.sim_pin_digits_only
            },
            label = stringResource(R.string.sim_pin_label),
            enabled = enabled,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
            modifier = Modifier.fillMaxWidth().testTag("sim_pin"),
        )
        TextField(
            value = confirmation,
            onValueChange = {
                if (it.length <= 8 && it.all { digit -> digit in '0'..'9' }) {
                    confirmation = it
                    error = null
                } else error = R.string.sim_pin_digits_only
            },
            label = stringResource(R.string.sim_pin_confirm_label),
            enabled = enabled,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth().testTag("sim_pin_confirmation"),
        )
        error?.let { Text(text = stringResource(it), fontSize = 13.sp, color = SettingsColors.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(stringResource(R.string.cancel), { close() }, Modifier.weight(1f).heightIn(min = 48.dp))
            TextButton(stringResource(R.string.sim_pin_save_enable), { save() }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("sim_pin_commit"),
                enabled = enabled)
        }
    }
}

@Composable
private fun ProtectSimPinContent(view: View) {
    DisposableEffect(view) {
        val previousAutofill = view.importantForAutofill
        val previousCapture = view.importantForContentCapture
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        view.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        onDispose {
            view.importantForAutofill = previousAutofill
            view.importantForContentCapture = previousCapture
        }
    }
}
