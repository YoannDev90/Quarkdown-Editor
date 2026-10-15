package com.quarkdown.android.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quarkdown.android.util.AppSettings
import com.quarkdown.android.util.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * État et écritures des réglages applicatifs.
 *
 * Instancié sans factory grâce à [AndroidViewModel] : l'instance unique de
 * [SettingsRepository] est partagée avec le thème, donc chaque écriture se
 * répercute immédiatement sur toute l'UI.
 *
 * Le constructeur interne permet d'injecter un dépôt de test.
 */
class SettingsViewModel internal constructor(
    application: Application,
    private val repository: SettingsRepository,
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application,
        SettingsRepository.getInstance(application),
    )

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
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
}
