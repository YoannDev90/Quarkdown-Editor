package dev.quarkdown.editor.document

/**
 * Métadonnées d'un onglet ouvert (documents multiples).
 *
 * Ne contient **aucun texte** : les buffers vivent dans la registry interne du
 * `dev.quarkdown.editor.android.ui.editor.EditorViewModel`, hors StateFlow, pour que
 * la barre d'onglets ne recompose jamais à chaque frappe.
 *
 * @property id identifiant stable de l'onglet (mémoire seulement, pas de session restaurée)
 * @property uri URI SAF ouverte, null = brouillon sans fichier (« Sans titre »)
 * @property name nom affiché (displayName SAF si dispo, sinon basename)
 * @property isSaved false = modifications non écrites (● dans la barre d'onglets)
 */
data class DocTab(
    val id: String,
    val uri: String?,
    val name: String,
    val isSaved: Boolean,
)
