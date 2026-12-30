package com.dewijones92.totum.kids

import android.provider.Settings
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.kids.Grows
import com.dewijones92.totum.ui.kids.KIDS_BOX_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FLAG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRIEND_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_THING_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import com.dewijones92.totum.ui.kids.KidsGames
import com.dewijones92.totum.ui.kids.LocalDriver
import com.dewijones92.totum.ui.kids.Practice
import com.dewijones92.totum.ui.kids.Travels
import com.dewijones92.totum.ui.kids.Weather
import com.dewijones92.totum.ui.kids.WithAWayOut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.random.Random

internal fun Voyage.pastTheLessons(): Voyage = copy(lesson = null, told = Chapter.entries.toSet())

internal fun KidsCorner.pastTheLessons() = keep(voyage().pastTheLessons())

internal class KidsGamesShown(private val compose: ComposeContentTestRule) {
    val voice = SilentKidsVoice()
    var timed: TimedKidsVoice? = null
    private val spoken: KidsVoice get() = timed ?: voice
    var view: View? = null
        private set
    private var pxPerDp = 1f
    private var held by mutableStateOf(DpSize.Zero)
    var settings by mutableStateOf(KidsSettings())
    var voyage = Voyage()
        private set
    private var travels: Travels? = null
    private var practice: Practice? = null
    val misses: Int get() = practice?.misses ?: 0
    var notPinned = false
    val heard: Int get() = voice.said.size + voice.before.size + voice.squeaks
    var progress = Progress()
    var known = Guide.KNOWN
    var hurried = false
    internal val pace = Pace()
    var owner: LifecycleOwner? = null
    var pressedInstead: ((String) -> Unit)? = null
    var whileItStays: () -> Unit = {}
    val did = mutableListOf<Act>()
    val guided = mutableListOf<Act>()
    var endsInMs: Long? = null
    var barsDp by mutableStateOf<Int?>(null)
    var unlocks = 0
        private set

    val listening = ListenRound(
        Language.WELSH,
        listOf("dog", "train", "dinosaur", "duck", "cat", "tractor").map(::picture),
    )

    val finding = FindRound(
        Language.WELSH,
        listOf(
            Question(picture("train"), listOf("dog", "egg", "cat").map(::picture), place = 0),
            Question(picture("dinosaur"), listOf("dog", "egg", "cat").map(::picture), place = 1),
        ),
    )

    fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }

    fun clip(id: String) = Clip(WordId(id), Language.WELSH)

    fun showTheVoyage(
        from: Voyage,
        widthDp: Int = 360,
        heightDp: Int = 800,
        letters: Float = 1f,
        dark: Boolean = false,
        driver: DriverSeen = DriverSeen(),
        settings: KidsSettings = KidsSettings(),
        fromTheVeryStart: Boolean = false,
        rides: Boolean = false,
    ) {
        voyage = if (fromTheVeryStart) from else from.pastTheLessons()
        val grows = Grows({ progress }, settings.languages) { progress = it(progress) }
        travels = Travels(voyage, settings, spoken, recorded = emptySet(), grows) { voyage = it }
        travels?.roads = { voyage -> if (rides) Ride.of(voyage) else null }
        show(first = null, widthDp, heightDp, letters, dark, driver = driver, settings = settings)
    }

    fun show(
        first: Round?,
        widthDp: Int = 360,
        heightDp: Int = 800,
        letters: Float = 1f,
        dark: Boolean = false,
        weather: Weather = Weather.SUN,
        driver: DriverSeen = DriverSeen(),
        settings: KidsSettings = KidsSettings(),
    ) {
        turn(widthDp, heightDp)
        this.settings = settings
        compose.setContent {
            Phone(held.width.value.toInt(), letters, dark) {
                CompositionLocalProvider(LocalDriver provides driver) {
                    key(this.settings) { Games(first, held, weather, this.settings) }
                }
            }
        }
    }

    fun turn(widthDp: Int, heightDp: Int) {
        held = DpSize(widthDp.dp, heightDp.dp)
    }

    fun showFour(dark: Boolean, each: List<Pair<Round?, Weather>>) = compose.setContent {
        val small = DpSize(SMALL_WIDTH.dp, SMALL_HEIGHT.dp)
        Phone(widthDp = 2 * SMALL_WIDTH, letters = 1f, dark) {
            Column {
                each.chunked(2).forEach { two ->
                    Row { two.forEach { (first, weather) -> Games(first, small, weather) } }
                }
            }
        }
    }

    @Composable
    private fun Phone(widthDp: Int, letters: Float, dark: Boolean, content: @Composable () -> Unit) {
        view = LocalView.current
        pxPerDp = LocalWindowInfo.current.containerSize.width / widthDp.toFloat()
        val phone = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp, letters)) {
                TotumTheme(darkTheme = dark, content = content)
            }
        }
        val asked = barsDp?.let { (it * pxPerDp).toInt() }
        val bar = when {
            asked != null -> Insets.of(0, asked, 0, asked)
            widthDp >= TABLET_WIDTH -> Insets.of(0, (TABLET_BAR * pxPerDp).toInt(), 0, 0)
            else -> return phone()
        }
        val edges = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), bar).build()
        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(edges)) { phone() }
    }

    @Composable
    private fun Games(first: Round?, size: DpSize, weather: Weather, settings: KidsSettings = KidsSettings()) =
        Surface(Modifier.size(size)) {
            val games = @Composable {
                val rounds = Rounds(settings, Random(1), progress = { progress })
                timed?.let { voice -> LaunchedEffect(voice) { voice.speaks() } }
                KidsGames(
                    rounds,
                    spoken,
                    first,
                    weather,
                    firstToPass = 0,
                    travels = travels,
                    endsInMs = { endsInMs },
                    practice = remember { practices() },
                    pace = pace,
                )
            }
            CompositionLocalProvider(LocalLifecycleOwner provides (owner ?: LocalLifecycleOwner.current)) {
                if (notPinned) WithAWayOut(pinned = false, onUnlock = { unlocks++ }, games) else games()
            }
        }

    private fun practices() = Practice(
        known = {
            guided += it
            known
        },
        did = { did += it },
    ).also { practice = it }

    fun sizeOf(stop: Stop): Step = progress.sizeIn(stop, settings.languages)

    fun tap(spot: Int) {
        compose.onNodeWithTag("$KIDS_CARD_TAG$spot").performClick()
        compose.waitForIdle()
    }

    fun touch(tag: String) {
        if (!hurried) untilItIsQuiet()
        pressedInstead?.let { return it(tag) }
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    fun stillThere(tag: String): Boolean = shown(tag, inside = true).isNotEmpty()

    val ride: Ride? get() = travels?.ride

    fun rides() {
        checkNotNull(travels).roads = { Ride.of(it) }
    }

    fun untilItEnds() {
        untilItStaysToPlayWith()
        if (stillThere(KIDS_GO_ON_TAG)) {
            whileItStays()
            touch(KIDS_GO_ON_TAG)
        }
        until { !stillThere(KIDS_HOME_TAG) }
    }

    fun untilItStaysToPlayWith() = until { stillThere(KIDS_GO_ON_TAG) || !stillThere(KIDS_HOME_TAG) }

    fun untilItIsQuiet() = until { !voice.sounding.value }

    fun assertSays(word: String) {
        fun last() = voice.said.lastOrNull().orEmpty().map { it.word.value }
        until(SAYS_WITHIN_MS) { last() == listOf(word) }
        assertEquals(listOf(word), last())
    }

    fun until(atMostMs: Long = AT_MOST_MS, so: () -> Boolean) {
        var passed = 0L
        while (passed < atMostMs && !so()) {
            pass(A_WHILE_MS)
            passed += A_WHILE_MS
        }
    }

    fun moods(): List<String> = Breadcrumbs.snapshot()
        .filter { it.tag == KidsCorner.TAG && it.message.startsWith(MANGO) }
        .map { it.message.removePrefix(MANGO) }

    fun stops(): List<Float> = sidesOf(KIDS_STOP_TAG)

    fun things(): List<Float> = sidesOf(KIDS_THING_TAG)

    fun cards(): List<Float> = sidesOf(KIDS_CARD_TAG)

    fun friends(): List<Float> = sidesOf(KIDS_FRIEND_TAG)

    fun flags(): List<Float> = sidesOf(KIDS_FLAG_TAG)

    fun flagsOverPlaces(): List<String> {
        val places = shown(KIDS_STOP_TAG) + shown(KIDS_WORLD_TAG)
        return shown(KIDS_FLAG_TAG).flatMap { flag ->
            val at = flag.boundsInRoot.deflate(A_PIXEL)
            places.filter { at.overlaps(it.boundsInRoot) }.map {
                fun told(node: SemanticsNode) = "${node.config[SemanticsProperties.TestTag]} ${node.boundsInRoot}"
                "${told(flag)} lies over ${told(it)}"
            }
        }
    }

    fun signsOnPlaces(): List<String> {
        val places = shown(KIDS_STOP_TAG)
        return (shown(KIDS_WORLD_TAG) + shown(KIDS_TO_THE_ALBUM_TAG) + shown(KIDS_BOX_TAG)).flatMap { sign ->
            val at = sign.boundsInRoot
            places.filter {
                val place = it.boundsInRoot
                (at.center - place.center).getDistance() < at.width / 2 + place.width / 4
            }.map { "${sign.config[SemanticsProperties.TestTag]} lies on ${it.config[SemanticsProperties.TestTag]}" }
        }
    }

    fun sidesOf(tag: String): List<Float> = shown(tag).map { minOf(it.size.width, it.size.height) / pxPerDp }

    fun shown(tag: String, inside: Boolean = false): List<SemanticsNode> = compose.onAllNodes(
        SemanticsMatcher("is a $tag") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(tag) == true
        },
        useUnmergedTree = inside,
    ).fetchSemanticsNodes()

    fun assertBigEnough(count: Int, sides: List<Float> = cards()) {
        assertEquals(count, sides.size)
        val smallest = minOf(SMALLEST_DP, TOUCHED_DP - A_PIXEL / pxPerDp)
        sides.forEach { assertTrue("one is only $it dp, a pixel here is ${1 / pxPerDp} dp", it >= smallest) }
    }

    fun withAnimations(on: Boolean, check: () -> Unit) {
        val settings = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        fun scale() = Settings.Global.getFloat(settings, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        fun change(to: Float) {
            PhoneInHand.shell("settings put global ${Settings.Global.ANIMATOR_DURATION_SCALE} $to")
            compose.waitUntil(SETTINGS_WITHIN_MS) { scale() == to }
        }
        val before = scale()
        change(to = if (on) 1f else 0f)
        try {
            check()
        } finally {
            compose.mainClock.autoAdvance = true
            change(to = before)
        }
    }

    companion object {
        const val ROUND_ENDS_MS = 9_000L
        private const val MANGO = "Mango: "
        private const val TOUCHED_DP = 64f
        private const val A_WHILE_MS = 300L
        private const val AT_MOST_MS = 30_000L
        private const val SAYS_WITHIN_MS = 1_500L
        private const val SMALLEST_DP = 63.5f
        private const val A_PIXEL = 1.01f
        private const val SETTINGS_WITHIN_MS = 5_000L
        private const val SMALL_WIDTH = 360
        private const val TABLET_WIDTH = 1_000
        private const val TABLET_BAR = 24
        private const val SMALL_HEIGHT = 780
    }
}
