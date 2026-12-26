package com.dewijones92.totum.tv

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
internal fun Ask(ask: TvAsk, ready: TvReady) = Middle {
    when (ask) {
        TvAsk.OPEN_THE_PAGE -> {
            Big(stringResource(R.string.ask_title))
            Line(stringResource(R.string.ask_why))
            Button(onClick = ready::openThePage) { Text(stringResource(R.string.ask_open)) }
            Button(onClick = ready::answered) { Text(stringResource(R.string.ask_not_now)) }
        }
        TvAsk.THERE_IS_NO_PAGE -> {
            Big(stringResource(R.string.ask_no_page))
            Line(stringResource(R.string.ask_no_page_how))
            Button(onClick = ready::answered) { Text(stringResource(R.string.ask_understood)) }
        }
    }
}
