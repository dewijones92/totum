package com.dewijones92.totum.ownvoice

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.NobodyElseSounds
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.openThePageAt
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_CHECK_TAG
import com.dewijones92.totum.ui.kids.KIDS_DELETE_ALL_TAG
import com.dewijones92.totum.ui.kids.KIDS_DELETE_ALL_YES_TAG
import com.dewijones92.totum.ui.kids.KIDS_DELETE_OWN_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEEP_TAG
import com.dewijones92.totum.ui.kids.KIDS_LEAVE_OUT_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAIR_TAG
import com.dewijones92.totum.ui.kids.KIDS_RECORD_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.PageGroup
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OwnVoiceOnThePageTest {
    @get:Rule(order = 0)
    val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val dog = Clip(WordId("dog"), Language.WELSH)
    private val ear = Clip(WordId("ear"), Language.ENGLISH)
    private val lock = KidLock()
    private val alarm = MutableStateFlow(false)
    private val scope = MainScope()
    private val microphone = StandInMicrophone()
    private val own by lazy {
        OwnVoice(OwnRecordings(temp.root), microphone, NobodyElseSounds, lock.locked, alarm, scope)
    }
    private val container by lazy { FakeAppContainer(kidLock = lock, ownVoice = own) }
    private val said get() = (container.kidsCorner.voice as SilentKidsVoice).said

    @After
    fun stop() = scope.cancel()

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(letters: Float = 1f, heightDp: Int = 640, widthDp: Int = WIDTH_DP) {
        thePage(letters, heightDp, widthDp)
        compose.openThePageAt(PageGroup.WORDS)
    }

    private fun thePage(letters: Float, heightDp: Int, widthDp: Int) = compose.setContent {
        val pxPerDp = LocalWindowInfo.current.containerSize.width / widthDp.toFloat()
        CompositionLocalProvider(
            LocalDensity provides Density(pxPerDp, letters),
            LocalActivity provides null,
            LocalActivityResultRegistryOwner provides SaysNo(),
        ) {
            TotumTheme(darkTheme = false) {
                Surface(Modifier.size(widthDp.dp, heightDp.dp)) { Box { KidsCornerScreen(container, onBack = {}) } }
            }
        }
    }

    private class SaysNo : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, false)
            }
        }
    }

    private fun scrollTo(tag: String) = compose.onNodeWithTag(KIDS_PAGE_TAG)
        .performScrollToNode(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag))

    private fun touch(tag: String) {
        scrollTo(tag)
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun startRecording(clip: Clip) {
        touch("$KIDS_RECORD_TAG${clip.key}")
        assertEquals(OwnVoiceStep.Recording(clip), own.step.value)
    }

    private fun record(clip: Clip) {
        startRecording(clip)
        touch("$KIDS_RECORD_TAG${clip.key}")
        compose.waitUntil(WITHIN_MS) { own.step.value == OwnVoiceStep.Waiting(clip) }
        scrollTo(KIDS_KEEP_TAG)
    }

    private fun atTheChoiceOfGrandparents(picture: String) {
        val pair = "${KIDS_PAIR_TAG}zh-ama"
        scrollTo(pair)
        compose.onNodeWithTag(pair).assertIsNotSelected()
        val silent = text(R.string.kids_grandparents_silent).replace("%1\$s", "阿嬤")
        compose.onNodeWithText(silent).assertExists()
        TestShots.take(picture)
    }

    @Test
    fun aGrandparentWithoutASoundIsRecordedAtTheChoiceItself() {
        show()
        atTheChoiceOfGrandparents("kids-grandparents")
        val ama = Clip(WordId("grandma-ama"), Language.MANDARIN)
        compose.onNodeWithTag("$KIDS_RECORD_TAG${ama.key}").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(OwnVoiceStep.Recording(ama), own.step.value)
    }

    @Test
    fun theChoiceOfGrandparentsInTheLargestLetters() {
        show(letters = 2f)
        atTheChoiceOfGrandparents("kids-grandparents-largest-letters")
    }

    @Test
    fun theChoiceOfGrandparentsOnATablet() {
        show(widthDp = 1280, heightDp = 800)
        atTheChoiceOfGrandparents("kids-grandparents-tablet")
    }

    @Test
    fun aWordIsSaidHeardKeptAndDeleted() {
        show()
        scrollTo("${KIDS_CHECK_TAG}cy")
        compose.onNodeWithText(text(R.string.kids_own_detail)).assertExists()
        scrollTo("$KIDS_RECORD_TAG${dog.key}")
        TestShots.take("recorded-word-before")
        startRecording(dog)
        TestShots.take("recorded-word-during")
        touch("$KIDS_RECORD_TAG${dog.key}")
        compose.waitUntil(WITHIN_MS) { own.step.value == OwnVoiceStep.Waiting(dog) }
        scrollTo(KIDS_KEEP_TAG)
        TestShots.take("recorded-word-waiting")
        compose.onNodeWithContentDescription("Play ci").performClick()
        assertEquals(listOf(listOf(dog)), said)
        touch(KIDS_KEEP_TAG)
        assertEquals(setOf(dog), own.kept.value)
        scrollTo("$KIDS_DELETE_OWN_TAG${dog.key}")
        compose.onNodeWithText(text(R.string.kids_own_kept)).assertIsDisplayed()
        TestShots.take("recorded-word-kept")
        touch("$KIDS_DELETE_OWN_TAG${dog.key}")
        assertEquals(emptySet<Clip>(), own.kept.value)
        compose.onNodeWithTag("$KIDS_LEAVE_OUT_TAG${dog.key}").assertIsDisplayed()
    }

    @Test
    fun atTheLargestLettersEveryStepCanBeReadAndTouched() {
        show(letters = 2f)
        scrollTo("$KIDS_LEAVE_OUT_TAG${dog.key}")
        TestShots.take("recorded-word-before-largest-letters")
        startRecording(dog)
        TestShots.take("recorded-word-during-largest-letters")
        touch("$KIDS_RECORD_TAG${dog.key}")
        compose.waitUntil(WITHIN_MS) { own.step.value == OwnVoiceStep.Waiting(dog) }
        scrollTo(KIDS_KEEP_TAG)
        TestShots.take("recorded-word-waiting-largest-letters")
        touch(KIDS_KEEP_TAG)
        scrollTo("$KIDS_DELETE_OWN_TAG${dog.key}")
        TestShots.take("recorded-word-kept-largest-letters")
    }

    @Test
    fun aWordWithoutAVoiceGetsOneAndDeletingAllAsksFirst() {
        show()
        touch("${KIDS_CHECK_TAG}en")
        record(ear)
        touch(KIDS_KEEP_TAG)
        assertEquals(setOf(ear), own.kept.value)
        touch(KIDS_DELETE_ALL_TAG)
        assertEquals("it asks first", setOf(ear), own.kept.value)
        TestShots.take("recorded-word-delete-all")
        compose.onNodeWithTag(KIDS_DELETE_ALL_YES_TAG).performClick()
        compose.waitForIdle()
        assertEquals(emptySet<Clip>(), own.kept.value)
    }

    @Test
    fun aRecordingThatWaitsIsNamedAtTheOtherWord() {
        show()
        record(dog)
        touch("${KIDS_CHECK_TAG}en")
        touch("$KIDS_RECORD_TAG${ear.key}")
        assertEquals(OwnVoiceStep.Waiting(dog, alsoAskedFor = ear), own.step.value)
        compose.onNodeWithText(text(R.string.kids_voice_not_sure)).assertExists()
        val words = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.kids_own_first_the_other, "ci", Language.WELSH.ownName)
        compose.onNodeWithText(words).assertExists()
        TestShots.take("recorded-word-another-waits")
    }

    @Test
    fun whenTheMicrophoneIsDeclinedThePageSaysSoAndTheRestWorks() {
        microphone.allowed = false
        show()
        touch("$KIDS_RECORD_TAG${dog.key}")
        compose.onNodeWithText(text(R.string.kids_own_not_allowed)).assertExists()
        TestShots.take("recorded-word-declined")
        compose.onNodeWithContentDescription("Play ci").performClick()
        assertEquals(listOf(listOf(dog)), said)
    }

    @Test
    fun theLockEndsARecordingAndThePagePlaysNothing() {
        show()
        startRecording(dog)
        compose.runOnIdle { container.kidsCorner.start("test") }
        compose.waitUntil(WITHIN_MS) { own.step.value == OwnVoiceStep.Stopped(dog, WhyStopped.LOCKED) }
        compose.runOnIdle { container.kidsCorner.hear(dog) }
        assertEquals(emptyList<List<Clip>>(), said)
        assertEquals(emptyList<String>(), temp.root.list().orEmpty().toList())
    }

    private companion object {
        const val WIDTH_DP = 360
        const val WITHIN_MS = 10_000L
    }
}
