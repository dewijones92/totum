package com.dewijones92.totum.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.CarryOnItem
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.HoldToConfirmDialog
import com.dewijones92.totum.ui.common.LocalDownloadStates
import com.dewijones92.totum.ui.common.LocalDownloadsRead
import com.dewijones92.totum.ui.common.LocalPiKnowledge
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.destructiveTexts
import com.dewijones92.totum.ui.library.LibraryCarryOn
import com.dewijones92.totum.ui.library.carryOnCardTag
import com.dewijones92.totum.ui.library.carryOnSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class TheCopyInYourHandComesFirstTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = FakeAppContainer()
    private val file = File(context.cacheDir, "a-film-of-this-size.mkv")

    private val both = film("both", "The Lighthouse Keeper's Atlas")
    private val soundHere = film("sound", "Bridges of the North")
    private val onlyPi = film("pi", "A Year in the Orchard")
    private val coming = film("coming", "The Slow Train")
    private val nowhere = film("nowhere", "Night Sky, Winter")
    private val films = listOf(both, soundHere, onlyPi, coming, nowhere)

    private val downloads = mutableStateOf<Map<MediaItemId, DownloadState>>(
        mapOf(
            both.item.id to DownloadState.Downloaded(file.path, height = 1040),
            soundHere.item.id to DownloadState.Downloaded("/nowhere/sound.m4a", audioOnly = true),
            coming.item.id to DownloadState.Downloading(43, 100),
        ),
    )
    private val downloadsRead = mutableStateOf(true)
    private val pi = mutableStateOf<PiKnowledge>(
        PiKnowledge.Heard(
            listOf(both, soundHere, onlyPi, coming).associate { it.item.id to job(it) },
            fromDisk = false,
        ),
    )

    @Before
    fun aFileOfTheFilmsSizeThatTakesNoRoom() = RandomAccessFile(file, "rw").use { it.setLength(BYTES) }

    @After
    fun deleteTheFile() {
        file.delete()
    }

    private fun film(id: String, title: String) = PlayableItem(
        MediaItem(
            id = MediaItemId("film-$id"),
            sourceId = SourceId("films"),
            title = title,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://films.test/$id.mkv"),
        ),
        PlayHandle.Podcast(),
    )

    private fun job(film: PlayableItem) = HomeJob(
        film.item.id.value,
        film.toBackup(),
        HomeJobState.DONE,
        audioOnly = false,
        bytes = BYTES,
        height = 1040,
    )

    private fun show(
        tablet: Boolean,
        dark: Boolean = false,
        fontScale: Float = 1f,
        over: @Composable () -> Unit = {},
    ) = compose.setContent {
        Screen(tablet, fontScale) {
            TotumTheme(darkTheme = dark) {
                ProvidePlayStates(container, onOpenSource = {}) {
                    CompositionLocalProvider(
                        LocalDownloadStates provides downloads,
                        LocalDownloadsRead provides downloadsRead,
                        LocalPiKnowledge provides pi,
                    ) {
                        Surface(Modifier.fillMaxSize()) {
                            LazyColumn {
                                carryOnSection(LibraryCarryOn(films.map { CarryOnItem(it, HALF_PLAYED) }))
                            }
                        }
                        over()
                    }
                }
            }
        }
    }

    private var tabletScreen: GraphicsLayer? = null

    /** A landscape tablet's 1280 by 800 dp with a tablet's texts, drawn whole though this screen is small. */
    @Composable
    private fun Screen(tablet: Boolean, fontScale: Float, content: @Composable () -> Unit) {
        val here = LocalDensity.current.density
        if (!tablet) {
            return CompositionLocalProvider(LocalDensity provides Density(here, fontScale)) { content() }
        }
        val tabletConfiguration = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = TABLET_WIDTH
            screenHeightDp = TABLET_HEIGHT
            smallestScreenWidthDp = TABLET_HEIGHT
            orientation = Configuration.ORIENTATION_LANDSCAPE
        }
        val tabletContext = context.createConfigurationContext(tabletConfiguration)
        val whole = rememberGraphicsLayer().also { tabletScreen = it }
        CompositionLocalProvider(
            LocalConfiguration provides tabletConfiguration,
            LocalResources provides tabletContext.resources,
            LocalDensity provides Density(TABLET_DENSITY, fontScale),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                Box(
                    Modifier.requiredSize(TABLET_WIDTH.dp, TABLET_HEIGHT.dp).drawWithContent {
                        whole.record { this@drawWithContent.drawContent() }
                        drawLayer(whole)
                    },
                ) { content() }
            }
        }
    }

    private fun says(film: PlayableItem, words: String) =
        compose.onNodeWithTag(carryOnCardTag(film.item.id.value)).assert(hasText(words))

    private fun tabletShot(name: String) {
        compose.waitForIdle()
        TestShots.keep(name) {
            runBlocking(Dispatchers.Main) { checkNotNull(tabletScreen).toImageBitmap() }.asAndroidBitmap()
        }
    }

    private fun line(film: PlayableItem, words: String) = compose.onNode(
        hasText(words) and hasAnyAncestor(hasTestTag(carryOnCardTag(film.item.id.value))),
        useUnmergedTree = true,
    ).fetchSemanticsNode()

    private fun top(film: PlayableItem, words: String) = line(film, words).positionInRoot.y

    private fun boldWords(film: PlayableItem, words: String): String {
        val drawn = mutableListOf<TextLayoutResult>()
        line(film, words).config[SemanticsActions.GetTextLayoutResult].action?.invoke(drawn)
        val input = drawn.single().layoutInput
        if ((input.style.fontWeight ?: FontWeight.Normal) >= FontWeight.Bold) return words
        return input.text.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
            .joinToString("") { input.text.text.substring(it.start, it.end) }
    }

    private fun eachSaysWhereItIs(device: String) {
        val here = "📱 On this $device · Video · 1080p · 1.96\u00A0GB"
        compose.waitForNode(hasText(here), WAIT_MS)
        says(both, here)
        says(both, "🏠 Also on the Pi")
        assertTrue("the copy in your hand is said first", top(both, here) < top(both, "🏠 Also on the Pi"))
        assertEquals("only the place is bold", "📱 On this $device", boldWords(both, here))
        assertEquals("the Pi's line is quiet", "", boldWords(both, "🏠 Also on the Pi"))
        says(soundHere, "📱 On this $device · Sound")
        says(soundHere, "🏠 Also on the Pi · Video · 1080p · 1.96\u00A0GB")
    }

    @Test
    fun onAPhoneTheCopyInYourHandIsSaidFirstAndSaysPhone() {
        show(tablet = false)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        TestShots.take("carry-on-phone-light")

        eachSaysWhereItIs("phone")
    }

    @Test
    fun onATabletTheSameCardsSayTablet() {
        show(tablet = true)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        tabletShot("carry-on-tablet-light")

        eachSaysWhereItIs("tablet")
        says(onlyPi, "🏠 Only on the Pi · Video · 1080p · 1.96\u00A0GB")
        says(coming, "🏠 On the Pi · Video · 1080p · 1.96\u00A0GB")
        says(nowhere, "🌐 Not saved")
    }

    @Test
    fun onlyIsSaidOnceTheDownloadsWereReadAndNothingIsOnItsWay() {
        val onPi = "🏠 On the Pi · Video · 1080p · 1.96\u00A0GB"
        downloadsRead.value = false
        show(tablet = true)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        says(onlyPi, onPi)

        compose.runOnIdle { downloadsRead.value = true }
        says(onlyPi, "🏠 Only on the Pi · Video · 1080p · 1.96\u00A0GB")
        says(coming, onPi)
    }

    @Test
    fun onATabletInTheDark() {
        show(tablet = true, dark = true)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        tabletShot("carry-on-tablet-dark")

        eachSaysWhereItIs("tablet")
    }

    @Test
    fun onATabletInTheLargestLetters() {
        show(tablet = true, fontScale = 2f)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        tabletShot("carry-on-tablet-largest-letters")

        eachSaysWhereItIs("tablet")
    }

    @Test
    fun onAPhoneInTheDarkAndTheLargestLetters() {
        show(tablet = false, dark = true, fontScale = 2f)
        compose.waitForNode(hasText(both.item.title), WAIT_MS)
        TestShots.take("carry-on-phone-dark-largest-letters")

        eachSaysWhereItIs("phone")
    }

    @Test
    fun onATabletTheQuestionBeforeADeleteSaysTablet() {
        show(tablet = true) {
            HoldToConfirmDialog(
                texts = destructiveTexts(R.plurals.home_delete_both_confirm, 1, R.string.home_delete_both),
                onYes = {},
                onNo = {},
            )
        }
        compose.waitForNode(hasText("Delete the copy of 1 item", substring = true), WAIT_MS)
        TestShots.take("delete-question-tablet-light")

        compose.onNode(hasText("⚠️ Delete the copy of 1 item from this tablet and from the Pi?")).assertExists()
    }

    private companion object {
        const val BYTES = 1_957_617_746L
        val HALF_PLAYED = PlayState.InProgress(positionMs = 1_200_000, durationMs = 7_200_000)
        const val WAIT_MS = 10_000L
        const val TABLET_WIDTH = 1280
        const val TABLET_HEIGHT = 800
        const val TABLET_DENSITY = 1.5f
    }
}
