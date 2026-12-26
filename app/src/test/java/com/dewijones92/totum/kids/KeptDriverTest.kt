package com.dewijones92.totum.kids

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class KeptDriverTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val writer = StandardTestDispatcher()
    private val folder by lazy { File(temporary.root, "kids-driver") }
    private val file get() = File(folder, "driver.json")

    private fun inTurn(body: suspend TestScope.() -> Unit) =
        runTest(StandardTestDispatcher(writer.scheduler), testBody = body)

    private fun write(driver: Driver) {
        folder.mkdirs()
        file.writeText(Driver.encode(driver))
    }

    private fun files() = folder.list().orEmpty().toList()

    @Test
    fun `every letter is seen at once, the caller writes nothing, and the last letter is kept`() = inTurn {
        val kept = KeptDriver(folder, writer).apply { open() }
        listOf("W", "Wi", "Wim", "Wimm", "Wimmo").forEach { typed ->
            kept.change { it.named(typed) }
            assertEquals(typed, kept.seen.value.driver.name)
        }
        assertEquals("the caller wrote it itself", emptyList<String>(), files())
        advanceUntilIdle()
        assertEquals(Driver("Wimmo"), Driver.decode(file.readText()))
        assertFalse(kept.notKept.value)
    }

    @Test
    fun `no late write brings a deleted name back`() = inTurn {
        val kept = KeptDriver(folder, writer).apply { open() }
        kept.change { it.named("Wimmo") }
        advanceUntilIdle()
        assertTrue(file.isFile)
        kept.change { it.named("Wimmow") }
        kept.forget()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), files())
        val again = KeptDriver(folder, writer).apply { open() }
        assertEquals(Driver(), again.seen.value.driver)
    }

    @Test
    fun `deleting while the file is still being read leaves nothing to come back`() = inTurn {
        write(Driver("Wimmo"))
        val kept = KeptDriver(folder, writer)
        val opening = launch { kept.open() }
        yield()
        kept.forget()
        opening.join()
        advanceUntilIdle()
        assertEquals(Driver(), kept.seen.value.driver)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a name that cannot be kept is still seen, and the page is told`() = inTurn {
        val kept = KeptDriver(temporary.newFile("not-a-folder"), writer).apply { open() }
        kept.change { it.named("Wimmo") }
        advanceUntilIdle()
        assertEquals("Wimmo", kept.seen.value.driver.name)
        assertTrue(kept.notKept.value)
    }

    @Test
    fun `the page is told no longer once a later change is kept`() = inTurn {
        val inTheWay = temporary.newFile("in-the-way")
        val kept = KeptDriver(inTheWay, writer).apply { open() }
        kept.change { it.named("Wimmo") }
        advanceUntilIdle()
        assertTrue(kept.notKept.value)
        assertTrue(inTheWay.delete())
        kept.change { it.drawnAs("🦖") }
        advanceUntilIdle()
        assertFalse(kept.notKept.value)
        assertEquals(Driver("Wimmo").drawnAs("🦖"), Driver.decode(File(inTheWay, "driver.json").readText()))
    }

    @Test
    fun `nothing is read when it is made, only when the corner or its page opens`() = inTurn {
        write(Driver("Wimmo"))
        val kept = KeptDriver(folder, writer)
        advanceUntilIdle()
        assertFalse(kept.seen.value.known)
        assertEquals("not read yet", kept.seen.value.told())
        kept.change { it.named("Wammo") }
        advanceUntilIdle()
        assertEquals("a change before it is read replaces it", Driver("Wimmo"), Driver.decode(file.readText()))
        kept.open()
        assertTrue(kept.seen.value.known)
        assertEquals("Wimmo", kept.seen.value.driver.name)
    }
}
