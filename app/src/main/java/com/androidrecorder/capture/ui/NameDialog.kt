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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Asks for a recording name, prefilled with [current] and fully selected so typing replaces it.
 * With [requireChange] the confirm button stays off until the name differs from [current].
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
    var field by remember(current) { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
    val focus = remember { FocusRequester() }
    val valid = field.text.isNotBlank() && (!requireChange || field.text.trim() != current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                singleLine = true,
                label = { Text("Name") },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(field.text) }, enabled = valid) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
