package com.androidrecorder.capture.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.androidrecorder.capture.storage.RecordingRepository

/**
 * Asks for a recording name, prefilled with [current] and fully selected so typing replaces it.
 * With [requireChange] the confirm button stays off until the name differs from [current]. A name
 * [RecordingRepository.nameProblem] rejects is explained under the field. Typed text survives rotation.
 */
@Composable
fun NameDialog(
    title: String,
    current: String,
    confirmLabel: String,
    dismissLabel: String,
    requireChange: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var field by rememberSaveable(current, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(current, TextRange(0, current.length)))
    }
    val focus = remember { FocusRequester() }
    val problem = RecordingRepository.nameProblem(field.text)
    val valid = problem == null && (!requireChange || RecordingRepository.sanitizeTitle(field.text) != current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                singleLine = true,
                label = { Text("Name") },
                isError = problem != null,
                supportingText = problem?.let { { Text(it) } },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(field.text) }, enabled = valid) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
    LaunchedEffect(Unit) {
        // The dialog window composes its field after this effect starts (always after a rotation);
        // requestFocus throws until the field is attached, so retry for a few frames.
        repeat(FOCUS_ATTEMPTS) {
            if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect
            withFrameNanos { }
        }
    }
}

private const val FOCUS_ATTEMPTS = 10
