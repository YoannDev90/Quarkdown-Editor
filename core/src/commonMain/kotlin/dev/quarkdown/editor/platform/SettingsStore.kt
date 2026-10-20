package dev.quarkdown.editor.platform

import dev.quarkdown.editor.settings.AppSettings
import dev.quarkdown.editor.settings.RecentDocument
import kotlinx.coroutines.flow.Flow

/**
 * Contrat de stockage des réglages et des documents récents, plateforme-neutre.
 *
 * Implémentation : `SettingsRepository` (DataStore Preferences), dans le module
 * applicatif. Le format commun est [AppSettings] / [RecentDocument], définis
 * dans le source set commun.
 */
interface SettingsStore {
    /** Réglages courants ; émet à chaque écriture. */
    val settings: Flow<AppSettings>

    /** Documents récents, plus récent en tête (max 20, éviction FIFO). */
    val recentDocuments: Flow<List<RecentDocument>>

    suspend fun setEditorFontSize(size: Float)

    suspend fun setPreviewDebounce(ms: Long)

    suspend fun setUseDynamicColor(enabled: Boolean)

    suspend fun setWordWrap(enabled: Boolean)

    suspend fun setAutoCloseBrackets(enabled: Boolean)

    suspend fun setAutoIndent(enabled: Boolean)

    suspend fun setMinimap(enabled: Boolean)

    /**
     * Police de l'éditeur : identifiant d'une police installée (voir le dépôt
     * de polices de la plateforme), ou null pour la monospace système.
     */
    suspend fun setEditorFont(id: String?)

    /** Seul [AppSettings.THEME_PRESET_CUSTOM] est persisté ; le reste purge la clé. */
    suspend fun setThemePreset(preset: String)

    /** JSON du thème custom ; null ou blank = purge de la clé. */
    suspend fun setCustomTheme(json: String?)

    suspend fun addRecentDocument(
        name: String,
        uri: String? = null,
    )

    suspend fun removeRecentDocument(id: String)
}
