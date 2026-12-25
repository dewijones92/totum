package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList

class FileTokenStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun tokens(access: String) = OAuthTokens(AccessToken(access), RefreshToken("refresh-$access"), 1_000L)

    private fun fileKey(file: File): Any? =
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()

    @Test
    fun `what was saved is what comes back`() = runBlocking {
        val store = FileTokenStore(File(tmp.root, "youtube.json"))

        store.save(tokens("a"))

        assertEquals(tokens("a"), store.load())
    }

    @Test
    fun `saving again replaces the file rather than rewriting it in place, so a crash cannot leave half a token`() =
        runBlocking {
            val file = File(tmp.root, "youtube.json")
            val store = FileTokenStore(file)
            store.save(tokens("a"))
            val before = fileKey(file)

            store.save(tokens("b"))

            assertNotEquals("the same file was rewritten in place", before, fileKey(file))
            assertEquals(tokens("b"), store.load())
            assertEquals("no temp file left behind", listOf("youtube.json"), tmp.root.list().orEmpty().toList())
        }

    @Test
    fun `the token file stays readable by its owner alone, however many times it is saved`() = runBlocking {
        val file = File(tmp.root, "youtube.json")
        val store = FileTokenStore(file)

        store.save(tokens("a"))
        store.save(tokens("b"))

        assertEquals(
            "rw-------",
            PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())),
        )
    }

    @Test
    fun `a token file that cannot be read is no sign-in, and its text never reaches the log`() = runBlocking {
        val secret = "ya29.SECRET-TOKEN-TEXT"
        val file = File(tmp.root, "youtube.json").apply { writeText("{\"access\":\"$secret\",") }
        val logged = CopyOnWriteArrayList<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, error -> logged += "$message ${error?.message}" }
        try {
            assertNull(FileTokenStore(file).load())
        } finally {
            Diag.sink = before
        }

        assertEquals("said so", true, logged.any { "dewidebug" in it })
        assertFalse("the log carried the token: $logged", logged.any { secret in it })
    }
}
