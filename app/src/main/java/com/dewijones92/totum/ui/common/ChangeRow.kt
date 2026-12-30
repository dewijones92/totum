package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.update.NewChange
import com.dewijones92.totum.data.update.PlainWords

const val CHANGE_ROW_TAG = "whats-new-change"

/** One change, the same on the card and on the page: what it is and how it is now, and a tap tells the rest. */
@Composable
internal fun ChangeRow(change: NewChange, modifier: Modifier = Modifier) {
    val words = change.words
    if (words == null) {
        Text(change.title, style = MaterialTheme.typography.bodyMedium, modifier = modifier.padding(vertical = 8.dp))
        return
    }
    var open by rememberSaveable(change.title, change.merged.toEpochMilli()) { mutableStateOf(false) }
    Column(modifier) {
        Opener(
            open = open,
            onToggle = { open = !open },
            show = R.string.whats_new_tell_more,
            hide = R.string.whats_new_tell_less,
            modifier = Modifier.testTag(CHANGE_ROW_TAG),
        ) { place ->
            Column(place.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(change.title, style = MaterialTheme.typography.titleSmall)
                Text(words.now, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (open) TheRest(words)
    }
}

@Composable
private fun TheRest(words: PlainWords) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
    ) {
        Told(R.string.whats_new_before, words.before)
        Told(R.string.whats_new_why, words.why)
        if (words.steps.isNotEmpty()) {
            Told(R.string.whats_new_where, words.steps.mapIndexed { at, step -> "${at + 1}. $step" }.joinToString("\n"))
        }
        words.tryThis?.let { Told(R.string.whats_new_try, it) }
    }
}

@Composable
private fun Told(@StringRes label: Int, text: String) {
    Column {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
