package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.data.labels.NotebookInMemory
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

class SoundWithoutAnAnswerTest {
    private val notes = VoicesNotes(NotebookInMemory(VoicesNotebook()), { 1_000 }, EmptyCoroutineContext)

    private fun item(id: String, kind: MediaContentKind = MediaContentKind.STANDARD) =
        MediaItem(
            MediaItemId(id),
            SourceId("made-up"),
            "Tide tables",
            publishedAt = null,
            duration = null,
            contentKind = kind,
        )

    @Test
    fun `the report counts what is on the phone and has no sure answer, by why, and names nothing`() = runTest {
        assertEquals("its notes are not read yet", notes.soundWithoutASureAnswer(emptyList(), KnownLabels()))

        listOf(
            "none" to VoicesOutcome.NO_TRANSCRIPT,
            "late" to VoicesOutcome.NO_TRANSCRIPT_YET,
            "german" to VoicesOutcome.NOT_ENGLISH,
            "unsure" to VoicesOutcome.NOT_SAID,
            "several" to VoicesOutcome.SEVERAL,
            "not here" to VoicesOutcome.NOT_SAID,
        ).forEach { (id, outcome) -> notes.note(MediaItemId(id), outcome) }
        val said = ItemLabels.of(mapOf(LabelSource.AI to Said(voices = Voices.SEVERAL)))
        val here = listOf("none", "late", "german", "unsure", "several", "never asked").map(::item)

        assertEquals(
            "5 of 7 with their sound here have no sure answer" +
                ", 3 no English transcript, 1 the AI was not sure, 1 not asked",
            notes.soundWithoutASureAnswer(
                here + item("song", MediaContentKind.MUSIC),
                KnownLabels(ofItems = mapOf(MediaItemId("several") to said)),
            ),
        )
    }
}
