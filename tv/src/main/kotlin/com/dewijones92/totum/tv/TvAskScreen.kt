package com.dewijones92.totum.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
internal fun Ask(ask: TvAsk, ready: TvReady) = Middle {
    when (ask) {
        TvAsk.OPEN_THE_PAGE -> {
            Big(stringResource(R.string.ask_title))
            Line(stringResource(R.string.ask_why))
            TvButton(stringResource(R.string.ask_open), first = true, onClick = ready::openThePage)
            TvButton(stringResource(R.string.ask_not_now), onClick = ready::answered)
        }
        TvAsk.THERE_IS_NO_PAGE -> {
            Big(stringResource(R.string.ask_no_page))
            Line(stringResource(R.string.ask_no_page_how))
            TvButton(stringResource(R.string.ask_understood), first = true, onClick = ready::answered)
        }
    }
}
