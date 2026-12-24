package com.dewijones92.totum.data.radio

import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioMood
import com.dewijones92.totum.innertube.music.RadioSeed

public sealed interface RadioPage {
    public data object First : RadioPage
    public data class Next(public val token: String) : RadioPage
    public data object Dry : RadioPage
}

public data class RadioSource(public val seed: RadioSeed, public val page: RadioPage = RadioPage.First) {
    public val token: String? get() = (page as? RadioPage.Next)?.token
    public val isDry: Boolean get() = page == RadioPage.Dry

    public fun after(batch: RadioBatch): RadioSource =
        copy(page = batch.continuation?.let(RadioPage::Next) ?: RadioPage.Dry)
}

public enum class RadioSourceKind(public val diagName: String) {
    ALL("all"),
    DISCOVER("discover"),
    DEEP_CUTS("deep cuts"),
    MOOD("mood"),
}

public data class TunedMood(public val name: String, public val source: RadioSource)

public sealed interface RadioTurn {
    public val then: Int

    public data class Ask(val kind: RadioSourceKind, val source: RadioSource, override val then: Int) : RadioTurn
    public data class FurtherOut(override val then: Int) : RadioTurn
    public data class CarryOn(override val then: Int) : RadioTurn
}

public data class RadioSources(
    public val all: RadioSource,
    public val discover: RadioSource? = null,
    public val deepCuts: RadioSource? = null,
    public val moods: List<RadioMood> = emptyList(),
    public val mood: TunedMood? = null,
    public val turn: Int = 0,
) {
    public val hasFartherSource: Boolean get() = discover != null || deepCuts != null

    public val describe: String
        get() = listOfNotNull(
            "all".takeUnless { all.isDry } ?: "all (dry)",
            discover?.let { if (it.isDry) "discover (dry)" else "discover" },
            deepCuts?.let { if (it.isDry) "deep cuts (dry)" else "deep cuts" },
        ).joinToString("+") + ", ${moods.size} mood(s) on offer"

    public fun main(): RadioTurn = when {
        mood != null -> if (mood.source.isDry) carryOn else RadioTurn.Ask(RadioSourceKind.MOOD, mood.source, turn)
        all.isDry -> carryOn
        else -> RadioTurn.Ask(RadioSourceKind.ALL, all, turn)
    }

    public fun second(variety: RadioVariety): RadioTurn.Ask? {
        if (mood != null) return null
        val pattern = variety.rotation
        return pattern.indices.firstNotNullOfOrNull { step ->
            val at = (turn + step) % pattern.size
            farther(pattern[at])?.copy(then = at + 1)
        }
    }

    public fun next(variety: RadioVariety): RadioTurn {
        if (mood != null) return main()
        val pattern = variety.rotation
        val at = turn % pattern.size
        return if (pattern[at] == RadioSourceKind.ALL) {
            if (all.isDry) RadioTurn.CarryOn(at + 1) else RadioTurn.Ask(RadioSourceKind.ALL, all, at + 1)
        } else {
            farther(pattern[at])?.copy(then = at + 1) ?: RadioTurn.FurtherOut(at + 1)
        }
    }

    public fun answered(turn: RadioTurn, asked: RadioSource, batch: RadioBatch): RadioSources {
        val moved = passed(turn)
        return when (turn) {
            is RadioTurn.FurtherOut -> if (hasFartherSource) moved else moved.withNewChips(batch)
            is RadioTurn.CarryOn -> moved.reseeded(asked, batch)
            is RadioTurn.Ask -> when (turn.kind) {
                RadioSourceKind.ALL -> moved.copy(all = asked.after(batch)).withNewChips(batch)
                RadioSourceKind.DISCOVER -> moved.copy(discover = asked.after(batch))
                RadioSourceKind.DEEP_CUTS -> moved.copy(deepCuts = asked.after(batch))
                RadioSourceKind.MOOD -> moved.copy(mood = mood?.copy(source = asked.after(batch)))
            }
        }
    }

    public fun passed(turn: RadioTurn): RadioSources = copy(turn = turn.then)

    public fun tunedTo(moodName: String?): RadioSources = copy(
        mood = when (moodName) {
            null -> null
            mood?.name -> mood
            else -> moods.firstOrNull { it.name == moodName }?.let { TunedMood(it.name, RadioSource(it.seed)) }
        },
    )

    private val carryOn: RadioTurn get() = RadioTurn.CarryOn(turn)

    private fun farther(kind: RadioSourceKind): RadioTurn.Ask? {
        val wanted = when (kind) {
            RadioSourceKind.DISCOVER -> listOf(kind to discover, RadioSourceKind.DEEP_CUTS to deepCuts)
            RadioSourceKind.DEEP_CUTS -> listOf(kind to deepCuts, RadioSourceKind.DISCOVER to discover)
            RadioSourceKind.ALL, RadioSourceKind.MOOD -> emptyList()
        }
        return wanted.firstNotNullOfOrNull { (found, source) ->
            source?.takeUnless { it.isDry }?.let { RadioTurn.Ask(found, it, turn) }
        }
    }

    private fun withNewChips(batch: RadioBatch): RadioSources = if (batch.chips.isEmpty) {
        this
    } else {
        copy(
            discover = batch.chips.discover?.let { RadioSource(it) } ?: discover,
            deepCuts = batch.chips.deepCuts?.let { RadioSource(it) } ?: deepCuts,
            moods = batch.chips.moods,
        )
    }

    private fun reseeded(asked: RadioSource, batch: RadioBatch): RadioSources {
        val fresh = copy(all = asked.after(batch)).withNewChips(batch)
        val sameMood = batch.chips.moods.firstOrNull { it.name == mood?.name } ?: return fresh
        return fresh.copy(mood = TunedMood(sameMood.name, RadioSource(sameMood.seed)))
    }

    public companion object {
        public fun from(seed: RadioSeed, turn: Int = 0): RadioSources = RadioSources(RadioSource(seed), turn = turn)
    }
}

private val RadioVariety.rotation: List<RadioSourceKind>
    get() = when (this) {
        RadioVariety.FAMILIAR -> listOf(RadioSourceKind.ALL)
        RadioVariety.BALANCED -> listOf(
            RadioSourceKind.ALL,
            RadioSourceKind.DISCOVER,
            RadioSourceKind.ALL,
            RadioSourceKind.DEEP_CUTS,
        )
        RadioVariety.ADVENTUROUS -> listOf(
            RadioSourceKind.DISCOVER,
            RadioSourceKind.DEEP_CUTS,
            RadioSourceKind.DEEP_CUTS,
            RadioSourceKind.DISCOVER,
            RadioSourceKind.ALL,
        )
    }

public fun RadioVariety.blended(main: List<MusicSong>, farther: List<MusicSong>): List<MusicSong> = when {
    farther.isEmpty() -> main
    this == RadioVariety.ADVENTUROUS -> interleaveRadios(listOf(main, farther), listOf(1, MOSTLY), ENOUGH_BLENDED)
    else -> interleaveRadios(listOf(main, farther), listOf(2, 1), ENOUGH_BLENDED)
}

private const val MOSTLY = 3
private const val ENOUGH_BLENDED = 20
