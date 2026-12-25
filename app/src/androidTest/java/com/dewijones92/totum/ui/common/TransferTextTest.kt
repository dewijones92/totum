package com.dewijones92.totum.ui.common

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPhase
import com.dewijones92.totum.domain.TransferPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferTextTest {

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

    private fun route(from: TransferPlace, to: TransferPlace) =
        transferRoute(resources, Transfer.running(from, to, null))

    @Test
    fun everyRouteSaysWhatIsHappeningFromWhereToWhere() {
        assertEquals("⬇️ Web → 📱 Phone", route(TransferPlace.WEB, TransferPlace.PHONE))
        assertEquals("⬇️ Web → 🏠 Pi", route(TransferPlace.WEB, TransferPlace.PI))
        assertEquals("📥 🏠 Pi → 📱 Phone", route(TransferPlace.PI, TransferPlace.PHONE))
        assertEquals("📤 📱 Phone → 🏠 Pi", route(TransferPlace.PHONE, TransferPlace.PI))
    }

    @Test
    fun everyPairOfPlacesIsWordedAndNoTwoPairsReadAlike() {
        val places = TransferPlace.entries
        val pairs = places.flatMap { from -> places.filter { it != from }.map { from to it } }

        val words = pairs.map { (from, to) -> route(from, to) }

        assertEquals(words.size, words.toSet().size)
        assertTrue(words.none { it.isBlank() })
    }

    @Test
    fun aRunningTransferSaysItsPercentOrThatItIsStarting() {
        assertEquals(
            "⬇️ Web → 📱 Phone · 42%",
            transferText(resources, Transfer.running(TransferPlace.WEB, TransferPlace.PHONE, 42)),
        )
        assertEquals(
            "📤 📱 Phone → 🏠 Pi · starting…",
            transferText(resources, Transfer.running(TransferPlace.PHONE, TransferPlace.PI, null)),
        )
    }

    private fun held(phase: DownloadPhase, bytes: Long? = null) = transferText(
        resources,
        Transfer.running(TransferPlace.WEB, TransferPlace.PHONE, null).copy(hold = phase, bytes = bytes),
    )

    @Test
    fun aHeldDownloadSaysWhatItIsWaitingFor() {
        assertEquals("⬇️ Web → 📱 Phone · 🔍 Looking up the stream…", held(DownloadPhase.LookingUp(0)))
        assertEquals("⬇️ Web → 📱 Phone · ⏳ Waiting for a slot (next up)", held(DownloadPhase.WaitingForSlot(0, 0)))
        assertEquals("⬇️ Web → 📱 Phone · ⏳ Waiting for a slot (2 ahead)", held(DownloadPhase.WaitingForSlot(2, 0)))
        assertEquals("⬇️ Web → 📱 Phone · ⏸️ Waiting for signal", held(DownloadPhase.WaitingForSignal(0, 0)))
        assertEquals("⬇️ Web → 📱 Phone · 📶 Waiting for Wi-Fi", held(DownloadPhase.WaitingForWifi(0, 0)))
    }

    @Test
    fun aDownloadFilledAsItsItemPlaysSaysSoAfterItsPercentage() {
        val playing = Transfer.running(TransferPlace.WEB, TransferPlace.PHONE, 43)
            .copy(hold = DownloadPhase.BehindThePlayer)

        assertEquals("⬇️ Web → 📱 Phone · 43% · 🎧 saved as you play it", transferText(resources, playing))
        assertEquals(
            "⬇️ Web → 📱 Phone · starting… · 🎧 saved as you play it",
            transferText(resources, playing.copy(percent = null)),
        )
    }

    @Test
    fun aHeldDownloadSaysHowMuchItIsKeeping() {
        assertTrue(held(DownloadPhase.WaitingForSignal(0, 2_500_000)).contains("kept"))
        assertTrue(held(DownloadPhase.WaitingForWifi(0, 2_500_000)).contains("kept"))
    }

    @Test
    fun aRetryNamesTheClockTimeItWillTryAtSoTheLineNeverGoesStale() {
        val atMs = System.currentTimeMillis() + 4 * 60_000L
        val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, resources.configuration.locales[0])
            .format(java.util.Date(atMs))

        val text = held(DownloadPhase.RetryingIn(attempt = 1, atMs = atMs, bytesKept = 0))
        val kept = held(DownloadPhase.RetryingIn(attempt = 1, atMs = atMs, bytesKept = 2_500_000))

        assertEquals("⬇️ Web → 📱 Phone · 🔁 Retrying at $clock", text)
        assertTrue(kept, kept.startsWith("⬇️ Web → 📱 Phone · 🔁 Retrying at $clock · ") && kept.endsWith("kept"))
    }

    @Test
    fun aDownloadThatWaitsBecauseYouTubeAskedSaysThatAndWhenItGoesOn() {
        val atMs = System.currentTimeMillis() + 16 * 60_000L
        val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, resources.configuration.locales[0])
            .format(java.util.Date(atMs))
        val told = DownloadPhase.RetryingIn(attempt = 5, atMs = atMs, bytesKept = 0, toldToWait = true)
        val expected = "⬇️ Web → 📱 Phone · ⏳ YouTube asked us to wait · trying again at $clock"

        val kept = held(told.copy(bytesKept = 2_500_000))

        assertEquals(expected, held(told))
        assertTrue(kept, kept.startsWith("$expected · ") && kept.endsWith("kept"))
    }

    @Test
    fun aDownloadOfUnknownSizeSaysHowManyBytesHaveArrived() {
        val text = transferText(
            resources,
            Transfer.running(TransferPlace.WEB, TransferPlace.PHONE, null).copy(bytes = 3_500_000),
        )

        assertTrue(text, text.startsWith("⬇️ Web → 📱 Phone · ⬇️ ") && "received" in text)
    }

    @Test
    fun aWaitingTransferSaysItIsWaitingAndAFailedOneSaysWhy() {
        assertEquals(
            "⏳ ⬇️ Web → 🏠 Pi · waiting",
            transferText(resources, Transfer.waiting(TransferPlace.WEB, TransferPlace.PI)),
        )
        assertEquals(
            "❌ 📥 🏠 Pi → 📱 Phone · failed: the Pi is full",
            transferText(resources, Transfer.failed(TransferPlace.PI, TransferPlace.PHONE, "the Pi is full")),
        )
    }

    @Test
    fun aFailureWithNoReasonStillReadsAsAFailure() {
        val text = transferText(resources, Transfer.failed(TransferPlace.WEB, TransferPlace.PHONE, null))

        assertTrue(text, text.startsWith("❌ ") && "failed" in text)
    }

    @Test
    fun aTitleFollowsTheRouteAfterAMiddleDotNeverAColon() {
        val text = transferTitled(resources, Transfer.running(TransferPlace.WEB, TransferPlace.PI, null), "Peep Show")

        assertEquals("⬇️ Web → 🏠 Pi · Peep Show", text)
        assertFalse(text.contains(":"))
    }

    @Test
    fun sendingToThePiStartsAsATransferOfItsOwnWithNoPercent() {
        val sending = sendingToPi(TransferPlace.PHONE)

        assertEquals(TransferPhase.RUNNING, sending.phase)
        assertEquals(TransferPlace.PI, sending.to)
        assertEquals(null, sending.percent)
    }
}
