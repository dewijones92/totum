package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

const val SEARCH_TIPS_BUTTON_TAG: String = "search-tips-button"
const val SEARCH_TIPS_SHEET_TAG: String = "search-tips-sheet"

@Composable
fun SearchTipsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.testTag(SEARCH_TIPS_BUTTON_TAG),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
            contentDescription = stringResource(R.string.search_tips_action),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTipsSheet(onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { Diag.log("search", "dewidebug search tips opened") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag(SEARCH_TIPS_SHEET_TAG),
        ) {
            Text(
                text = stringResource(R.string.search_tips_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.search_tips_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_or_syntax),
                detail = stringResource(R.string.search_tips_or_detail),
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_exclude_syntax),
                detail = stringResource(R.string.search_tips_exclude_detail),
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_phrase_syntax),
                detail = stringResource(R.string.search_tips_phrase_detail),
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_group_syntax),
                detail = stringResource(R.string.search_tips_group_detail),
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_synonyms_syntax),
                detail = stringResource(R.string.search_tips_synonyms_detail),
            )
            TipRow(
                syntax = stringResource(R.string.search_tips_size_syntax),
                detail = stringResource(R.string.search_tips_size_detail),
            )
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.search_tips_done))
                }
            }
        }
    }
}

@Composable
private fun TipRow(syntax: String, detail: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(8.dp),
        ) {
            Text(
                text = syntax,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
