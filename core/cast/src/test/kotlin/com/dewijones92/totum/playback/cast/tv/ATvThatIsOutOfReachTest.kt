package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException

/** A guest network lets a phone hear a TV and not reach it. That is said only when it is what was seen. */
class ATvThatIsOutOfReachTest {

    private class Fails(private val how: IOException) : UpnpHttp {
        override fun get(url: String): UpnpAnswer = throw how
        override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer = throw how
    }

    private fun answer(how: IOException) = TvCalls("192.0.2.7", 8766, http = Fails(how)).about() as TvAnswer.Silent

    private fun words(how: IOException, isHeard: Boolean = true) = TotumTvControl.wordsFor(answer(how), isHeard)

    @Test
    fun `a TV that is heard and that nothing gets through to is on a Wi-Fi that keeps devices apart`() {
        listOf(
            NoRouteToHostException("No route to host"),
            SocketTimeoutException("failed to connect to /192.0.2.7 (port 8766) after 6000ms"),
            SocketTimeoutException("Connect timed out"),
        ).forEach { how ->
            assertTrue("$how", answer(how).outOfReach)
            assertTrue("$how", "keeps devices apart" in words(how))
            assertEquals("not heard, only remembered", TotumTvControl.SILENT, words(how, isHeard = false))
        }
    }

    @Test
    fun `a TV that is reached and does not answer is asked to open Totum TV`() {
        listOf(ConnectException("Connection refused"), SocketTimeoutException("Read timed out")).forEach { how ->
            assertFalse("$how", answer(how).outOfReach)
            assertEquals(TotumTvControl.SILENT, words(how))
        }
    }
}
