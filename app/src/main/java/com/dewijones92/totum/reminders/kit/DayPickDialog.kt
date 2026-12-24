package com.dewijones92.totum.reminders.kit

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
internal class DaysFrom(private val first: LocalDate) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean = !dayAt(utcTimeMillis).isBefore(first)

    override fun isSelectableYear(year: Int): Boolean = year >= first.year
}

internal fun millisOf(day: LocalDate): Long = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

internal fun dayAt(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPickDialog(initial: LocalDate, first: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = millisOf(maxOf(initial, first)),
        yearRange = first.year..DatePickerDefaults.YearRange.last,
        selectableDates = remember(first) { DaysFrom(first) },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = { state.selectedDateMillis?.let { onPick(dayAt(it)) } },
                modifier = Modifier.testTag("day-picker-ok"),
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("day-picker-cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) { DatePicker(state) }
}
