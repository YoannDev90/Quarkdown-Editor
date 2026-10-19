package com.quarkdown.shared.document

import com.quarkdown.shared.QuarkdownTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests de [DocumentIntentBus] : offer, reset, replay behavior.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentIntentBusTest : QuarkdownTest() {
    @Before
    fun resetBus() {
        DocumentIntentBus.reset()
    }

    @Test
    fun `offer intents - un collecteur recoit la valeur`() =
        runTest {
            val seen = mutableListOf<String>()
            val job = launch { DocumentIntentBus.intents.collect { seen.add(it) } }

            DocumentIntentBus.offer("uri://doc")
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("uri://doc"), seen)
            job.cancel()
        }

    @Test
    fun `offer sharedText - un collecteur recoit le texte`() =
        runTest {
            val seen = mutableListOf<String>()
            val job = launch { DocumentIntentBus.sharedText.collect { seen.add(it) } }

            DocumentIntentBus.offerSharedText("hello")
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("hello"), seen)
            job.cancel()
        }

    @Test
    fun `replay - une valeur offerte avant le collect est rejouee`() =
        runTest {
            DocumentIntentBus.offer("uri://replay")

            val seen = mutableListOf<String>()
            val job = launch { DocumentIntentBus.intents.collect { seen.add(it) } }
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("uri://replay"), seen)
            job.cancel()
        }

    @Test
    fun `reset - vide le replay des deux flots`() =
        runTest {
            DocumentIntentBus.offer("uri://gone")
            DocumentIntentBus.offerSharedText("texte gone")
            DocumentIntentBus.reset()

            val intentsSeen = mutableListOf<String>()
            val textsSeen = mutableListOf<String>()
            val job1 = launch { DocumentIntentBus.intents.collect { intentsSeen.add(it) } }
            val job2 = launch { DocumentIntentBus.sharedText.collect { textsSeen.add(it) } }
            testScheduler.advanceUntilIdle()

            assertTrue(intentsSeen.isEmpty())
            assertTrue(textsSeen.isEmpty())
            job1.cancel()
            job2.cancel()
        }

    @Test
    fun `offer apres reset - seul le nouvel offer est recoit`() =
        runTest {
            DocumentIntentBus.offer("ancien")
            DocumentIntentBus.reset()
            DocumentIntentBus.offer("nouveau")

            val seen = mutableListOf<String>()
            val job = launch { DocumentIntentBus.intents.collect { seen.add(it) } }
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("nouveau"), seen)
            job.cancel()
        }

    @Test
    fun `deux offers successives - DROP_OLDEST ne garde que la derniere`() =
        runTest {
            DocumentIntentBus.offer("premiere")
            DocumentIntentBus.offer("seconde")

            val seen = mutableListOf<String>()
            val job = launch { DocumentIntentBus.intents.collect { seen.add(it) } }
            testScheduler.advanceUntilIdle()

            // Replay = 1 : seul le dernier offer est rejoué.
            assertEquals(listOf("seconde"), seen)
            job.cancel()
        }
}
