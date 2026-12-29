package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Plays
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.Step
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Tried
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.WholeDrawing
import com.dewijones92.totum.ui.common.Fold
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.common.LocalFolds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SendingCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val words = SendingWords(resources)
    private val control = FakePlaybackController().apply { nearbyDeviceFlow.value = TV }
    private val folds = Folds()
    private var sending by mutableStateOf<Sending?>(null)
    private val drawing = WholeDrawing()

    private fun state(of: Sending?) = PlaybackState(
        itemId = MediaItemId("film"),
        title = "A film",
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = 0,
        durationMs = null,
        speed = 1f,
        onCastDevice = true,
        castDeviceName = TV,
        sending = of,
    )

    private fun show(
        what: Sending?,
        whole: Boolean = true,
        width: Dp = 380.dp,
        letters: Float = 1f,
        dark: Boolean = false,
        forAPicture: Boolean = false,
    ) {
        sending = what
        compose.setContent {
            val pxPerDp = if (forAPicture) SHARP else LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(pxPerDp, letters),
                LocalScreenControl provides control,
                LocalFolds provides folds,
            ) {
                TotumTheme(darkTheme = dark) {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            drawing.Of(Modifier.requiredWidth(width)) {
                                CastStrip(state(sending), whole = whole)
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theClosedCardIsOneSentenceThatSaysThePictureFirst() {
        show(playing(), forAPicture = true)

        compose.onNodeWithTag(SENDING_SENTENCE_TAG)
            .assertTextContains("📺 Picture and sound play, only the sound converted, on $TV")
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertDoesNotExist()
        drawing.keep("the-card-closed")
    }

    @Test
    fun aTapOpensItAndItIsStillOpenForTheNextItem() {
        show(playing())

        compose.onNodeWithTag(SENDING_SENTENCE_TAG).performClick()
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertExists()
        assertTrue(Fold.SENDING in folds.open.value)

        sending = playing().copy(itemId = "another", startedAtMs = 5)
        compose.waitForIdle()
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertExists()
    }

    @Test
    fun theMiniPlayerHasTheSentenceAndNothingToOpen() {
        folds.set(Fold.SENDING, true)
        show(playing(), whole = false)

        compose.onNodeWithText("📺 Picture and sound play, only the sound converted, on $TV").assertIsDisplayed()
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertDoesNotExist()
        compose.onNode(hasTestTag(SENDING_SENTENCE_TAG) and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun theStepsAreOneLineOnceItPlaysAndOpenByThemselvesWhenOneHangs() {
        folds.set(Fold.SENDING, true)
        show(playing())
        compose.onNodeWithText("✅ It took 3.2 s until it played").assertExists()
        compose.onNodeWithText("✅ Connected to it: 1.2 s").assertDoesNotExist()

        sending = hanging()
        compose.waitForIdle()
        compose.onNodeWithText("✅ Connected to it: 1.2 s").assertExists()

        compose.onNodeWithTag(SENDING_STEPS_TAG).performClick()
        compose.onNodeWithText("✅ Connected to it: 1.2 s").assertDoesNotExist()
        compose.onNodeWithText("⚠️ One step takes longer than usual").assertExists()
    }

    @Test
    fun aFailureSaysWhyAndWhatCanBeDoneWithoutBeingOpened() {
        show(failed(), forAPicture = true)

        compose.onNodeWithTag(SENDING_SENTENCE_TAG).assertTextContains("❌ It does not play on $TV")
        compose.onNodeWithText(
            "It was refused by $TV. The answer was: “format not supported”. " +
                "👉 It may show a question on its screen. If not, tap the cast button and choose another way.",
        ).assertIsDisplayed()
        drawing.keep("the-card-failed")
    }

    @Test
    fun onANarrowPhoneTheButtonGoesBelowTheSentence() {
        show(short(), width = 320.dp, forAPicture = true)

        assertTrue(buttonTop() >= sentence().bottom)
        drawing.keep("the-card-on-a-narrow-phone")
    }

    @Test
    fun whereThereIsRoomTheButtonStandsBesideAShortSentence() {
        show(short(), width = 400.dp)

        val button = compose.onNodeWithTag(NEARBY_DISCONNECT_TAG).getUnclippedBoundsInRoot()
        assertTrue(button.left >= sentence().right)
        assertTrue(button.top < sentence().bottom)
    }

    @Test
    fun theOpenCardInTheDark() {
        folds.set(Fold.SENDING, true)
        show(converting(), dark = true, forAPicture = true)
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertExists()
        drawing.keep("the-card-open-dark")
    }

    @Test
    fun theOpenCardInTheLight() {
        folds.set(Fold.SENDING, true)
        show(converting(), forAPicture = true)
        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertExists()
        drawing.keep("the-card-open-light")
    }

    @Test
    fun theOpenCardInTheLargestLettersStaysInsideItsPlace() {
        folds.set(Fold.SENDING, true)
        show(converting(), width = 320.dp, letters = 2f, forAPicture = true)

        val strip = compose.onNodeWithTag(CAST_STRIP_TAG).getUnclippedBoundsInRoot()
        val details = compose.onNodeWithTag(SENDING_DETAILS_TAG).getUnclippedBoundsInRoot()
        assertTrue(details.right <= strip.right && details.bottom <= strip.bottom)
        drawing.keep("the-card-open-largest-letters")
    }

    @Test
    fun aTechnicalWordIsExplainedOnlyWhereItComesFirst() {
        val lines = words.parts(converting()).flatMap { it.lines }.joinToString("\n")

        assertEquals(1, Regex.fromLiteral("(the format nearly every TV plays)").findAll(lines).count())
        assertEquals(1, Regex.fromLiteral("(a newer format, which many phones film in)").findAll(lines).count())
        assertTrue(lines, lines.indexOf("H.264 (") < lines.indexOf("H.264 up to"))
    }

    @Test
    fun pausedAndPlayingAreSaidInTheWordsOfTheRestOfTheApp() {
        assertEquals("⏸️ Paused on $TV", words.sentence(playing(), paused = true))
        assertEquals("▶️ Playing on $TV", words.sentence(playing().copy(picture = Part.Unknown)))
    }

    @Test
    fun whatIsNotKnownIsSaidToBeUnknownAndNotGuessed() {
        val lines = words.parts(Sending(itemId = "film", to = Receiver(TV))).flatMap { it.lines }

        assertTrue(lines.toString(), "🖼️ Picture: Totum does not know yet." in lines)
        assertTrue(lines.toString(), "Totum does not know what it can play." in lines)
    }

    @Test
    fun everyReasonHasWordsWithTheNameOfTheDeviceFilledIn() {
        Reason.entries.forEach { reason ->
            val told = words.why(Why(reason), TV, withAdvice = true)
            assertFalse("$reason: $told", told.isBlank() || "%" in told)
        }
    }

    @Test
    fun theCopiedDetailsHoldTheCardAndNoKeyFromAnAnswer() {
        val answer = Why(Reason.REFUSED, "could not open https://films.example/a.mkv?token=abcdef123456")
        val copied = words.allOf(failed().withFailure(answer), nowMs = 20_000, paused = false)

        assertTrue(copied, copied.startsWith("❌ It does not play on $TV"))
        assertTrue(copied, "📦 What is sent" in copied && "✅ Connected to it: 1.2 s" in copied)
        assertFalse(copied, "abcdef123456" in copied)
    }

    @Test
    fun aPictureLeftOutToSaveMobileDataIsSaidInTheSentenceAndNotAgainBelow() {
        val saving = playing().copy(picture = Part.LeftOut(Why(Reason.ON_MOBILE_DATA)))
        assertEquals("📶 Sound only, to save mobile data, on $TV", words.sentence(saving))
        assertTrue(words.saysDataIsSaved(saving, paused = false))
        assertEquals("⏸️ Paused on $TV", words.sentence(saving, paused = true))
        assertFalse(words.saysDataIsSaved(saving, paused = true))
    }

    @Test
    fun aFilmWhoseSurroundSoundWasConvertedSaysSoAndOffersTheOriginal() {
        folds.set(Fold.SENDING, true)
        show(converted(SoundOffer.SEND_THE_ORIGINAL), forAPicture = true)

        compose.onNodeWithText("The surround sound is lost.", substring = true).assertExists()
        compose.onNodeWithTag(SENDING_SOUND_TAG).assertExists()
        drawing.keep("the-card-converted-surround")
    }

    /** At the size it has on a phone: enlarged for a picture, the button stands below the edge of a small screen. */
    @Test
    fun theSoundIsChosenWithATapAlsoOnASmallScreen() {
        folds.set(Fold.SENDING, true)
        show(converted(SoundOffer.SEND_THE_ORIGINAL), width = 320.dp)

        compose.onNodeWithTag(SENDING_SOUND_TAG).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(SoundSent.ORIGINAL), control.nearbySounds)

        sending = converted(SoundOffer.CONVERT_IT)
        compose.waitForIdle()
        compose.onNodeWithTag(SENDING_SOUND_TAG).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(SoundSent.ORIGINAL, SoundSent.CONVERTED), control.nearbySounds)
    }

    @Test
    fun aDeviceThatThisPhoneDoesNotSendToOffersNoSoundChoice() {
        control.nearbyDeviceFlow.value = null
        folds.set(Fold.SENDING, true)
        show(converted(SoundOffer.SEND_THE_ORIGINAL))

        compose.onNodeWithTag(SENDING_DETAILS_TAG).assertExists()
        compose.onNodeWithTag(SENDING_SOUND_TAG).assertDoesNotExist()
    }

    private fun converted(offer: SoundOffer) = playing().copy(
        sound = Part.Sent(Shape("AAC", "MP4"), Made.Converted(Shape("DTS"), Why(Reason.OFTEN_STAYS_SILENT))),
        soundOffer = offer,
    )

    private fun sentence() = compose.onNodeWithTag(SENDING_SENTENCE_TAG).getUnclippedBoundsInRoot()

    private fun buttonTop() = compose.onNodeWithTag(NEARBY_DISCONNECT_TAG).getUnclippedBoundsInRoot().top

    private fun steps(vararg last: Pair<StepKind, StepState>): List<Step> {
        val known = mapOf(
            StepKind.FOUND to StepState.Done(400),
            StepKind.CONNECTED to StepState.Done(1_200),
            *last,
        )
        return (StepKind.OF_THE_DEVICE + StepKind.OF_AN_ITEM).map { Step(it, known[it] ?: StepState.Waiting) }
    }

    private fun playing() = Sending(
        itemId = "film",
        to = Receiver(TV, SendWay.DLNA, model = "A model", plays = Plays.KnownForTheModel("A model", SHAPES)),
        steps = steps(
            StepKind.MADE_READY to StepState.Done(900),
            StepKind.ASKED_TO_PLAY to StepState.Done(600),
            StepKind.FETCHES_PICTURE to StepState.Done(300),
            StepKind.FETCHES_SOUND to StepState.Done(300),
            StepKind.PLAYING to StepState.Done(500),
        ),
        picture = Part.Sent(Shape("AVC", "MP4", 1080), Made.AsItIs),
        sound = Part.Sent(Shape("AAC", "MP4"), Made.Converted(Shape(), Why(Reason.NEARLY_EVERY_DEVICE_PLAYS_IT))),
        from = ComesFrom.PHONE,
        playedAfterMs = 3_200,
    )

    private fun short() = playing().copy(steps = steps(StepKind.PLAYING to StepState.Done()), picture = Part.NotThere)

    private fun hanging() = playing().copy(
        steps = steps(
            StepKind.MADE_READY to StepState.Done(900),
            StepKind.FETCHES_SOUND to StepState.Hangs(startedAtMs = 0, usuallyMs = 2_000),
        ),
        playedAfterMs = null,
    )

    private fun failed() = playing().withFailure(Why(Reason.REFUSED, "format not supported"))

    private fun Sending.withFailure(why: Why) = copy(
        steps = steps(
            StepKind.MADE_READY to StepState.Done(900),
            StepKind.ASKED_TO_PLAY to StepState.Failed(why, afterMs = 3_000),
        ),
        playedAfterMs = null,
    )

    private fun converting() = playing().copy(
        steps = steps(StepKind.MADE_READY to StepState.Going(System.currentTimeMillis(), percent = 40)),
        picture = Part.Sent(
            Shape("AVC", "MP4", 1080),
            Made.Converted(Shape("HEVC", "MP4", 1080), Why(Reason.CANNOT_PLAY_THIS_FORMAT)),
        ),
        fetched = Fetched(bytes = 48_000_000, bitsPerSecond = 22_000_000),
        tried = listOf(
            Tried(Part.Sent(Shape("HEVC", "MP4", 1080), Made.AsItIs), why = Why(Reason.DID_NOT_START), afterMs = 3_000),
        ),
        without = listOf(Without(Extra.SPEED, Why(Reason.REFUSED))),
        playedAfterMs = null,
    )

    private companion object {
        const val TV = "A test TV"
        const val SHARP = 2f
        val SHAPES = listOf(Shape("AVC", height = 1080))
    }
}
