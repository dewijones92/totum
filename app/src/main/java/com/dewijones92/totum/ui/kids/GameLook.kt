package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Picture
import com.dewijones92.totum.kids.Round
import kotlin.reflect.KClass
import kotlin.reflect.cast

internal class Poses(val clock: FloatState, val lively: Lively) {
    fun of(manner: Manner, seed: Int): Pose = poseOf(manner, lively.at, clock.floatValue, seed)
}

internal abstract class GameLook<R : Round>(private val kind: KClass<R>) {
    abstract val drawn: String
    abstract val title: Int
    abstract val detail: Int
    abstract val place: Place
    open val atNight: Boolean = false

    @Composable
    abstract fun BoxScope.Tile(side: Dp, poses: Poses, land: Land)

    @Composable
    protected abstract fun Playing(round: R, clock: FloatState, onTap: (Int) -> Unit)

    protected abstract fun landscape(round: R): Place

    @Composable
    fun Board(round: Round, clock: FloatState, onTap: (Int) -> Unit) = Playing(kind.cast(round), clock, onTap)

    fun whereIs(round: Round): Place = landscape(kind.cast(round))
}

internal val Game.look: GameLook<*>
    get() = when (this) {
        Game.LISTEN -> ListenLook
        Game.FIND -> FindLook
        Game.COUNT -> CountLook
        Game.PAIRS -> PairsLook
    }

internal fun placeOf(round: Round): Place = round.game.look.whereIs(round)

internal val LocalAsked = compositionLocalOf<Clip?> { null }

@Composable
internal fun Pictures(round: Round, pictures: List<Picture>, clock: FloatState, onTap: (Int) -> Unit) {
    val feedback = LocalFeedback.current
    val hintSpot = LocalHintSpot.current
    PictureGrid(pictures.size) { spot, size ->
        val mark = markOf(round, spot, feedback)
        val wobble = if (mark == CardMark.TRY_AGAIN) feedback?.token ?: 0 else 0
        key(pictures[spot].word.id.value) {
            PictureCard(
                spot = spot,
                size = size,
                drawn = pictures[spot].drawn,
                spoken = spokenAs(pictures[spot], round),
                clock = clock,
                onTap = { onTap(spot) },
                language = round.language,
                word = pictures[spot].word.clip(round.language),
                asked = LocalAsked.current,
                mark = mark,
                hinted = hintSpot == spot && mark != CardMark.RIGHT,
                wobbleToken = wobble,
            )
        }
    }
}

internal fun spokenAs(picture: Picture, round: Round): String = picture.word.writtenIn(round.language)
