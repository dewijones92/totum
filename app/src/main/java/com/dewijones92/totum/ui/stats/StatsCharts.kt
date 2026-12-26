package com.dewijones92.totum.ui.stats

import androidx.annotation.PluralsRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dewijones92.totum.R
import com.dewijones92.totum.stats.Bar
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlin.math.ceil

@Composable
internal fun BarChart(bars: List<Bar>, byHours: Boolean, @PluralsRes counted: Int, onBar: (Bar) -> Unit) {
    val values = bars.map { if (byHours) it.heardMs.toFloat() else it.plays.toFloat() }
    val top = values.maxOrNull()?.takeIf { it > 0 } ?: 1f
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(CHART_HEIGHT).testTag(STATS_CHART_TAG)) {
            bars.forEachIndexed { index, bar ->
                val worth = if (byHours) heard(bar.heardMs) else pluralStringResource(counted, bar.plays, bar.plays)
                val spoken = stringResource(R.string.stats_bar_spoken, spokenBarName(bar.key, locale), worth)
                OneBar(
                    values[index] / top,
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(onClickLabel = stringResource(R.string.stats_bar_open), role = Role.Button) {
                            onBar(bar)
                        }
                        .semantics { contentDescription = spoken },
                )
            }
        }
        BarLabels(bars.map { it.label })
    }
}

@Composable
private fun BarLabels(labels: List<String>) = Layout(
    content = {
        labels.forEach { label ->
            Text(
                label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    },
    modifier = Modifier.fillMaxWidth().clearAndSetSemantics { testTag = STATS_LABELS_TAG },
) { measurables, constraints ->
    val words = measurables.map { it.measure(Constraints()) }
    val widest = words.maxOfOrNull { it.width } ?: 0
    val room = constraints.maxWidth
    val shown = labelsShown(words.size, room.toFloat(), widest + LABEL_GAP.toPx())
    layout(room, words.maxOfOrNull { it.height } ?: 0) {
        shown.forEach { index ->
            val left = room * index / words.size
            if (index == 0 || left + words[index].width <= room) words[index].placeRelative(left, 0)
        }
    }
}

internal fun labelsShown(bars: Int, room: Float, eachNeeds: Float): IntProgression {
    val barWidth = room / bars.coerceAtLeast(1)
    val toFit = if (barWidth > 0) ceil(eachNeeds / barWidth).toInt() else bars
    return 0 until bars step maxOf(1, bars / MAX_LABELS, toFit)
}

@Composable
private fun OneBar(share: Float, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val left = size.width * BAR_GAP / 2
        val width = size.width * (1 - BAR_GAP)
        val height = size.height * share
        val rounding = CornerRadius(width * BAR_ROUNDING)
        drawRoundRect(track, Offset(left, 0f), Size(width, size.height), rounding)
        drawRoundRect(color, Offset(left, size.height - height), Size(width, height), rounding)
    }
}

@Composable
internal fun Heatmap(grid: List<List<Long>>) {
    val top = grid.maxOfOrNull { row -> row.maxOrNull() ?: 0 }?.takeIf { it > 0 } ?: 1
    val color = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val locale = LocalConfiguration.current.locales[0]
    val dayWidth = with(LocalDensity.current) { DAY_LABEL_WIDTH.toDp() }
    Column(
        Modifier.padding(horizontal = 16.dp).widthIn(max = dayWidth + (CELL_SIZE + CELL_GAP) * HOURS_A_DAY),
        verticalArrangement = Arrangement.spacedBy(CELL_GAP),
    ) {
        grid.forEachIndexed { day, hours ->
            val spoken = spokenDay(DayOfWeek.entries[day].getDisplayName(TextStyle.FULL, locale), hours)
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = spoken
                    testTag = heatmapDayTag(day)
                },
                horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    DayOfWeek.entries[day].getDisplayName(TextStyle.NARROW, locale),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(dayWidth),
                )
                hours.forEach { ms ->
                    val share = ms.toFloat() / top
                    Box(
                        Modifier
                            .weight(1f)
                            .height(CELL_SIZE)
                            .background(
                                if (ms == 0L) empty else color.copy(alpha = MIN_ALPHA + (1 - MIN_ALPHA) * share),
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun spokenDay(day: String, hours: List<Long>): String {
    val busiest = busiestHour(hours) ?: return stringResource(R.string.stats_day_nothing_spoken, day)
    return stringResource(R.string.stats_day_spoken, day, heard(hours.sum()), spokenHour(busiest))
}

internal const val STATS_CHART_TAG = "stats-chart"
internal const val STATS_LABELS_TAG = "stats-chart-labels"
internal fun heatmapDayTag(day: Int) = "stats-heatmap-$day"
private val CHART_HEIGHT = 140.dp
private val CELL_SIZE = 11.dp
private val CELL_GAP = 2.dp
private val DAY_LABEL_WIDTH = 14.sp
private val LABEL_GAP = 4.dp
private const val HOURS_A_DAY = 24
private const val BAR_GAP = 0.25f
private const val BAR_ROUNDING = 0.25f
private const val MAX_LABELS = 8
private const val MIN_ALPHA = 0.2f
