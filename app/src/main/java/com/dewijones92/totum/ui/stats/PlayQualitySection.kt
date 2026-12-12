package com.dewijones92.totum.ui.stats

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.stats.DayQuality
import com.dewijones92.totum.stats.TargetMinutes
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun dayTitle(day: DayQuality): String =
    DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()).format(day.day)

private const val MS_PER_SECOND_F = 1_000.0

internal fun LazyListScope.playQuality(days: List<DayQuality>) {
    item { SectionTitle(R.string.play_quality_title) }
    if (days.isEmpty()) {
        item { Hint(R.string.play_quality_none) }
        return
    }
    items(days, key = { "play-quality-${it.day}" }) { DayQualityCard(it) }
    item { Hint(R.string.play_quality_hint) }
}

@Composable
private fun DayQualityCard(day: DayQuality) = StatCard(dayTitle(day)) {
    StatLine(stringResource(R.string.play_quality_plays), day.plays.toString())
    if (day.neverStarted > 0) {
        Text(
            pluralStringResource(R.plurals.play_quality_never_started, day.neverStarted, day.neverStarted),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    StatLine(stringResource(R.string.play_quality_stalls), day.stalls.toString())
    StatLine(stringResource(R.string.play_quality_buffering), heard(day.bufferingMs))
    StatLine(
        stringResource(R.string.play_quality_median_start),
        day.medianStartMs?.let { stringResource(R.string.play_quality_seconds, it / MS_PER_SECOND_F) } ?: DASH,
    )
    StatLine(
        stringResource(R.string.play_quality_remembered),
        if (day.withBothHeights == 0) {
            DASH
        } else {
            stringResource(R.string.play_quality_remembered_value, day.atOrAboveRemembered, day.withBothHeights)
        },
    )
    StatLine(stringResource(R.string.play_quality_weak), heard(day.weakMs))
}

internal fun LazyListScope.targetTime(targets: List<TargetMinutes>) {
    item { SectionTitle(R.string.tv_time_title) }
    if (targets.isEmpty()) {
        item { Hint(R.string.tv_time_none) }
        return
    }
    items(targets, key = { "tv-time-${it.targetKind}-${it.target}" }) { row ->
        StatLine(
            "${row.target} (${row.targetKind.lowercase()})",
            stringResource(R.string.tv_time_line, heard(row.todayMs), heard(row.weekMs)),
            Modifier.testTag("tv-time-${row.target}"),
        )
    }
    item { Hint(R.string.tv_time_hint) }
}
