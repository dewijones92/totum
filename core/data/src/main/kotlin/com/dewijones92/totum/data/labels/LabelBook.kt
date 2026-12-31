package com.dewijones92.totum.data.labels

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.labelledMaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The one place that learns labels and gives them out (ADR 343). [read] asks nobody: the words were fetched anyway. */
public class LabelBook(
    private val store: ItemLabelStore,
    private val scope: CoroutineScope,
    private val cpu: CoroutineContext = Dispatchers.Default,
) {
    public val known: StateFlow<KnownLabels> = store.observe().stateIn(scope, SharingStarted.Eagerly, KnownLabels())

    private val oneAtATime = Mutex()
    private val oneTapAtATime = Mutex()

    /** What was read since the start, so that a feed with a thousand episodes costs only its new one. */
    private val alreadyRead = HashMap<MediaItemId, Int>()

    /** The words of [item], if somebody asked for all of them and it is a kind that has labels. */
    public suspend fun read(item: MediaItem, via: String) {
        if (item.description == null || !item.canHaveLabels) return
        read(listOf(MakersWords(item.id, item.title, item.description, item.author)), via)
    }

    /** [via] names the answer the words came in, for the log. Neither the words nor a title is in it. */
    public suspend fun read(words: List<MakersWords>, via: String): Unit = withContext(cpu) {
        oneAtATime.withLock {
            val fresh = words.filter { alreadyRead[it.id] != it.hashCode() }
            if (fresh.isEmpty()) return@withLock
            judge(fresh, via)
            fresh.forEach { alreadyRead[it.id] = it.hashCode() }
        }
    }

    private suspend fun judge(words: List<MakersWords>, via: String) {
        val had = known.value.ofItems
        val judged = words.associate { it.id to LabelJudge.judge(it) }
        listOf(LabelSource.SHOW, LabelSource.DESCRIPTION).forEach { by ->
            val said = judged.mapValues { it.value[by] ?: Said() }.filter { (id, says) -> !says.isEmpty || id in had }
            if (said.isNotEmpty()) store.say(by, said)
        }
        val all = judged.values.flatMap { it.values }
        val clips = all.mapNotNull { it.clip as? Clip.Of }
        if (all.any { !it.isEmpty }) {
            Diag.log(
                TAG,
                "dewidebug labels: read the words of ${words.size} item(s) from $via: " +
                    "${judged.values.count { of -> of.values.any { it.voices == Voices.SEVERAL } }} conversation(s), " +
                    "${clips.size} clip(s), ${clips.count { it.fullId != null }} of them with the whole one",
            )
        }
    }

    /** As it is stored now; [known] is empty for a moment after the start. */
    public suspend fun knownNow(): KnownLabels = store.observe().first()

    /** What the AI at home answered. Null takes back an older AI label when a new check could not tell. */
    public suspend fun saidByTheAi(id: MediaItemId, voices: Voices?): Unit =
        store.say(LabelSource.AI, mapOf(id to Said(voices = voices)))

    /** Changes what a person says of [item]: [change] gets what they said before. Empty lets Totum decide again. */
    public fun setByHand(item: MediaItem, change: (Said) -> Said): Unit = byHand { now ->
        val said = change(now.setOn(item.id))
        Diag.log(TAG, "dewidebug labels: an item set by hand to ${said.inWords()}; it had ${now.of(item).inWords()}")
        store.say(LabelSource.YOU, mapOf(item.id to said))
    }

    /** What a person set on [item] goes for all from its channel or show, also what comes later. */
    public fun alwaysAs(item: MediaItem): Unit = byHand { now ->
        val maker = item.labelledMaker ?: return@byHand
        val before = now.alwaysOf(maker)
        val said = now.setOn(item.id).over(before)
        Diag.log(TAG, "dewidebug labels: a whole maker set to ${said.inWords()}; it had ${before.inWords()}")
        store.sayOfSource(LabelSource.YOU, maker, said)
    }

    public fun notAlways(item: MediaItem): Unit = byHand { now ->
        val maker = item.labelledMaker ?: return@byHand
        Diag.log(TAG, "dewidebug labels: a whole maker is let go; it had ${now.alwaysOf(maker).inWords()}")
        store.sayOfSource(LabelSource.YOU, maker, Said())
    }

    /** One tap after the other, each on what is stored by then: [known] can be a moment behind. */
    private fun byHand(set: suspend (KnownLabels) -> Unit) {
        scope.launch { oneTapAtATime.withLock { set(knownNow()) } }
    }

    /** All that a person set, for a backup. What a feed says can be read again. */
    public fun observeByHand(): Flow<LabelsByHand> = store.observe().map { it.setByHand() }.distinctUntilChanged()

    /** Adds what a backup has and this phone does not say itself. Returns how many labels that changed. */
    public suspend fun addFromABackup(saved: LabelsByHand): Int = oneTapAtATime.withLock {
        val here = knownNow().setByHand()
        val items = saved.items.addedTo(here.items)
        val makers = saved.makers.addedTo(here.makers)
        if (items.isNotEmpty()) store.say(LabelSource.YOU, items)
        makers.forEach { (maker, said) -> store.sayOfSource(LabelSource.YOU, maker, said) }
        items.size + makers.size
    }

    /** Numbers only, for a report. */
    public fun summaryOf(items: List<MediaItem>): String {
        val now = known.value
        val judged = items.filter { it.canHaveLabels }
        val labels = judged.map(now::of)
        fun by(source: LabelSource) = labels.count { it.voices?.by == source || it.clip?.by == source }
        return "${judged.size} to judge: ${labels.count { it.voices != null }} know who talks " +
            "(${labels.count { it.isConversation }} conversation, ${labels.count { it.isOnePerson }} one person), " +
            "${labels.count { it.clip?.answer is Clip.Of }} clips; " +
            LabelSource.entries.joinToString { "${by(it)} by ${it.name.lowercase()}" } +
            "; ${now.ofSources.size} channel(s) by hand"
    }

    private companion object {
        const val TAG = "labels"
    }
}

/** What a person set: on items, and for all from a maker. */
public data class LabelsByHand(
    val items: Map<MediaItemId, Said> = emptyMap(),
    val makers: Map<String, Said> = emptyMap(),
)

private fun KnownLabels.setOn(id: MediaItemId): Said = ofItems[id]?.byHand ?: Said()

private fun KnownLabels.alwaysOf(maker: String): Said = ofSources[maker]?.byHand ?: Said()

private fun KnownLabels.setByHand() = LabelsByHand(ofItems.onlyByHand(), ofSources.onlyByHand())

private fun <K> Map<K, ItemLabels>.onlyByHand(): Map<K, Said> =
    mapValues { it.value.byHand }.filterValues { !it.isEmpty }

/** Those that change something: what the phone says itself stays. */
private fun <K> Map<K, Said>.addedTo(here: Map<K, Said>): Map<K, Said> =
    mapValues { (key, said) -> here[key]?.over(said) ?: said }.filter { (key, said) -> said != here[key] }

/** For the log, which says what was answered and never of which item. */
private fun Said.inWords(): String = "voices=$voices clip=${clip?.let { it is Clip.Of }}"

private fun ItemLabels.inWords(): String =
    "voices=${voices?.answer} by ${voices?.by}, clip=${clip?.let { it.answer is Clip.Of }} by ${clip?.by}"
