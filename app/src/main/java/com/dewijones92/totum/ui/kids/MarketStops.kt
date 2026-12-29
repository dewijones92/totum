@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Feeling
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Mixed
import com.dewijones92.totum.kids.NightMarket
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Sorting
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun StallStop(travels: Travels, look: Look) {
    var serving by remember { mutableStateOf(NightMarket.customers(travels.step(Game.COUNT), Random)) }
    val asked = serving.asked
    WholeStop(
        travels = travels,
        look = look,
        asked = FRUIT.word(asked ?: serving.orders.last()),
        done = serving.done,
        first = asked?.let(FRUIT::asks).orEmpty(),
        ground = { MarketNight() },
    ) { board -> Serves(board, serving, FRUIT, travels, look) { serving = it } }
}

private val FRUIT = ServeLook(
    act = Act.SERVE,
    tag = KIDS_FRUIT_TAG,
    goods = NightMarket.FRUIT,
    guests = listOf("🐰", "🐵", "🐻"),
    noise = Noise.POP,
)

@Composable
internal fun LanternsStop(travels: Travels, look: Look) {
    var pattern by remember { mutableStateOf(NightMarket.lanterns(travels.step(Game.PAIRS), Random)) }
    val practice = LocalPractice.current
    val colours = pattern.colours
    fun word(colour: Int) = Mixed.entries[colour].word.value
    fun hang(nth: Int): Boolean {
        val asked = pattern.asked ?: return false
        val next = pattern.hang(colours[nth])
        val fits = next != pattern
        val said = listOfNotNull(word(asked), "lantern".takeIf { next.done })
        travels.say(said, after = if (fits) Noise.POP else Noise.NUDGE)
        if (next.done) practice.done(Act.PATTERN)
        pattern = next
        return fits
    }
    WholeStop(
        travels = travels,
        look = look,
        asked = "lantern",
        done = pattern.done,
        first = pattern.row.take(pattern.hung).map(::word),
        ground = { MarketNight() },
    ) { board ->
        val bench = remember(board) { Bench(board, colours.size) }
        val rope = remember(board) { RopeIn(board, bench.room, pattern.row.size) }
        val thick = Stroke(board.side * 0.012f)
        Spacer(Modifier.fillMaxSize().drawBehind { drawPath(rope.line, KidsTrunk, style = thick) })
        pattern.row.forEachIndexed { nth, colour ->
            val side = board.share(rope.share)
            val swings = Modifier.graphicsLayer {
                rotationZ = sin(look.clock.floatValue * if (pattern.done) 4f else 1.2f + nth * 0.1f) * 4f
            }
            Lantern(
                colour = MIXED[colour].takeIf { nth < pattern.hung },
                side = side,
                modifier = Modifier.standing(board, side) { rope.foot(nth) }.then(swings),
            )
        }
        val asked = pattern.asked
        val to = board.middleOf(rope.foot(minOf(pattern.hung, pattern.row.lastIndex)), rope.share)
        val asks = Asks(pattern.hung, asked?.let(colours::indexOf), to) { colours[it] == asked }
        val offers = OfferLook(Act.PATTERN, KIDS_LANTERN_TAG, { word(colours[it]) })
        Offering(board, bench, colours.size, asks, offers, travels, ::hang) { nth, side ->
            Lantern(MIXED[colours[nth]], side)
        }
    }
}

private class RopeIn(private val board: Board, private val room: Rect, private val many: Int) {
    private val slot = room.width * 0.98f / many
    private val side = minOf(slot, room.height * 0.4f)
    val share: Float = side / board.side
    val line: Path = Path().apply {
        moveTo(room.left, hangs(0f))
        repeat(LINKS) { nth -> ((nth + 1f) / LINKS).let { lineTo(room.left + room.width * it, hangs(it)) } }
    }

    private fun hangs(along: Float): Float =
        room.top + room.height * (0.12f + 0.42f * along * (1f - along))

    fun foot(nth: Int): Dot {
        val along = (nth + 0.5f) / many
        return board.dot(Offset(room.left + room.width * along, hangs(along) + side * 0.92f))
    }

    private companion object {
        const val LINKS = 24
    }
}

@Composable
internal fun FeelingsStop(travels: Travels, look: Look) {
    val step = remember { travels.step(Game.FIND) }
    var friends by remember { mutableStateOf(NightMarket.feelings(step, Random)) }
    fun word(nth: Int) = friends.pieces[nth].kind.let { kind ->
        Feeling.entries.getOrNull(kind)?.word?.value ?: OTHER_WORDS[kind - Feeling.entries.size]
    }
    val asked = friends.asked?.let(::word) ?: "happy"
    WholeStop(travels, look, asked, friends.done, ground = { MarketNight() }) { board ->
        val bench = remember(board) { Bench(board, friends.pieces.size) }
        val seats = remember(board) { SeatsIn(board, bench.room) }
        friends.places.forEach { place ->
            val side = board.share(seats.share)
            val feeling = friends.feels(place)
            val happy = friends.placed.any { friends.pieces[it].goesTo == place }
            Box(Modifier.standing(board, side) { seats.foot(place) }.testTag("$KIDS_SEAT_TAG$place")) {
                Hopping(if (happy) "😀" else feeling.drawn, side, now = happy, look)
            }
        }
        val waits = friends.asked?.let { friends.pieces[it] }
        if (waits != null && NightMarket.isShown(step)) {
            val side = board.share(seats.share * 0.62f)
            val over = Modifier.standing(board, side) { seats.over(checkNotNull(waits.goesTo)) }
            Box(over.drawBehind { drawCircle(KidsLight, size.width * 0.5f) }, Alignment.Center) {
                Drawn(Feeling.entries[waits.kind].helps, side * 0.66f)
            }
        }
        val puzzle = PuzzleLook(
            act = Act.COMFORT,
            tag = KIDS_HELP_TAG,
            word = ::word,
            goes = { board.middleOf(seats.foot(it), seats.share) },
            reach = 0.4f,
            thanks = { "happy" },
        )
        Puzzling(board, bench, friends, puzzle, travels, { friends = it }) { nth, side ->
            Drawn(helpOf(friends.pieces[nth].kind), side)
        }
    }
}

private fun Sorting.feels(place: Int): Feeling = Feeling.entries[pieces.first { it.goesTo == place }.kind]

private fun helpOf(kind: Int): String =
    Feeling.entries.getOrNull(kind)?.helps ?: NightMarket.OTHERS[kind - Feeling.entries.size]

private class SeatsIn(private val board: Board, private val room: Rect) {
    private val side = minOf(room.width / 3.1f, room.height * 0.52f)
    private val lifted = ((room.height - side * 1.7f) * 0.5f).coerceIn(room.height * 0.06f, room.height * 0.16f)
    val share: Float = side / board.side

    private fun at(nth: Int) =
        Offset(room.center.x + (nth - 1) * room.width / 3.05f, room.bottom - lifted)

    fun foot(nth: Int): Dot = board.dot(at(nth))

    fun over(nth: Int): Dot = board.dot(at(nth) - Offset(0f, side * 1.02f))
}

private val OTHER_WORDS = listOf("drum", "soap", "guitar")
internal const val KIDS_FRUIT_TAG = "kids-fruit-for-"
internal const val KIDS_LANTERN_TAG = "kids-lantern-"
internal const val KIDS_HELP_TAG = "kids-help-"
internal const val KIDS_SEAT_TAG = "kids-seat-"
