@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky

@Composable
internal fun RoundPlace(
    stop: Stop?,
    voyage: Voyage,
    side: Dp,
    modifier: Modifier = Modifier,
    open: Boolean = true,
    theGames: @Composable () -> Unit = {},
) = Box(modifier.size(side)) {
    Box(
        Modifier
            .fillMaxSize()
            .shadow(side * 0.04f, CircleShape)
            .clip(CircleShape)
            .drawWithContent {
                worldOf(stop)
                drawContent()
                if (!open) drawRect(KidsLight, alpha = 0.5f)
            },
    ) { if (stop == null) theGames() else with(stop.look) { Tile(side, voyage) } }
    Spacer(Modifier.fillMaxSize().border(side * 0.045f, KidsLight, CircleShape))
}

private fun DrawScope.worldOf(stop: Stop?) {
    drawRect(stop?.look?.sky ?: KidsMeadowSky[1])
    val ground = stop?.look?.ground ?: KidsMeadowNear.first()
    drawOval(ground, Offset(-size.width * 0.15f, size.height * 0.64f), Size(size.width * 1.3f, size.height * 0.75f))
}
