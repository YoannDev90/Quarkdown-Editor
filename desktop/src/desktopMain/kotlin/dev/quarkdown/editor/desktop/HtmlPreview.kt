package dev.quarkdown.editor.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import javafx.application.Platform
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.web.WebView

/**
 * Holder de la vue JavaFX persistant entre deux compositions.
 *
 * Le rechargement n'a lieu que si [version] change : l'URL du fichier compilé reste
 * identique d'une compilation à l'autre (même dossier de sortie), ce qui ne dit rien
 * de la fraîcheur du contenu.
 */
private class PreviewHost {
    var webView: WebView? = null
    var version: Int = -1
}

/**
 * Aperçu HTML rendu par WebView (JavaFX), embarqué dans Compose via [SwingPanel].
 *
 * @param url URL `file://` du document compilé.
 * @param version compteur incrémenté à chaque compilation réussie.
 */
@Composable
fun HtmlPreview(
    url: String,
    version: Int,
    modifier: Modifier = Modifier,
) {
    val host = remember { PreviewHost() }

    SwingPanel(
        factory = {
            // Le constructeur de JFXPanel démarre la boîte à outils JavaFX.
            JFXPanel().also { Platform.setImplicitExit(false) }
        },
        modifier = modifier,
        update = { panel ->
            Platform.runLater {
                val view =
                    host.webView
                        ?: WebView().also { created ->
                            host.webView = created
                            panel.scene = Scene(created)
                        }
                if (host.version != version) {
                    host.version = version
                    view.engine.load(url)
                }
            }
        },
    )
}
