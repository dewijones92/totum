package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.parts.PartDoors
import com.dewijones92.totum.parts.PartPlace
import com.dewijones92.totum.parts.PartWay
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.parts.has
import com.dewijones92.totum.parts.newsOf

@Composable
internal fun rememberPartOpener(container: AppContainer, way: PartWay): (TotumPart) -> Unit {
    val context = LocalContext.current
    return remember(container, context, way) {
        val doors = PartDoors(container)
        val open: (TotumPart) -> Unit = { doors.open(context, it, way) }
        open
    }
}

@Composable
internal fun partsHere(container: AppContainer): List<TotumPart> {
    val karaoke by container.karaoke.settings.collectAsStateWithLifecycle()
    return remember(container, karaoke) { TotumPart.entries.filter(container::has) }
}

@Composable
internal fun partIcons(container: AppContainer): List<PartIcon> =
    partsHere(container).filter { it.place == PartPlace.GRID }.map { PartIcon(it, newsOf(it, container)) }
