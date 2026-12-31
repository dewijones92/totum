package com.dewijones92.totum.tv

import android.graphics.Rect
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay.Part
import com.dewijones92.totum.playback.cast.control.CannotPlay.Why
import com.dewijones92.totum.playback.cast.tv.KnownPhone
import com.dewijones92.totum.playback.cast.tv.TvAtHome
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.TvStay
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class TheScreensFitTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun whereIs(words: String): Rect? = everything()
        .firstOrNull { it.isVisibleToUser && it.text?.contains(words) == true }
        ?.let { node -> Rect().also(node::getBoundsInScreen) }

    private fun isWhole(words: String): Boolean {
        val screen = instrumentation.targetContext.resources.displayMetrics.heightPixels
        return whereIs(words)?.let { it.top > 0 && it.bottom < screen } == true
    }

    private fun theRemoteMoves(name: String, buttons: List<String>) {
        if (buttons.isEmpty()) return assertEquals("nothing to choose on $name", emptyList<String>(), chosen())
        eventually("only \"${buttons.first()}\" is chosen at the start of $name") { isChosen(buttons.first()) }
        buttons.drop(1).forEach { next ->
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            eventually("then only \"$next\" is chosen, and whole, on $name") { isChosen(next) && isWhole(next) }
            shot("$name-next-button")
        }
    }

    private fun ActivityScenario<TvActivity>.shows(
        name: String,
        words: List<String>,
        buttons: List<String> = emptyList(),
        content: @Composable (TvHome) -> Unit,
    ) {
        onActivity { activity ->
            val home = (activity.application as TvApp).home
            activity.setContent { TotumTheme(darkTheme = true) { key(name) { content(home) } } }
        }
        shot(name)
        words.forEach {
            eventually("\"$it\" is on the screen of $name") { whereIs(it) != null }
            assertTrue("\"$it\" at ${whereIs(it)} is whole on $name", isWhole(it))
        }
        theRemoteMoves(name, buttons)
    }

    private fun ActivityScenario<TvActivity>.waits(name: String, face: TvFace.Waiting, network: TvNetwork) =
        shows(name, WAITING + SETTINGS, listOf(SETTINGS)) { Screen(it, face, network) }

    @Composable
    private fun Screen(home: TvHome, face: TvFace, network: TvNetwork = TvNetwork.THERE) =
        TvScreen(face, null, network, 0L, 0L, home.ready, home.others, {}, {}, {}, {}, { _, _ -> })

    private fun ActivityScenario<TvActivity>.fails(
        name: String,
        why: TvFailure,
        words: String,
        another: Boolean = false,
    ) = shows(name, listOf(words, "From $LONG_PHONE")) {
        val now = TvPlayerNow(failure = why)
        val title = "A film made for this test"
        val from = if (another) TvFrom.ANOTHER_APP else TvFrom.PHONE
        Screen(it, TvFace.Playing(LONG_PHONE, title, "Totum", now, from = from))
    }

    private fun ActivityScenario<TvActivity>.misses(name: String, part: Part, why: Why, kind: String, words: String) =
        shows(name, listOf(words, "From $LONG_PHONE")) {
            val now = TvPlayerNow(playing = true, durationMs = 60_000L, cannot = listOf(CannotPlay(part, why, kind)))
            Screen(it, TvFace.Playing(LONG_PHONE, "A film made for this test", "Totum", now, from = TvFrom.ANOTHER_APP))
        }

    private fun ActivityScenario<TvActivity>.settings(name: String) {
        val others = (instrumentation.targetContext.applicationContext as TvApp).home.others
        val senders = listOf(Sender("10.0.0.5", "A laptop"), Sender("10.0.0.6", LONG_PHONE))
        try {
            senders.forEach(others::allow)
            val switches = listOf("Always ready", "Other apps may send")
            val over = SimpleDateFormat("EEE h:mm", Locale.US).format(VISIT_IS_OVER_MS)
            val phones = listOf("Forget A phone", "a visit, over by itself on $over")
            val buttons = switches + "Forget everything here" + phones + listOf("A laptop", "10.0.0.6", "Back")
            shows(name, switches + SETTINGS, buttons) {
                Settings(PHONES, it.ready, it.others, {}, {}, {}, {})
            }
        } finally {
            senders.forEach { others.forget(it.address) }
        }
    }

    private fun everyScreen(size: String) = ActivityScenario.launch(TvActivity::class.java).use { tv ->
        tv.waits("tv-waiting-always-ready$size", TvFace.Waiting("Living room", PHONES), TvNetwork.THERE)
        tv.waits("tv-waiting-everything$size", TvFace.Waiting(LONG, PHONES, LONG_PHONE), TvNetwork.THERE)
        tv.waits("tv-waiting-everything-chinese$size", TvFace.Waiting(CHINESE, PHONES, CHINESE), TvNetwork.THERE)
        tv.waits("tv-waiting-long-name$size", TvFace.Waiting(LONG, PHONES), TvNetwork.THERE)
        TvAtHome.entries.forEach {
            val face = TvFace.Waiting(LONG, PHONES, LONG_PHONE, it)
            tv.waits("tv-waiting-home-${it.name.lowercase()}$size", face, TvNetwork.THERE)
        }
        tv.waits("tv-waiting-not-heard$size", TvFace.Waiting(LONG, PHONES), TvNetwork.NOT_HEARD)
        val answers = listOf("Open that page", "Not now")
        tv.shows("tv-ask$size", answers + "May Totum TV open by itself", answers) {
            Ask(TvAsk.OPEN_THE_PAGE, it.ready)
        }
        val seen = listOf("All right")
        val noPage = seen + "does not let apps open by themselves"
        tv.shows("tv-ask-no-page$size", noPage, seen) {
            Ask(TvAsk.THERE_IS_NO_PAGE, it.ready)
        }
        tv.settings("tv-settings$size")
        val asked = listOf("Not now", "Allow")
        tv.shows("tv-asks$size", asked + "$LONG_PHONE wants to play on this TV" + "10.0.0.5", asked) {
            Screen(it, TvFace.Asking(Sender("10.0.0.5", LONG_PHONE)))
        }
        val picture = TvFailure(TvFailure.Kind.PICTURE, "HEVC 10-bit 2160p")
        tv.fails("tv-cannot-show$size", picture, "It has no decoder for HEVC 10-bit 2160p")
        tv.fails("tv-cannot-reach$size", TvFailure(TvFailure.Kind.NOT_REACHED), "The phone did not answer")
        val photo = TvFailure(TvFailure.Kind.NOT_TAKEN, "a photo")
        tv.fails("tv-cannot-take$size", photo, "only films and sound", another = true)
        tv.fails("tv-protected$size", TvFailure(TvFailure.Kind.PROTECTED), "It is protected", another = true)
        tv.misses("tv-no-picture$size", Part.PICTURE, Why.NO_DECODER, "video/av01", "this TV cannot show AV1")
        tv.misses("tv-no-sound$size", Part.SOUND, Why.STOPPED, "audio/ac4", "this TV cannot play AC-4")
        tv.misses("tv-too-slow$size", Part.PICTURE, Why.TOO_SLOW, "video/hevc", "too slow for this picture")
    }

    @Test
    fun inOrdinaryLetters() = everyScreen("")

    @Test
    fun inTheLargestLetters() = withTheLargestLetters { everyScreen("-largest-letters") }

    @Test
    fun alwaysReadyIsSwitchedOffOnlyByASecondPress() = ActivityScenario.launch(TvActivity::class.java).use { tv ->
        val ready = (instrumentation.targetContext.applicationContext as TvApp).home.ready
        fun ok() = instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        onMain { if (!ready.wanted) ready.turn() }
        tv.shows("tv-switch-on", listOf(SETTINGS), listOf("ready: on")) {
            Settings(PHONES, it.ready, it.others, {}, {}, {}, {})
        }

        ok()
        eventually("one press only asks") { isChosen("Press again to switch it off") }
        assertTrue("it is still on", ready.wanted)
        shot("tv-switch-sure")

        ok()
        eventually("the second switches it off") { !ready.wanted && isChosen("ready: off") }
        ok()
        eventually("and one press switches it on") { ready.wanted && isChosen("ready: on") }
    }

    @Test
    fun aQuestionAboutAnotherDeviceStartsAtNotNowAgain() = ActivityScenario.launch(TvActivity::class.java).use { tv ->
        val asked = mutableStateOf(Sender("10.0.0.5", "A laptop"))
        tv.shows("tv-asks-one", listOf("A laptop wants to play"), listOf("Not now", "Allow")) {
            Screen(it, TvFace.Asking(asked.value))
        }

        onMain { asked.value = Sender("10.0.0.6", "A tablet") }

        eventually("the other device is asked about") { whereIs("A tablet wants to play") != null }
        eventually("\"Not now\" is chosen again") { isChosen("Not now") }
    }

    @Test
    fun theRemoteOpensTheSettingsAndBackLeavesThem() = ActivityScenario.launch(TvActivity::class.java).use { tv ->
        tv.waits("tv-settings-closed", TvFace.Waiting("Living room"), TvNetwork.THERE)

        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        eventually("the settings are open") { isChosen("Always ready") }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

        eventually("they are closed") { isChosen(SETTINGS) }
    }

    private companion object {
        val WAITING = listOf("Ready for your phone")
        const val SETTINGS = "Settings"
        const val LONG = "The big television in the living room upstairs, beside the window"
        const val LONG_PHONE = "The telephone with the longest name of all"
        const val VISIT_IS_OVER_MS = 1_798_592_700_000L
        val PHONES = listOf(
            KnownPhone("a", "A phone", TvStay.Mine),
            KnownPhone("b", LONG_PHONE, TvStay.Visit(VISIT_IS_OVER_MS)),
        )
        const val CHINESE = "樓上客廳窗戶旁邊那台最大的電視機樓上客廳窗戶旁邊那台最大的電視機"
    }
}
