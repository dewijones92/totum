package com.dewijones92.totum.tv

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.playback.cast.tv.dlna.Sender

@Composable
internal fun Settings(
    phones: Int,
    ready: TvReady,
    others: TvOthers,
    onForgetPhones: () -> Unit,
    onForget: (Sender) -> Unit,
    onBack: () -> Unit,
) = Middle(gap = 12.dp) {
    BackHandler(onBack = onBack)
    Big(stringResource(R.string.settings_title), MaterialTheme.typography.displaySmall)
    CarefulButton(
        stringResource(if (ready.wanted) R.string.ready_always_on else R.string.ready_always_off),
        again = stringResource(R.string.ready_off_sure).takeIf { ready.wanted },
        first = true,
        onSure = ready::turn,
    )
    CarefulButton(
        stringResource(if (others.wanted) R.string.others_on else R.string.others_off),
        again = stringResource(R.string.others_off_sure).takeIf { others.wanted },
        onSure = others::turn,
    )
    if (phones > 0) {
        CarefulButton(
            pluralStringResource(R.plurals.waiting_forget, phones, phones),
            again = stringResource(R.string.waiting_forget_sure),
            onSure = onForgetPhones,
        )
    }
    others.allowed().forEach { sender ->
        key(sender.address) {
            CarefulButton(
                stringResource(R.string.others_forget, sender.name, sender.address),
                again = stringResource(R.string.others_forget_sure),
                onSure = { onForget(sender) },
            )
        }
    }
    Line(stringResource(R.string.others_which), style = MaterialTheme.typography.titleMedium)
    TvButton(stringResource(R.string.settings_back), onClick = onBack)
}

@Composable
internal fun Asking(sender: Sender, onAnswer: (Sender, Boolean) -> Unit) = Middle {
    Big(stringResource(R.string.asking_title, sender.name))
    Line(stringResource(R.string.asking_why, sender.address))
    key(sender.address) {
        TvButton(stringResource(R.string.asking_no), first = true, onClick = { onAnswer(sender, false) })
        TvButton(stringResource(R.string.asking_yes), onClick = { onAnswer(sender, true) })
    }
}
