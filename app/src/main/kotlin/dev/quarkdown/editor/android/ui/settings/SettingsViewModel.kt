package dev.quarkdown.editor.android.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.ui.theme.CustomTheme
import dev.quarkdown.editor.android.util.SettingsImportException
import dev.quarkdown.editor.android.util.SettingsRepository
import dev.quarkdown.editor.android.util.SettingsSnapshot
import dev.quarkdown.editor.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * État et écritures des réglages applicatifs.
 *
 * Instancié sans factory grâce à [AndroidViewModel] : l'instance unique de
 * [SettingsRepository] est partagée avec le thème, donc chaque écriture se
 * répercute immédiatement sur toute l'UI.
 *
 * Porte aussi la logique de sauvegarde-restauration (export/import JSON) et
 * d'import de thème custom. Le constructeur interne permet d'injecter un
 * dépôt de test.
 */
class SettingsViewModel internal constructor(
    application: Application,
    private val repository: SettingsRepository,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application,
        SettingsRepository.getInstance(application),
    )

    val settings: StateFlow<AppSettings> =
        repository.settings.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    /** Taille de police de l'éditeur, en sp. */
    fun setFontSize(sp: Int) {
        viewModelScope.launch { repository.setEditorFontSize(sp.toFloat()) }
    }

    /** Debounce de la preview, en millisecondes. */
    fun setPreviewDebounce(ms: Long) {
        viewModelScope.launch { repository.setPreviewDebounce(ms) }
    }

    /** Material You (couleurs dynamiques du système). */
    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setUseDynamicColor(enabled) }
    }

    /** Retour à la ligne forcé dans l'éditeur. */
    fun setWordWrap(enabled: Boolean) {
        viewModelScope.launch { repository.setWordWrap(enabled) }
    }

    /** Fermeture automatique des paires de parenthèses/accolades/guillemets. */
    fun setAutoCloseBrackets(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoCloseBrackets(enabled) }
    }

    /** Indentation automatique au retour à la ligne. */
    fun setAutoIndent(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoIndent(enabled) }
    }

    /** Minimap de l'éditeur. */
    fun setMinimap(enabled: Boolean) {
        viewModelScope.launch { repository.setMinimap(enabled) }
    }

    /** Bascule le preset de thème ([SettingsRepository.THEME_PRESET_CUSTOM] nécessite un thème importé). */
    fun setThemePreset(preset: String) {
        viewModelScope.launch { repository.setThemePreset(preset) }
    }

    /**
     * Purge le thème custom importé et revient au preset par défaut
     * (palettes intégrées).
     */
    fun resetTheme() {
        viewModelScope.launch {
            repository.setCustomTheme(null)
            repository.setThemePreset(SettingsRepository.THEME_PRESET_DEFAULT)
        }
    }

    /**
     * Sérialise les réglages courants au format snapshot ([SettingsSnapshot]),
     * lu dans le dépôt (source de vérité, indépendamment de l'abonnement UI).
     * Les documents récents en sont volontairement exclus (donnée d'usage).
     */
    suspend fun exportSettingsJson(): String = SettingsSnapshot.from(repository.settings.first()).toJson()

    /**
     * Restaure un instantané exporté, valeur par valeur, via les setters du
     * dépôt (les flows émettent donc la mise à jour pour toute l'application).
     *
     * @throws [SettingsImportException] si le JSON est invalide.
     */
    suspend fun importSettings(json: String) {
        repository.apply(SettingsSnapshot.fromJson(json))
    }

    /**
     * Valide puis stocke le thème custom importé et bascule le preset sur
     * [SettingsRepository.THEME_PRESET_CUSTOM].
     *
     * @throws [SettingsImportException] si le JSON est invalide (le stockage
     * n'a alors pas lieu).
     */
    suspend fun importTheme(json: String) {
        CustomTheme.fromJson(json)
        repository.setCustomTheme(json)
        repository.setThemePreset(SettingsRepository.THEME_PRESET_CUSTOM)
    }
}
