package dev.quarkdown.editor

import org.junit.Rule
import org.junit.rules.Timeout

/**
 * Socle des tests `:core` : fait échouer tout test dépassant [SECONDS] secondes.
 *
 * JUnit 4 n'a aucun mécanisme de timeout global — la règle `@Rule` se déclare
 * classe par classe, d'où ce socle commun étendu par chaque test. La copie
 * locale de `dev.quarkdown.editor.android.QuarkdownTest` est volontaire : les
 * source sets de test ne sont pas partagés entre `:app` et `:core`.
 *
 * Un test qui dépasse le budget est dans l'un des trois cas évoqués par la
 * règle du projet : le sujet n'est pas testable en l'état, il réclame une
 * optimisation, ou il tourne en boucle (attente jamais réveillée, mutex
 * orphelin). Dans les trois cas, échouer vite vaut mieux que faire traîner
 * la suite.
 */
open class QuarkdownTest {
    /**
     * Coupe le test après [SECONDS] secondes (le thread est interrompu).
     * Règle primaire du projet, remplace les règles ad hoc de 60 s.
     */
    @Rule
    @JvmField
    val timeout: Timeout = Timeout.seconds(SECONDS)

    companion object {
        /** Budget maximal d'un test, en secondes. */
        const val SECONDS = 30L
    }
}
