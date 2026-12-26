package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.ui.inbox.NewFromPhonesTile
import com.dewijones92.totum.ui.karaoke.KaraokeTile

@Composable
internal fun LibraryTiles(
    container: AppContainer,
    onOpenKidTv: () -> Unit,
    onOpenPhoneMedia: () -> Unit,
    onOpenTrip: () -> Unit,
    onOpenLongOnes: () -> Unit,
    onOpenNewFromPhones: () -> Unit,
) {
    KidTvTile(container, onSetUp = onOpenKidTv)
    TreatTile(container)
    PhoneMediaTile(onOpen = onOpenPhoneMedia)
    TripTile(container, onOpen = onOpenTrip)
    LongOnesTile(container, onOpen = onOpenLongOnes)
    NewFromPhonesTile(container, onOpen = onOpenNewFromPhones)
}

@Composable
internal fun SingAndPlayTiles(karaoke: Karaoke, onOpenKaraoke: () -> Unit, onOpenKidsCorner: () -> Unit) {
    Column {
        KaraokeTile(karaoke, onOpen = onOpenKaraoke)
        KidsCornerTile(onOpen = onOpenKidsCorner)
    }
}
