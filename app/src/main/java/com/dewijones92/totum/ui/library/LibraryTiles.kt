package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.inbox.NewFromPhonesTile

@Composable
internal fun LibraryTiles(
    container: AppContainer,
    onOpenKidTv: () -> Unit,
    onOpenKidsCorner: () -> Unit,
    onOpenPhoneMedia: () -> Unit,
    onOpenTrip: () -> Unit,
    onOpenLongOnes: () -> Unit,
    onOpenNewFromPhones: () -> Unit,
) {
    KidTvTile(container, onSetUp = onOpenKidTv)
    KidsCornerTile(onOpen = onOpenKidsCorner)
    TreatTile(container)
    PhoneMediaTile(onOpen = onOpenPhoneMedia)
    TripTile(container, onOpen = onOpenTrip)
    LongOnesTile(container, onOpen = onOpenLongOnes)
    NewFromPhonesTile(container, onOpen = onOpenNewFromPhones)
}
