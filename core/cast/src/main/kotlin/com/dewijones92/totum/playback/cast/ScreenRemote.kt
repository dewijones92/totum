package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag

public sealed interface ScreenCommand {
    public val words: String

    public data class SeekInVideo(val positionMs: Long) : ScreenCommand {
        override val words: String get() = "the seek bar under the video on this screen asks for ${positionMs}ms"
    }

    public data class PlayRow(val position: Int, val key: String) : ScreenCommand {
        override val words: String get() = "play queue row #$position ($key)"
    }

    public data object Disconnect : ScreenCommand {
        override val words: String = "disconnect"
    }
}

public sealed interface ScreenTransportCommand : ScreenCommand {
    public data object PlayPause : ScreenTransportCommand {
        override val words: String = "play or pause"
    }

    public data object Back : ScreenTransportCommand {
        override val words: String = "seek back"
    }

    public data object Forward : ScreenTransportCommand {
        override val words: String = "seek forward"
    }

    public data object Previous : ScreenTransportCommand {
        override val words: String = "previous in the queue"
    }

    public data object Next : ScreenTransportCommand {
        override val words: String = "next in the queue"
    }

    public data class SeekTo(val positionMs: Long) : ScreenTransportCommand {
        override val words: String get() = "go to ${positionMs}ms in what the phone plays"
    }
}

public sealed interface ScreenCommandRead {
    public data class Understood(val command: ScreenCommand) : ScreenCommandRead

    public data class Refused(val why: String) : ScreenCommandRead
}

public fun readScreenCommand(query: Map<String, String>): ScreenCommandRead {
    val action = query["action"].orEmpty()
    val simple = when (action) {
        "playpause" -> ScreenTransportCommand.PlayPause
        "back" -> ScreenTransportCommand.Back
        "forward" -> ScreenTransportCommand.Forward
        "previous" -> ScreenTransportCommand.Previous
        "next" -> ScreenTransportCommand.Next
        "disconnect" -> ScreenCommand.Disconnect
        else -> null
    }
    return when {
        simple != null -> ScreenCommandRead.Understood(simple)
        action == "seek" -> seekOf(query)
        action == "row" -> rowOf(query)
        action.isEmpty() -> ScreenCommandRead.Refused("no action named")
        else -> ScreenCommandRead.Refused("no such action: $action")
    }
}

private fun seekOf(query: Map<String, String>): ScreenCommandRead {
    val positionMs = query["pos"]?.toLongOrNull()?.takeIf { it >= 0 }
        ?: return ScreenCommandRead.Refused("no usable position (pos=${query["pos"]})")
    val command = if (query["here"] == "1") {
        ScreenCommand.SeekInVideo(positionMs)
    } else {
        ScreenTransportCommand.SeekTo(positionMs)
    }
    return ScreenCommandRead.Understood(command)
}

private fun rowOf(query: Map<String, String>): ScreenCommandRead {
    val position = query["row"]?.toIntOrNull()?.takeIf { it >= 0 }
        ?: return ScreenCommandRead.Refused("no usable row (row=${query["row"]})")
    val key = query["item"]?.takeIf { it.isNotBlank() }
        ?: return ScreenCommandRead.Refused("no item named for row #$position")
    return ScreenCommandRead.Understood(ScreenCommand.PlayRow(position, key))
}

public interface ScreenTransport {
    public fun playPause()

    public fun back()

    public fun forward()

    public fun seekTo(positionMs: Long)

    public fun skip(next: Boolean)
}

public fun ScreenTransportCommand.runOn(transport: ScreenTransport): Unit = when (this) {
    ScreenTransportCommand.PlayPause -> transport.playPause()
    ScreenTransportCommand.Back -> transport.back()
    ScreenTransportCommand.Forward -> transport.forward()
    ScreenTransportCommand.Previous -> transport.skip(next = false)
    ScreenTransportCommand.Next -> transport.skip(next = true)
    is ScreenTransportCommand.SeekTo -> transport.seekTo(positionMs)
}

public enum class ScreenRowPlayed(public val word: String) {
    UNPLAYED("unplayed"),
    PART("part"),
    PLAYED("played"),
}

public data class ScreenQueueRow(
    val key: String,
    val position: Int,
    val title: String,
    val facts: List<String>,
    val length: String?,
    val thumbnail: String?,
    val played: ScreenRowPlayed,
    val current: Boolean,
    val blurred: Boolean = false,
)

public data class ScreenQueuePage(
    val version: Long,
    val total: Int,
    val current: Int?,
    val from: Int,
    val rows: List<ScreenQueueRow>,
)

public interface ScreenQueue {
    public fun version(): Long

    public fun page(from: Int?, count: Int): ScreenQueuePage

    public fun play(position: Int, key: String): String?

    public fun startCurrent(): String?

    public fun nextIsComing(): Boolean = false
}

public object ScreenQueues {
    @Volatile
    public var current: ScreenQueue? = null
        private set

    public fun use(queue: ScreenQueue) {
        val before = if (current == null) "none offered before" else "it replaces the one offered before"
        current = queue
        Diag.log("screen", "dewidebug the phone's queue is offered to PC screen pages ($before)")
    }
}

public fun queuePageJson(page: ScreenQueuePage): String = buildString {
    append("""{"version":${page.version},"total":${page.total},"current":${page.current ?: "null"},""")
    append(""""from":${page.from},"rows":[""")
    page.rows.forEachIndexed { index, row ->
        if (index > 0) append(',')
        append("""{"key":${quoted(row.key)},"pos":${row.position},"title":${quoted(row.title)},""")
        append(""""facts":${row.facts.joinToString(",", "[", "]") { quoted(it) }},""")
        append(""""length":${row.length?.let(::quoted) ?: "null"},""")
        append(""""thumb":${row.thumbnail?.let(::quoted) ?: "null"},"blur":${row.blurred},""")
        append(""""played":${quoted(row.played.word)},"current":${row.current}}""")
    }
    append("]}")
}
