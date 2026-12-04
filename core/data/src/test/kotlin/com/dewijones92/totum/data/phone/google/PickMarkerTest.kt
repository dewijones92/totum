package com.dewijones92.totum.data.phone.google

import com.dewijones92.totum.data.phone.ImportedPhoneMedia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class PickMarkerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class Marker(var left: PickMarker.LeftBehind? = null) : PickMarker {
        val events = mutableListOf<String>()

        override fun begin(phase: String, atMs: Long) {
            events += "begin $phase"
            left = PickMarker.LeftBehind(phase, atMs)
        }

        override fun phase(phase: String) {
            events += "phase $phase"
        }

        override fun end() {
            events += "end"
            left = null
        }

        override fun takeLeftBehind(): PickMarker.LeftBehind? = left.also { left = null }
    }

    private val config = GooglePhotosConfig("client-id", "client-secret")

    private fun picker(marker: Marker, signIn: GoogleSignInPort): GooglePhotosPicker {
        val http = OkHttpClient()
        val oauth = GoogleOAuthClient(http, config, InMemoryGoogleTokenStore())
        return GooglePhotosPicker(
            config,
            oauth,
            signIn,
            PhotosPickerApi(http, token = { oauth.accessToken() }, refreshToken = { oauth.forceRefresh() }),
            ImportedPhoneMedia(folder.newFolder()),
            BrowserOpener { true },
            marker = marker,
        )
    }

    @Test
    fun `a pick that died with the process comes back as a clear failure, once`() {
        val marker = Marker(PickMarker.LeftBehind("SigningIn", 1_000L))

        val picker = picker(marker, GoogleSignInPort { GoogleSignIn.Done })

        assertEquals(PickerState.Failed("Sign-in didn't finish; tap to try again"), picker.state.value)
        assertNull("the marker is consumed, so the next launch is clean", marker.left)
    }

    @Test
    fun `the failure names the step that did not finish`() {
        fun reasonAfter(phase: String) =
            (
                picker(
                    Marker(PickMarker.LeftBehind(phase, 1L)),
                    GoogleSignInPort { GoogleSignIn.Done }
                ).state.value as PickerState.Failed
                ).reason

        assertEquals("Asking Google Photos didn't finish; tap to try again", reasonAfter("CreatingSession"))
        assertEquals("Choosing in Google Photos didn't finish; tap to try again", reasonAfter("WaitingForPick"))
        assertEquals("Reading your choice didn't finish; tap to try again", reasonAfter("ReadingPicks"))
        assertEquals(
            "Importing didn't finish; tap to try again. Photos already copied are kept",
            reasonAfter("Importing"),
        )
    }

    @Test
    fun `with no marker left the picker starts as it always did`() {
        val picker = picker(Marker(), GoogleSignInPort { GoogleSignIn.Done })

        assertEquals(PickerState.SignedOut, picker.state.value)
    }

    @Test
    fun `a pick that fails normally clears its marker`() = runTest {
        val marker = Marker()
        val picker = picker(marker, GoogleSignInPort { GoogleSignIn.Failed("Google said no") })

        picker.pick()

        assertEquals(listOf("begin Starting", "phase SigningIn", "end"), marker.events)
        assertNull(marker.left)
    }

    @Test
    fun `a cancelled pick clears its marker`() = runTest {
        val marker = Marker()
        val never = CompletableDeferred<GoogleSignIn>()
        val picker = picker(marker, GoogleSignInPort { never.await() })

        val running = launch { picker.pick() }
        advanceUntilIdle()
        running.cancel()
        advanceUntilIdle()

        assertEquals("end", marker.events.last())
        assertNull(marker.left)
        assertEquals(PickerState.Cancelled, picker.state.value)
    }

    @Test
    fun `a second pick refused while one runs leaves the first one's marker alone`() = runTest {
        val marker = Marker()
        val never = CompletableDeferred<GoogleSignIn>()
        val picker = picker(marker, GoogleSignInPort { never.await() })
        val running = launch { picker.pick() }
        advanceUntilIdle()

        picker.pick()

        assertEquals(1, marker.events.count { it.startsWith("begin") })
        assertEquals(0, marker.events.count { it == "end" })
        running.cancel()
        advanceUntilIdle()
    }
}
