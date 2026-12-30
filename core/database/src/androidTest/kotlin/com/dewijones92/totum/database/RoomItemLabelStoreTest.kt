package com.dewijones92.totum.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class RoomItemLabelStoreTest {
    private companion object {
        const val NAME = "item-labels-test.db"
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var db: TotumDatabase? = null
    private val a = MediaItemId("a")
    private val several = Said(voices = Voices.SEVERAL)

    @Before
    fun startClean() {
        context.deleteDatabase(NAME)
    }

    @After
    fun cleanUp() {
        db?.close()
        context.deleteDatabase(NAME)
    }

    private fun open(): TotumDatabase {
        db?.close()
        return Room.databaseBuilder(context, TotumDatabase::class.java, NAME)
            .apply { TotumDatabase.MIGRATIONS.forEach { addMigrations(it) } }
            .build()
            .also { db = it }
    }

    private fun known(): KnownLabels = runBlocking { RoomItemLabelStore(open().itemLabelDao()).observe().first() }

    @Test
    fun everySourceKeepsItsOwnAnswerAndAnEmptyOneTakesItBack() {
        val whole = Clip.Of(MediaItemId("the-whole"), 61_000)
        val cut = Said(Voices.ONE, whole)
        runBlocking {
            val store = RoomItemLabelStore(open().itemLabelDao())
            store.say(LabelSource.SHOW, mapOf(a to several))
            store.say(LabelSource.YOU, mapOf(a to cut))
            store.sayOfSource(LabelSource.YOU, "show-1", several)
        }
        val both = known()
        assertEquals(Told(Voices.ONE, LabelSource.YOU), both.ofItems[a]?.voices)
        assertEquals(Told<Clip>(whole, LabelSource.YOU), both.ofItems[a]?.clip)
        assertEquals(several, both.ofSources["show-1"]?.byHand)

        runBlocking { RoomItemLabelStore(open().itemLabelDao()).say(LabelSource.YOU, mapOf(a to Said())) }
        assertEquals(Told(Voices.SEVERAL, LabelSource.SHOW), known().ofItems[a]?.voices)
    }

    @Test
    fun whatTheAiSaidIsKeptAndIsTheWeakestWord() {
        runBlocking { RoomItemLabelStore(open().itemLabelDao()).say(LabelSource.AI, mapOf(a to several)) }
        assertEquals(Told(Voices.SEVERAL, LabelSource.AI), known().ofItems[a]?.voices)

        runBlocking {
            RoomItemLabelStore(open().itemLabelDao()).say(LabelSource.DESCRIPTION, mapOf(a to Said(Voices.ONE)))
        }
        assertEquals(Told(Voices.ONE, LabelSource.DESCRIPTION), known().ofItems[a]?.voices)
    }

    @Test
    fun aWordOfANewerVersionIsSilenceAndNotACrash() {
        runBlocking {
            val row = ItemLabelEntity("item", "a", "SHOW", "A_CHOIR", "remix", null, null, 9, 0)
            open().itemLabelDao().put(listOf(row, row.copy(id = "b", saidBy = "THE_TELLY", voices = "SEVERAL")))
        }
        assertEquals(emptyMap<MediaItemId, ItemLabels>(), known().ofItems.filterValues { it != ItemLabels() })
    }

    @Test
    fun aDatabaseOfTheVersionBeforeGetsTheTable() {
        open().openHelper.writableDatabase.rollBackTo(33)
        runBlocking { RoomItemLabelStore(open().itemLabelDao()).say(LabelSource.SHOW, mapOf(a to several)) }
        assertEquals(Voices.SEVERAL, known().ofItems[a]?.voices?.answer)
    }
}
