package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.data.words.WordsAnswer
import com.dewijones92.totum.data.words.fake.InMemoryWordsChoices
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.karaoke.SungPart
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.waitForNode
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** All words here are made up. */
class TheWordsFollowTheSongTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val asked = mutableListOf<SeekAsk>()
    private var positionMs by mutableLongStateOf(0)

    private val song = MediaItem(
        id = MediaItemId("phone:audio:7.abc"),
        sourceId = SourceId("s"),
        title = "Made Up Song",
        publishedAt = null,
        duration = 200.seconds,
        author = "Nobody",
        contentKind = MediaContentKind.MUSIC,
    )

    private fun words(id: Long, album: String, vararg lines: String, lengthMs: Long = SONG_MS) = SongWords(
        id = id,
        title = "Made Up Song",
        artist = "Nobody",
        album = album,
        lengthMs = lengthMs,
        lines = lines.mapIndexed { i, line -> Cue(i * LINE_MS, (i + 1) * LINE_MS, line) },
        plain = null,
    )

    private val lamps =
        words(1, "Lamps", "six blue lamps are by the door", "the cat has put them on the floor", "la la la")
    private val boats = words(2, "Boats", "my hat is made of soup and string", "it does not do a single thing")

    private fun open(all: List<SongWords>, letters: Float) {
        val finder = SongWordsFinder({ WordsAnswer.Found(all) }, InMemoryWordsChoices())
        open(LyricsLoader(song, FakeYouTubeMusicCatalogue(), finder), letters)
    }

    private fun open(source: LyricsSource, letters: Float = 1f) {
        compose.setContent {
            val links = remember { PlayerLinks(itemId = song.id, lyrics = source) }
            CompositionLocalProvider(
                LocalPlayerLinks provides links,
                LocalDensity provides Density(LocalDensity.current.density, letters),
            ) {
                TotumTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        LyricsSection(playing(positionMs), onSeekTo = { asked += it })
                    }
                }
            }
        }
        compose.onNodeWithText(text(R.string.lyrics_show)).performClick()
    }

    private fun show(letters: Float = 1f) {
        open(listOf(lamps, boats), letters)
        compose.waitForNode(hasText(lamps.lines.first().text), WAIT_MS)
    }

    private fun playing(at: Long) = PlaybackState(
        itemId = song.id,
        title = song.title,
        artist = song.author,
        artworkUrl = null,
        isPlaying = false,
        positionMs = at,
        durationMs = SONG_MS,
        speed = 1f,
    )

    private fun text(id: Int, vararg with: Any) = context.getString(id, *with)

    @Test
    fun theLineThatIsSungIsMarkedAndATapGoesToALine() {
        show()
        compose.onNodeWithText(lamps.lines[0].text).assertIsSelected()

        compose.runOnIdle { positionMs = LINE_MS + 50 }

        compose.waitForNode(hasText(lamps.lines[1].text).and(isSelected()), WAIT_MS)
        compose.onNodeWithText(lamps.lines[0].text).assertIsNotSelected()
        TestShots.take("words-follow-the-song")

        compose.onNodeWithText(lamps.lines[2].text).performClick()
        compose.runOnIdle { assertEquals(listOf(2 * LINE_MS), asked.map { it.toMs }) }
    }

    @Test
    fun wordsThatComeTooSoonAreMovedAndATapGoesWhereTheyAreNow() {
        positionMs = LINE_MS + 50
        show()
        compose.waitForNode(hasText(lamps.lines[1].text).and(isSelected()), WAIT_MS)

        compose.onNodeWithText(text(R.string.lyrics_later)).performScrollTo().performClick()

        compose.waitForNode(hasText(lamps.lines[0].text).and(isSelected()), WAIT_MS)
        compose.onNodeWithText(text(R.string.lyrics_nudged_later, "0.1")).performScrollTo()
        compose.onNodeWithText(lamps.lines[1].text).performClick()
        compose.runOnIdle { assertEquals(listOf(LINE_MS + 100), asked.map { it.toMs }) }
    }

    /** The list was opened during the film, and then Listen was tapped. */
    @Test
    fun theOpenListOfAPagesSongFollowsASwitchToTheSound() {
        val startsAt = MutableStateFlow(LINE_MS)
        positionMs = LINE_MS + 50
        open(
            object : LyricsSource {
                override val itemId = song.id
                override val startsAtMs = startsAt
                override suspend fun load(lengthMs: Long?) =
                    LyricsState.Sung(lamps.lines.map { SungLine(listOf(SungPart(it.text, it.startMs, it.endMs))) })
            },
        )
        compose.waitForNode(hasText(lamps.lines[0].text).and(isSelected()), WAIT_MS)

        startsAt.value = 0

        compose.waitForNode(hasText(lamps.lines[1].text).and(isSelected()), WAIT_MS)
    }

    @Test
    fun wrongWordsAreChangedForOthers() {
        show()

        compose.onNodeWithText(text(R.string.lyrics_wrong)).performScrollTo().performClick()
        compose.waitForNode(hasTestTag(LYRICS_CHOICE_TAG), WAIT_MS)
        TestShots.take("words-others")
        compose.onNodeWithTag(LYRICS_CHOICE_TAG).performScrollTo().performClick()

        compose.waitForNode(hasText(boats.lines.first().text), WAIT_MS)
    }

    @Test
    fun wordsOfAnotherLengthAreAskedAboutAndTheChosenOnesAreShown() {
        val longer = words(3, "Longer", "a spoon is singing in the rain", lengthMs = SONG_MS + 6_000)
        val shorter = words(4, "Shorter", "a kettle takes the morning train", lengthMs = SONG_MS - 5_000)
        open(listOf(longer, shorter), letters = 1f)

        compose.waitForNode(hasText(text(R.string.lyrics_ask)), WAIT_MS)
        TestShots.take("words-which-ones")
        compose.onNodeWithText("Longer", substring = true).performClick()

        compose.waitForNode(hasText(longer.lines.first().text), WAIT_MS)
    }

    @Test
    fun whenNoneOfTheWordsFitTheyAreOnlyOffered() {
        open(listOf(words(3, "Longer", "a spoon is singing in the rain", lengthMs = SONG_MS + 6_000)), letters = 1f)
        compose.waitForNode(hasText(text(R.string.lyrics_ask)), WAIT_MS)

        compose.onNodeWithText(text(R.string.lyrics_ask_none)).performClick()

        compose.waitForNode(hasText(text(R.string.lyrics_none)), WAIT_MS)
        compose.onNodeWithText(text(R.string.lyrics_others)).assertExists()
    }

    @Test
    fun wordsOfQuiteAnotherLengthAreOfferedUnderNoLyrics() {
        val far = words(5, "Long opening", "a button dances on the stairs", lengthMs = SONG_MS + 40_000)
        open(listOf(far), letters = 1f)

        compose.waitForNode(hasText(text(R.string.lyrics_none)), WAIT_MS)
        compose.onNodeWithText(text(R.string.lyrics_others)).assertExists()
        TestShots.take("words-none-that-fit")
        compose.onNodeWithTag(LYRICS_CHOICE_TAG).performClick()

        compose.waitForNode(hasText(far.lines.first().text), WAIT_MS)
    }

    @Test
    fun theLargestLettersFit() {
        show(letters = 2f)
        TestShots.take("words-largest-letters")
        compose.onNodeWithText(text(R.string.lyrics_wrong)).performScrollTo()
        TestShots.take("words-largest-letters-buttons")
    }

    private companion object {
        const val LINE_MS = 4_000L
        const val SONG_MS = 200_000L
        const val WAIT_MS = 10_000L
    }
}
