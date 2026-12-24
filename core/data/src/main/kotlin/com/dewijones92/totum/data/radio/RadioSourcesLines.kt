package com.dewijones92.totum.data.radio

import com.dewijones92.totum.innertube.music.RadioMood
import com.dewijones92.totum.innertube.music.RadioSeed

public object RadioSourcesLines {

    public const val COUNT: Int = 5

    public fun write(sources: RadioSources): List<String> = listOf(
        sources.turn.toString(),
        sources.discover?.let(::line).orEmpty(),
        sources.deepCuts?.let(::line).orEmpty(),
        sources.moods.joinToString(BETWEEN_MOODS) { listOf(it.name, line(RadioSource(it.seed))).joinToString(FIELD) },
        sources.mood?.let { listOf(it.name, line(it.source)).joinToString(FIELD) }.orEmpty(),
    )

    public fun read(all: RadioSource, lines: List<String>): RadioSources {
        val line = (lines + List((COUNT - lines.size).coerceAtLeast(0)) { "" }).iterator()
        val turn = line.next()
        val discover = line.next()
        val deepCuts = line.next()
        val moods = line.next()
        val mood = line.next()
        return RadioSources(
            all = all,
            discover = source(discover.split(FIELD)),
            deepCuts = source(deepCuts.split(FIELD)),
            moods = moods.split(BETWEEN_MOODS).mapNotNull(::named).map { RadioMood(it.name, it.source.seed) },
            mood = named(mood),
            turn = turn.toIntOrNull()?.coerceAtLeast(0) ?: 0,
        )
    }

    private fun line(source: RadioSource): String = listOf(
        source.seed.playlistId,
        source.seed.params.orEmpty(),
        source.seed.videoId.orEmpty(),
        when (val page = source.page) {
            RadioPage.First -> FIRST
            RadioPage.Dry -> DRY
            is RadioPage.Next -> NEXT + page.token
        },
    ).joinToString(FIELD)

    private fun source(fields: List<String>): RadioSource? {
        if (fields.size != FIELDS || fields.first().isEmpty()) return null
        val field = fields.iterator()
        val playlist = field.next()
        val params = field.next()
        val video = field.next()
        val state = field.next()
        val page = when {
            state == FIRST -> RadioPage.First
            state == DRY -> RadioPage.Dry
            state.startsWith(NEXT) -> RadioPage.Next(state.removePrefix(NEXT))
            else -> return null
        }
        return RadioSource(RadioSeed(video.ifEmpty { null }, playlist, params.ifEmpty { null }), page)
    }

    private fun named(text: String): TunedMood? {
        val fields = text.split(FIELD)
        val name = fields.first().ifEmpty { return null }
        return source(fields.drop(1))?.let { TunedMood(name, it) }
    }

    private const val FIELD = "\u001F"
    private const val BETWEEN_MOODS = "\u001E"
    private const val FIELDS = 4
    private const val FIRST = "first"
    private const val DRY = "dry"
    private const val NEXT = "next:"
}
