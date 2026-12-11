package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.captions.SECOND_CAPTION_LANGUAGES
import com.dewijones92.totum.settings.AppPreferences
import java.util.Locale

internal const val SECOND_CAPTION_TAG = "secondCaption"

@Composable
internal fun CaptionSettings(settings: AppPreferences.Settings, prefs: AppPreferences) {
    SectionTitle(stringResource(R.string.settings_captions_section))
    AnchoredRow(SettingsRow.SECOND_CAPTION) {
        SecondCaptionRow(settings.secondCaptionLanguage, settings.captions.language, prefs::setSecondCaptionLanguage)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecondCaptionRow(chosen: String?, first: String, onSelect: (String?) -> Unit) {
    val offered = SECOND_CAPTION_LANGUAGES.filter { it != first.substringBefore('-') || it == chosen }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.settings_second_caption), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.settings_second_caption_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = chosen == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.subtitles_off)) },
                modifier = Modifier.testTag("$SECOND_CAPTION_TAG:off"),
            )
            offered.forEach { code ->
                FilterChip(
                    selected = code == chosen,
                    onClick = { onSelect(code) },
                    label = { Text(stringResource(R.string.settings_second_caption_language, nameOf(code))) },
                    modifier = Modifier.testTag("$SECOND_CAPTION_TAG:$code"),
                )
            }
        }
    }
}

private fun nameOf(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }
