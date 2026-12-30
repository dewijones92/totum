package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ADR 362, written out: ✅ is given, ❌ is left out, ❔ is not known. A new feature or a new way to send has no row or
 * no column here, and fails until somebody has decided what is true for it.
 */
class EveryChoiceHasAnAnswerTest {

    private val converted = Part.Sent(Shape("AAC"), Made.Converted(Shape("AC-3"), Why(Reason.OFTEN_STAYS_SILENT)))
    private val nothingKnown = Sending(to = Receiver("Plain TV"))
    private val film = nothingKnown.copy(
        picture = Part.Sent(Shape("AVC"), Made.AsItIs),
        sound = converted,
        from = ComesFrom.PHONE,
        captions = Captions("cy"),
    )
    private val listening = film.copy(
        picture = Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR)),
        captions = null,
    )
    private val original = film.copy(
        sound = Part.Sent(Shape("MP3"), Made.AsItIs),
        picture = Part.NotThere,
        captions = null,
        without = listOf(Without(Extra.BOOST), Without(Extra.CAPTIONS)),
    )

    private val video = QueueEntry(
        PlayableItem(
            MediaItem(MediaItemId("aaaaaaaaaaa"), SourceId("c"), "Tin Stork", publishedAt = null, duration = null),
            PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")),
        ),
    ).toTargetEntry()

    private fun Sending.answers() = table { feature ->
        SendWay.entries.map { copy(to = to.copy(way = it)).gives(feature, Asked(1.5f, ofThePi = false)) }
    }

    private fun table(answersTo: (PlayerFeature) -> List<WhatIsGiven>) =
        PlayerFeature.entries.joinToString("\n") { feature ->
            answersTo(feature).joinToString("", postfix = " $feature") {
                when (it) {
                    WhatIsGiven.Given -> "✅"
                    is WhatIsGiven.LeftOut -> "❌"
                    WhatIsGiven.NotKnown -> "❔"
                }
            }
        }

    @Test
    fun `the columns of the tables are these`() {
        assertEquals(
            "CHROMECAST, DLNA, AIRPLAY, KODI, TOTUM_TV, BROWSER, JELLYFIN, SPEAKER, UNKNOWN",
            SendWay.entries.joinToString(),
        )
        assertEquals("PHONE, SPEAKER, TV, CHROMECAST, BROWSER", TargetKind.entries.joinToString())
    }

    @Test
    fun `a film whose sound is made anew`() = assertEquals(
        """
        ✅❌❌❌✅✅❌❌❔ SPEED
        ❌❌❌❌❌❌❌❌❌ SKIP_SILENCE
        ✅✅✅✅✅✅❌✅✅ BOOST
        ✅✅✅✅❌✅✅✅✅ CAPTIONS
        ❌❌❌❌❌❌❌❌❌ SECOND_CAPTIONS
        ✅✅✅✅✅✅✅✅✅ QUALITY
        ✅✅✅✅✅✅✅✅✅ SOUND_TRACK
        ✅✅✅✅✅✅✅✅✅ LISTEN_OR_WATCH
        ✅❌❌❌❌❌❌❌❔ NO_GAP
        ✅✅✅✅✅✅✅✅✅ AUTO_PLAY_NEXT
        ❌❌❌❌❌❌❌❌❌ FAST_START
        ✅✅✅✅✅✅✅✅✅ EXPLORE
        ✅✅✅✅✅✅✅✅✅ RELATED
        ✅✅✅✅✅✅✅✅✅ COMMENTS
        """.trimIndent(),
        film.answers(),
    )

    @Test
    fun `only the sound of a film, made anew`() = assertEquals(
        """
        ✅❌❌❌✅✅❌❌❔ SPEED
        ✅✅✅✅✅✅❌✅✅ SKIP_SILENCE
        ✅✅✅✅✅✅❌✅✅ BOOST
        ❌❌❌❌❌❌❌❌❌ CAPTIONS
        ❌❌❌❌❌❌❌❌❌ SECOND_CAPTIONS
        ❌❌❌❌❌❌❌❌❌ QUALITY
        ✅✅✅✅✅✅✅✅✅ SOUND_TRACK
        ✅✅✅✅✅✅✅✅✅ LISTEN_OR_WATCH
        ✅❌❌❌❌❌❌❌❔ NO_GAP
        ✅✅✅✅✅✅✅✅✅ AUTO_PLAY_NEXT
        ❌❌❌❌❌❌❌❌❌ FAST_START
        ✅✅✅✅✅✅✅✅✅ EXPLORE
        ✅✅✅✅✅✅✅✅✅ RELATED
        ✅✅✅✅✅✅✅✅✅ COMMENTS
        """.trimIndent(),
        listening.answers(),
    )

    @Test
    fun `a sound file that goes as it is`() = assertEquals(
        """
        ✅❌❌❌✅✅❌❌❔ SPEED
        ❌❌❌❌❌❌❌❌❌ SKIP_SILENCE
        ❌❌❌❌❌❌❌❌❌ BOOST
        ❌❌❌❌❌❌❌❌❌ CAPTIONS
        ❌❌❌❌❌❌❌❌❌ SECOND_CAPTIONS
        ❌❌❌❌❌❌❌❌❌ QUALITY
        ✅✅✅✅✅✅✅✅✅ SOUND_TRACK
        ✅✅✅✅✅✅✅✅✅ LISTEN_OR_WATCH
        ✅❌❌❌❌❌❌❌❔ NO_GAP
        ✅✅✅✅✅✅✅✅✅ AUTO_PLAY_NEXT
        ❌❌❌❌❌❌❌❌❌ FAST_START
        ✅✅✅✅✅✅✅✅✅ EXPLORE
        ✅✅✅✅✅✅✅✅✅ RELATED
        ✅✅✅✅✅✅✅✅✅ COMMENTS
        """.trimIndent(),
        original.answers(),
    )

    @Test
    fun `while only the way is known, nothing is said to be given that the item decides`() = assertEquals(
        """
        ✅❌❌❌✅✅❌❌❔ SPEED
        ❔❔❔❔❔❔❌❔❔ SKIP_SILENCE
        ❔❔❔❔❔❔❌❔❔ BOOST
        ❔❔❔❔❌❔❔❔❔ CAPTIONS
        ❌❌❌❌❌❌❌❌❌ SECOND_CAPTIONS
        ❔❔❔❔❔❔❔❔❔ QUALITY
        ❔❔❔❔❔❔❔❔❔ SOUND_TRACK
        ✅✅✅✅✅✅✅✅✅ LISTEN_OR_WATCH
        ✅❌❌❌❌❌❌❌❔ NO_GAP
        ✅✅✅✅✅✅✅✅✅ AUTO_PLAY_NEXT
        ❌❌❌❌❌❌❌❌❌ FAST_START
        ✅✅✅✅✅✅✅✅✅ EXPLORE
        ✅✅✅✅✅✅✅✅✅ RELATED
        ✅✅✅✅✅✅✅✅✅ COMMENTS
        """.trimIndent(),
        nothingKnown.answers(),
    )

    @Test
    fun `the players of the Pi, and last the one that only the Jellyfin app plays on`() {
        fun playing(kind: TargetKind, plays: TargetPlays = TargetPlays.ANYTHING) =
            TargetState(Target("a", "A player", kind), listOf(video), at = 0, plays = plays)
        val players = TargetKind.entries.map { playing(it) } + playing(TargetKind.TV, TargetPlays.JELLYFIN_ONLY)

        assertEquals(
            """
            ❌❌❌❌❌❌ SPEED
            ❌✅❌❌❌❌ SKIP_SILENCE
            ✅✅✅✅✅❌ BOOST
            ❔❔❔❔❔❔ CAPTIONS
            ❌❌❌❌❌❌ SECOND_CAPTIONS
            ❔❔❔❔❔❔ QUALITY
            ❔❔❔❔❔❔ SOUND_TRACK
            ✅✅✅✅✅❌ LISTEN_OR_WATCH
            ❌❌❌❌❌❌ NO_GAP
            ❌❌❌❌❌❌ AUTO_PLAY_NEXT
            ❌❌❌❌❌❌ FAST_START
            ❌❌❌❌❌❌ EXPLORE
            ❌❌❌❌❌❌ RELATED
            ❌❌❌❌❌❌ COMMENTS
            """.trimIndent(),
            table { feature -> players.map { it.gives(feature) } },
        )
    }
}
