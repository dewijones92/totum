package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

@Composable
fun SearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    onSearchKey: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    suffix: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = clearButton(query, onClear = { onQueryChange("") }),
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = trailingIcon,
        suffix = suffix,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearchKey() }),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = inset, vertical = 6.dp),
    )
}

private fun clearButton(query: String, onClear: () -> Unit): (@Composable () -> Unit)? {
    if (query.isEmpty()) return null
    return {
        IconButton(onClick = onClear) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.filter_clear))
        }
    }
}

@Composable
fun SearchBox(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    recentsScope: String,
    worthKeeping: Boolean,
    why: String,
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    suffix: (@Composable () -> Unit)? = null,
    onClear: () -> Unit = { onQueryChange("") },
    showTips: Boolean = false,
) {
    val recents = rememberRecentSearches(recentsScope)
    var tipsOpen by rememberSaveable { mutableStateOf(false) }
    KeepWhenSettled(recents, query, worthKeeping = worthKeeping, why = why)
    Column {
        SearchPill(
            query = query,
            onQueryChange = onQueryChange,
            hint = hint,
            onSearchKey = { recents?.record(query, "the keyboard's search key") },
            modifier = modifier,
            inset = inset,
            suffix = suffix,
            trailingIcon = when {
                query.isNotEmpty() -> clearButton(query, onClear)
                showTips -> {
                    { SearchTipsButton(onClick = { tipsOpen = true }) }
                }
                else -> null
            },
        )
        if (query.isEmpty()) RecentSearchChips(recents, onPick = onQueryChange, inset = inset)
    }
    if (tipsOpen) SearchTipsSheet(onDismiss = { tipsOpen = false })
}
