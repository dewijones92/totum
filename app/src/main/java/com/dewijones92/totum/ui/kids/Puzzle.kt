@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Sorting
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening

internal class Bench(private val board: Board, private val many: Int, low: Boolean = false) {
    val aside = low || board.wide > board.high * 1.2f
    private val across = if (aside && (low || many in EVEN)) 2 else 3
    private val square = if (aside && across == 3 && board.wide < board.high * 1.7f) 0.19f else 0.25f
    private val step = if (low) board.wide / 3 else (square + 0.02f) * board.side
    private val wide = if (low) step * 0.92f else square * board.side
    private val tall = if (low) minOf(board.high * 0.79f / many, wide * 0.6f) else wide
    private val up = if (low) tall + board.side * 0.02f else step * 1.1f
    private val rows = (many + across - 1) / across
    val piece = Size(wide, tall)
    val share: Float = tall / board.side
    val shareAcross: Float = wide / board.side
    val room: Rect
        get() = if (aside) {
            Rect(0f, 0f, board.wide - step * across, board.high)
        } else {
            Rect(0f, 0f, board.wide, board.high - step * rows - 0.03f * board.side)
        }

    fun waits(slot: Int): Dot {
        val row = slot / across
        val inRow = minOf(across, many - row * across)
        val floor = board.high * FLOOR
        val at = if (aside) {
            val middle = board.wide - step * across / 2f
            Offset(middle + (slot % across - (inRow - 1) / 2f) * step, floor - row * minOf(up, board.high / rows))
        } else {
            Offset(board.wide * (slot % across + 0.5f) / inRow, floor - row * step)
        }
        return Dot(at.x / board.wide, at.y / board.high)
    }

    companion object {
        const val FLOOR = 0.98f
        private val EVEN = setOf(1, 2, 4)
    }
}

internal class PuzzleLook(
    val act: Act,
    val tag: String,
    val word: (Int) -> String,
    val goes: (Int) -> Dot,
    val reach: Float = 0.34f,
    val holds: ((Dot) -> Int?)? = null,
    val noise: Noise = Noise.POP,
    val asksOn: Boolean = true,
    val atLast: List<String> = emptyList(),
    val thanks: (Int) -> String = word,
)

@Composable
internal fun Puzzling(
    board: Board,
    bench: Bench,
    sorting: Sorting,
    look: PuzzleLook,
    travels: Travels,
    onPut: (Sorting) -> Unit,
    piece: @Composable BoxScope.(Int, Dp) -> Unit,
) {
    val practice = LocalPractice.current
    fun put(nth: Int, place: Int?): Boolean {
        val next = place?.let { sorting.put(nth, it) } ?: sorting
        val fits = next != sorting
        val then = next.asked?.takeIf { look.asksOn }?.let(look.word)
        val last = if (next.done) look.atLast else emptyList()
        val noise = if (fits) look.noise else Noise.NUDGE
        val said = if (fits) look.thanks(nth) else look.word(nth)
        travels.say((listOfNotNull(said, then) + last).distinct(), after = noise)
        travels.tells(if (fits) Happening.InPlace else Happening.SomethingElse)
        if (fits) onPut(next)
        if (next.done) practice.done(look.act)
        return fits
    }
    val side = maxOf(board.share(bench.share), if (bench.share < bench.shareAcross) 48.dp else 64.dp)
    val wide = maxOf(board.share(bench.shareAcross), side)
    val goals = sorting.places.map { Goal(look.goes(it), open = it in sorting.open) }
    sorting.pieces.indices.filter { it !in sorting.placed }.forEach { nth ->
        key(nth) {
            Carried(
                board = board,
                at = bench.waits(sorting.slots[nth]),
                side = side,
                wide = wide,
                spoken = Words.written(travels.clip(look.word(nth))),
                tag = "${look.tag}$nth",
                lands = Landing(
                    goals = goals,
                    reach = look.reach,
                    holds = look.holds,
                    fits = { sorting.fits(nth, sorting.places[it]) },
                ) { place, _ -> put(nth, sorting.places[place]) },
                onTap = { if (!put(nth, sorting.pieces[nth].goesTo)) practice.missed() },
            ) { piece(nth, side) }
        }
    }
    val asked = sorting.asked ?: return
    val place = checkNotNull(sorting.pieces[asked].goesTo)
    val waits = bench.waits(sorting.slots[asked])
    val from = board.middleOf(waits, bench.share)
    val around = Ringed(waits, wide, side, thing = "${look.tag}$asked")
    Helping(sorting.placed, board, from, look.goes(place), look.act, around) { put(asked, place) }
}

@Composable
internal fun Silhouette(
    drawn: String,
    side: Dp,
    colour: Color,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    spoken: String? = null,
) {
    val picture = rememberPicture(drawn) ?: return
    Image(
        bitmap = picture,
        contentDescription = spoken,
        colorFilter = ColorFilter.tint(colour),
        alpha = alpha,
        modifier = modifier.size(side),
    )
}
