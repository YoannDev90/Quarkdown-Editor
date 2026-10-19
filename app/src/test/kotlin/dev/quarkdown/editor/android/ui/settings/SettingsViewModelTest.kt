package dev.quarkdown.editor.android.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.util.SettingsImportException
import dev.quarkdown.editor.android.util.SettingsRepository
import dev.quarkdown.editor.android.util.SettingsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Vérifie que les écritures du ViewModel atteignent bien le dépôt de préférences. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest : QuarkdownTest() {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createRepository(): SettingsRepository {
        val file = File(tmp.newFolder(), "settings.preferences_pb")
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.create { file }
        return SettingsRepository(store)
    }

    /** Alterne temps virtuel (viewModelScope) et attente réelle (écritures IO). */
    private fun assertEventually(
        timeoutMs: Long = 10_000,
        condition: suspend () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (runBlocking { condition() }) return
            scheduler.advanceTimeBy(50)
            scheduler.runCurrent()
            if (System.currentTimeMillis() > deadline) {
                fail("Condition non atteinte en ${timeoutMs}ms")
            }
            Thread.sleep(10)
        }
    }

    @Test
    fun `settings - valeurs par défaut`() =
        runTest(dispatcher) {
            val viewModel = SettingsViewModel(application, createRepository())

            val settings = viewModel.settings.value
            assertEquals(14f, settings.editorFontSize)
            assertEquals(500L, settings.previewDebounceMs)
            assertTrue(settings.useDynamicColor)
            assertTrue(settings.editorWordWrap)
            assertTrue(settings.autoCloseBrackets)
            assertTrue(settings.autoIndent)
        }

    @Test
    fun `setFontSize - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setFontSize(18)

            assertEventually { repository.settings.first().editorFontSize == 18f }
        }

    @Test
    fun `setPreviewDebounce - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setPreviewDebounce(250L)

            assertEventually { repository.settings.first().previewDebounceMs == 250L }
        }

    @Test
    fun `setDynamicColor - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setDynamicColor(false)

            assertEventually { !repository.settings.first().useDynamicColor }
        }

    @Test
    fun `setWordWrap - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setWordWrap(false)

            assertEventually { !repository.settings.first().editorWordWrap }
        }

    @Test
    fun `setAutoCloseBrackets - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setAutoCloseBrackets(false)

            assertEventually { !repository.settings.first().autoCloseBrackets }
        }

    @Test
    fun `setAutoIndent - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setAutoIndent(false)

            assertEventually { !repository.settings.first().autoIndent }
        }

    @Test
    fun `setFontSize - itère sur entier en sp`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setFontSize(22)

            assertEventually { repository.settings.first().editorFontSize == 22f }
            assertEquals(22f, repository.editorFontSize.first())
        }

    @Test
    fun `setMinimap - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            viewModel.setMinimap(true)

            assertEventually { repository.settings.first().minimap }
        }

    // --- Export / import des réglages ---

    @Test
    fun `exportSettingsJson - importSettings - round-trip restaure les valeurs`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)
            viewModel.setFontSize(18)
            viewModel.setPreviewDebounce(250L)
            viewModel.setDynamicColor(false)
            viewModel.setMinimap(true)

            assertEventually {
                repository.settings.first().let {
                    it.editorFontSize == 18f &&
                        it.previewDebounceMs == 250L &&
                        !it.useDynamicColor &&
                        it.minimap
                }
            }
            val json = viewModel.exportSettingsJson()

            // Un second dépôt simule la restauration sur un autre appareil.
            val restored = createRepository()
            restored.apply(SettingsSnapshot.fromJson(json))
            val settings = restored.settings.first()
            assertEquals(18f, settings.editorFontSize)
            assertEquals(250L, settings.previewDebounceMs)
            assertTrue(!settings.useDynamicColor)
            assertTrue(settings.minimap)
        }

    @Test
    fun `exportSettingsJson - omet les documents récents`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)
            repository.addRecentDocument("notes.qd")

            val json = viewModel.exportSettingsJson()

            assertTrue(!json.contains("notes.qd"))
            assertTrue(!json.contains("recentDocuments"))
        }

    @Test
    fun `importSettings - JSON corrompu lève SettingsImportException`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            assertThrows(SettingsImportException::class.java) {
                runBlocking { viewModel.importSettings("{pas du json") }
            }
            // Rien n'a été écrit.
            assertEquals(
                SettingsRepository.DEFAULT_FONT_SIZE,
                repository.settings.first().editorFontSize,
            )
        }

    // --- Thème custom ---

    @Test
    fun `importTheme - stocke le JSON et bascule le preset custom`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)
            val json = """{"name":"Néon","light":{"primary":"#FF00FF"}}"""

            runBlocking { viewModel.importTheme(json) }

            assertEquals(SettingsRepository.THEME_PRESET_CUSTOM, repository.themePreset.first())
            assertEquals(json, repository.customTheme.first())
        }

    @Test
    fun `importTheme - JSON invalide ne stocke rien`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)

            assertThrows(SettingsImportException::class.java) {
                runBlocking { viewModel.importTheme("{pas du json") }
            }
            assertNull(repository.customTheme.first())
            assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, repository.themePreset.first())
        }

    @Test
    fun `resetTheme - purge le thème et revient au preset default`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)
            runBlocking {
                repository.setCustomTheme("""{"name":"Néon"}""")
                repository.setThemePreset(SettingsRepository.THEME_PRESET_CUSTOM)
            }

            viewModel.resetTheme()

            assertEventually {
                repository.customTheme.first() == null &&
                    repository.themePreset.first() == SettingsRepository.THEME_PRESET_DEFAULT
            }
        }

    @Test
    fun `setThemePreset - propage au dépôt`() =
        runTest(dispatcher) {
            val repository = createRepository()
            val viewModel = SettingsViewModel(application, repository)
            runBlocking { repository.setCustomTheme("""{"name":"Néon"}""") }

            viewModel.setThemePreset(SettingsRepository.THEME_PRESET_CUSTOM)

            assertEventually {
                repository.themePreset.first() == SettingsRepository.THEME_PRESET_CUSTOM
            }
        }
}
