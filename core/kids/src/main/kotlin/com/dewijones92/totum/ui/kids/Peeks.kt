package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.R

@Composable
internal fun MangoStandsBy(look: Look, modifier: Modifier = Modifier, small: Boolean = false) {
    val mascot = LocalMango.current ?: return
    val practice = LocalPractice.current
    if (LocalMangoIsElsewhere.current) {
        return Box(modifier) { if (practice.canShow) ShowMeAgain(SIGN) { practice.showAgain() } }
    }
    val high = if (small) SMALL_MANGO else look.room.teller * WITH_ROOM_TO_JUMP
    val name = stringResource(R.string.kids_mango)
    Box(modifier) {
        MangoHere(mascot, look.clock, Modifier.height(high), name) { practice.showAgain() }
        if (practice.canShow) {
            ShowMeAgain(signBeside(high), Modifier.align(Alignment.BottomEnd)) { practice.showAgain() }
        }
    }
}

internal fun signBeside(mango: Dp): Dp = maxOf(mango * OF_MANGO, SMALLEST_SIGN)

internal val SIGN = 64.dp
private val SMALLEST_SIGN = 30.dp
private const val OF_MANGO = 0.36f
private val SMALL_MANGO = 72.dp
