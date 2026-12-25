package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.targets.PlacesFromDevices

internal val LocalOtherPlaces = staticCompositionLocalOf<PlacesFromDevices?> { null }

@Composable
internal fun otherPlaceOf(id: MediaItemId): OtherPlace? {
    val places = LocalOtherPlaces.current ?: return null
    val others by places.others.collectAsStateWithLifecycle()
    return others[id.value]
}
