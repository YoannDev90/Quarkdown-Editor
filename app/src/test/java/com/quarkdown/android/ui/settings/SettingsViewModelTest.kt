package com.quarkdown.android.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.quarkdown.android.util.SettingsRepository
import java.io.File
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Vérifie que les écritures du ViewModel atteignent bien le dépôt de préférences. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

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
    fun `settings - valeurs par défaut`() = runTest(dispatcher) {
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
    fun `setFontSize - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setFontSize(18)

        assertEventually { repository.settings.first().editorFontSize == 18f }
    }

    @Test
    fun `setPreviewDebounce - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setPreviewDebounce(250L)

        assertEventually { repository.settings.first().previewDebounceMs == 250L }
    }

    @Test
    fun `setDynamicColor - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setDynamicColor(false)

        assertEventually { !repository.settings.first().useDynamicColor }
    }

    @Test
    fun `setWordWrap - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setWordWrap(false)

        assertEventually { !repository.settings.first().editorWordWrap }
    }

    @Test
    fun `setAutoCloseBrackets - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setAutoCloseBrackets(false)

        assertEventually { !repository.settings.first().autoCloseBrackets }
    }

    @Test
    fun `setAutoIndent - propage au dépôt`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setAutoIndent(false)

        assertEventually { !repository.settings.first().autoIndent }
    }

    @Test
    fun `setFontSize - itère sur entier en sp`() = runTest(dispatcher) {
        val repository = createRepository()
        val viewModel = SettingsViewModel(application, repository)

        viewModel.setFontSize(22)

        assertEventually { repository.settings.first().editorFontSize == 22f }
        assertEquals(22f, repository.editorFontSize.first())
    }
}
