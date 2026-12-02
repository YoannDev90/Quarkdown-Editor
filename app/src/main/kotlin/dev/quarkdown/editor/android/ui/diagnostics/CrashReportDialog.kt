package dev.quarkdown.editor.android.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.diagnostics.CrashReporter

/**
 * Affiche le dernier rapport de plantage au démarrage : le texte est
 * sélectionnable et copiable pour être transmis sans `adb`.
 */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashReporter.lastCrash(context)) }
    val current = report ?: return
    AlertDialog(
        onDismissRequest = {
            CrashReporter.clearCrash(context)
            report = null
        },
        title = { Text(stringResource(R.string.crash_report_title)) },
        text = {
            Column(
                modifier =
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.crash_report_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                SelectionContainer {
                    Text(
                        text = current,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    copyToClipboard(context, current)
                    Toast.makeText(context, R.string.crash_report_copied, Toast.LENGTH_SHORT).show()
                    CrashReporter.clearCrash(context)
                    report = null
                },
            ) {
                Text(stringResource(R.string.crash_report_copy))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    CrashReporter.clearCrash(context)
                    report = null
                },
            ) {
                Text(stringResource(R.string.crash_report_close))
            }
        },
    )
}

private fun copyToClipboard(
    context: Context,
    text: String,
) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("crash report", text))
}
