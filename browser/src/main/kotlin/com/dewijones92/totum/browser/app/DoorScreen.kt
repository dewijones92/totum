package com.dewijones92.totum.browser.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.browser.DoorAnswer
import com.dewijones92.totum.browser.WhyShut

@Composable
internal fun DoorScreen(shut: DoorAnswer.Shut?, onAgain: () -> Unit, onWithoutThePage: () -> Unit) {
    val says = when (shut?.why) {
        null -> R.string.door_asking
        WhyShut.KID_LOCK -> R.string.door_kid_lock
        WhyShut.TOTUM_DOES_NOT_ANSWER -> R.string.door_no_answer
        WhyShut.HOME_NETWORK -> R.string.door_home
        WhyShut.NOT_A_PAGE -> R.string.door_not_a_page
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(says), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            when (shut?.why) {
                null -> Unit
                WhyShut.KID_LOCK, WhyShut.TOTUM_DOES_NOT_ANSWER ->
                    Button(onClick = onAgain) { Text(stringResource(R.string.door_again)) }
                WhyShut.HOME_NETWORK, WhyShut.NOT_A_PAGE ->
                    Button(onClick = onWithoutThePage) { Text(stringResource(R.string.door_open)) }
            }
        }
    }
}
