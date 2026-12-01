package dev.quarkdown.editor.android.ui.editor

import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.quarkdown.editor.android.R

/**
 * Boîte de dialogue « aller à la ligne ». Valide la saisie contre
 * [maxLine] : hors bornes, le bouton reste désactivé. [onConfirm] reçoit un
 * numéro de ligne 1-based.
 */
@Composable
fun GoToLineDialog(
    maxLine: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val line = input.trim().toIntOrNull()
    val valid = line != null && line in 1..maxLine.coerceAtLeast(1)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_go_to_line)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { text -> if (text.all(Char::isDigit)) input = text },
                singleLine = true,
                label = { Text(stringResource(R.string.go_to_line_hint)) },
                supportingText = { Text(stringResource(R.string.go_to_line_range, maxLine)) },
                isError = input.isNotEmpty() && !valid,
                keyboardOptions =
                    KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.focusRequester(focusRequester),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (valid && line != null) onConfirm(line) },
                enabled = valid,
            ) { Text(stringResource(R.string.action_go)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
