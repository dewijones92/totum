package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.browser.BrowserTile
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
internal fun SingAndPlayTiles(
    container: AppContainer,
    onOpenKaraoke: () -> Unit,
    onOpenKidsCorner: () -> Unit,
) {
    Column {
        BrowserTile(container.browser)
        KaraokeTile(container.karaoke, onOpen = onOpenKaraoke)
        KidsCornerTile(container.kidsCorner, onOpen = onOpenKidsCorner)
    }
}
