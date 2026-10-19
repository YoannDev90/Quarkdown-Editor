package dev.quarkdown.editor.desktop

import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Sélection de fichier demandée à l'utilisateur. */
internal enum class ChooseMode { Open, Save }

/**
 * Ouvre le sélecteur Swing natif sur l'EDT sans bloquer le thread Compose
 * (la fenêtre reste réactive pendant la boîte de dialogue modale).
 *
 * @param suggestedName nom pré-rempli en mode enregistrement (null en ouverture)
 * @return le fichier choisi, ou null si l'utilisateur annule
 */
internal suspend fun chooseFile(
    mode: ChooseMode,
    suggestedName: String? = null,
): File? =
    suspendCancellableCoroutine { continuation ->
        SwingUtilities.invokeLater {
            try {
                val chooser =
                    JFileChooser().apply {
                        dialogTitle =
                            when (mode) {
                                ChooseMode.Open -> "Ouvrir un document"
                                ChooseMode.Save -> "Enregistrer le document"
                            }
                        fileFilter = FileNameExtensionFilter("Documents Quarkdown", "qd")
                        suggestedName?.let { selectedFile = File(it) }
                    }
                val approved =
                    when (mode) {
                        ChooseMode.Open -> chooser.showOpenDialog(null)
                        ChooseMode.Save -> chooser.showSaveDialog(null)
                    }
                val picked = if (approved == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                continuation.resume(picked)
            } catch (e: Throwable) {
                continuation.resumeWithException(e)
            }
        }
    }
