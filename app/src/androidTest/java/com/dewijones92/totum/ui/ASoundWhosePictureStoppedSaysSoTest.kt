package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.MediaItemRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ASoundWhosePictureStoppedSaysSoTest {

    @get:Rule
    val compose = createComposeRule()

    private fun item(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("s"),
        title = "A long talk",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://example.test/a"),
    )

    @Test
    fun onlyTheRowWhosePictureStoppedSaysWhyThereIsOnlySound() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, TWICE_AS_LARGE)) {
                TotumTheme(darkTheme = false) {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            listOf(StoppedAt(40), StoppedAt(75, refused = true), null).forEach { stoppedAt ->
                                MediaItemRow(
                                    item = item("stopped-${stoppedAt?.percent}"),
                                    subtitleLines = emptyList(),
                                    pillar = MediaKind.VIDEO,
                                    onPlay = {},
                                    downloadState = DownloadState.Downloaded(
                                        "/a",
                                        audioOnly = true,
                                        pictureStoppedAt = stoppedAt,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        mapOf(
            WORDS to "the-sound-is-here-the-picture-stopped-largest-letters",
            WORDS_OF_A_REFUSAL to "the-sound-is-here-youtube-stopped-largest-letters",
        ).forEach { (words, picture) ->
            assertEquals(1, compose.assertWordsShowWhole("the row", hasText(words)))
            compose.onNodeWithText(words, useUnmergedTree = true).performScrollTo()
            TestShots.take(picture)
        }
    }

    private companion object {
        const val TWICE_AS_LARGE = 2f
        const val WORDS =
            "🎧 The sound is here. The picture stopped at 40% because the connection kept dropping"
        const val WORDS_OF_A_REFUSAL =
            "🎧 The sound is here. The picture stopped at 75% because YouTube stopped giving it"
    }
}
