@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.KidsVoice

@Composable
internal fun Framed(
    look: Look,
    sign: Sign,
    asked: Clip?,
    voice: KidsVoice,
    onHome: () -> Unit,
    modifier: Modifier = Modifier,
    below: Dp = 0.dp,
    board: @Composable BoxScope.() -> Unit,
) = Column(modifier) {
    if (look.room.wide) {
        val sides = if (look.room.large) LARGE_SIDES else if (look.room.flags) FLAG_SIDES else SIDES
        Row(Modifier.weight(1f).padding(horizontal = EDGE).padding(top = EDGE)) {
            Column(Modifier.zIndex(1f).width(sides.first).fillMaxHeight(), Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LanguageSign(sign, look.room)
                    if (look.room.flags) OtherFlags(sign)
                }
                if (asked != null) Teller(asked, voice, look) else MangoStandsBy(look)
            }
            Box(Modifier.weight(1f), content = board)
            Box(Modifier.width(sides.second), contentAlignment = Alignment.TopEnd) { HomeButton(onHome) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = EDGE)) {
            Spacer(Modifier.size(CORNER))
            Row(
                horizontalArrangement = Arrangement.spacedBy(EDGE, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                LanguageSign(sign, look.room)
                if (look.room.flags) OtherFlags(sign)
            }
            HomeButton(onHome)
        }
        Box(Modifier.weight(1f).padding(horizontal = EDGE), content = board)
        Box(Modifier.heightIn(min = below)) {
            val place = Modifier.padding(start = EDGE, top = EDGE)
            if (asked != null) Teller(asked, voice, look, place) else if (below > 0.dp) MangoStandsBy(look, place)
        }
    }
}

private val SIDES = 148.dp to 148.dp
private val FLAG_SIDES = 184.dp to 88.dp
private val LARGE_SIDES = 236.dp to 88.dp
