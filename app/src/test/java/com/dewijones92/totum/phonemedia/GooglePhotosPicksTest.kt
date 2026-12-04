package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.data.phone.ImportedPhoneMedia
import com.dewijones92.totum.data.phone.google.BrowserOpener
import com.dewijones92.totum.data.phone.google.GoogleOAuthClient
import com.dewijones92.totum.data.phone.google.GooglePhotosConfig
import com.dewijones92.totum.data.phone.google.GooglePhotosPicker
import com.dewijones92.totum.data.phone.google.GoogleSignIn
import com.dewijones92.totum.data.phone.google.GoogleSignInPort
import com.dewijones92.totum.data.phone.google.InMemoryGoogleTokenStore
import com.dewijones92.totum.data.phone.google.PhotosPickerApi
import com.dewijones92.totum.data.phone.google.PickerState
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

class GooglePhotosPicksTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val signIn = CompletableDeferred<GoogleSignIn>()

    private class Holds : PickKeepAlive {
        val events = CopyOnWriteArrayList<String>()
        var onCancel: (() -> Unit)? = null

        override fun begin(onCancel: () -> Unit) {
            this.onCancel = onCancel
            events += "begin"
        }

        override fun update(phase: PickPhase) {
            events += "update $phase"
        }

        override fun end(why: String) {
            events += "end $why"
        }
    }

    private val holds = Holds()

    @After
    fun stop() {
        scope.cancel()
    }

    private fun picks(): GooglePhotosPicks {
        val config = GooglePhotosConfig("client-id", "client-secret")
        val http = OkHttpClient()
        val oauth = GoogleOAuthClient(http, config, InMemoryGoogleTokenStore())
        val picker = GooglePhotosPicker(
            config,
            oauth,
            GoogleSignInPort { signIn.await() },
            PhotosPickerApi(http, token = { oauth.accessToken() }, refreshToken = { oauth.forceRefresh() }),
            ImportedPhoneMedia(folder.newFolder("google-photos")),
            BrowserOpener { true },
        )
        return GooglePhotosPicks(picker, Operations(), scope, keepAlive = holds)
    }

    private fun awaitEvent(expected: String) {
        val limit = System.currentTimeMillis() + WAIT_MS
        while (holds.events.none { it.startsWith(expected) }) {
            check(System.currentTimeMillis() < limit) { "never saw '$expected'; saw ${holds.events}" }
            Thread.sleep(POLL_MS)
        }
    }

    @Test
    fun `the process is held from the tap until a failed sign-in ends, and the notification follows the phase`() {
        val picks = picks()

        picks.start()
        awaitEvent("update SIGNING_IN")
        signIn.complete(GoogleSignIn.Failed("Google said no"))
        awaitEvent("end")

        assertEquals("begin", holds.events.first())
        assertTrue(holds.events.toString(), holds.events.last().startsWith("end finished"))
        assertEquals(1, holds.events.count { it == "begin" })
        assertEquals(1, holds.events.count { it.startsWith("end") })
        assertEquals(PickerState.Failed("Google said no"), picks.picker.state.value)
    }

    @Test
    fun `cancelling the pick stops the hold exactly once and leaves the picker cancelled`() {
        val picks = picks()
        picks.start()
        awaitEvent("update SIGNING_IN")

        picks.cancel()
        awaitEvent("end")

        assertEquals("end cancelled", holds.events.last())
        assertEquals(1, holds.events.count { it.startsWith("end") })
        assertEquals(PickerState.Cancelled, picks.picker.state.value)
    }

    @Test
    fun `the Cancel button on the notification cancels the pick`() {
        val picks = picks()
        picks.start()
        awaitEvent("update SIGNING_IN")

        holds.onCancel?.invoke()
        awaitEvent("end")

        assertEquals("end cancelled", holds.events.last())
        assertEquals(PickerState.Cancelled, picks.picker.state.value)
    }

    @Test
    fun `a second tap while a pick runs does not start a second hold`() {
        val picks = picks()
        picks.start()
        awaitEvent("update SIGNING_IN")

        picks.start()
        picks.start()
        picks.cancel()
        awaitEvent("end")

        assertEquals(1, holds.events.count { it == "begin" })
    }

    @Test
    fun `only the busy states have a phase, so the hold is not renewed by a result`() {
        assertEquals(PickPhase.SIGNING_IN, PickerState.SigningIn.phase())
        assertEquals(PickPhase.WORKING, PickerState.CreatingSession.phase())
        assertEquals(PickPhase.CHOOSING, PickerState.WaitingForPick("u", null).phase())
        assertEquals(PickPhase.WORKING, PickerState.ReadingPicks(2).phase())
        assertEquals(PickPhase.WORKING, PickerState.Importing(1, 2, null).phase())
        assertEquals(null, PickerState.Failed("x").phase())
        assertEquals(null, PickerState.Cancelled.phase())
        assertEquals(null, PickerState.Ready.phase())
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 20L
    }
}
