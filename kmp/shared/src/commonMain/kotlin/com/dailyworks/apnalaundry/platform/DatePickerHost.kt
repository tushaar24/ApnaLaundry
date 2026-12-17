package com.dailyworks.apnalaundry.platform

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dailyworks.apnalaundry.core.tr
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** One open date picker (Android opened the system dialog from a click; iOS shows it from [DatePickerHost]). */
internal data class DateAsk(val seedIso: String, val minIso: String?, val maxIso: String?, val onSet: (String) -> Unit)

internal object DatePickerRequests {
    var current by mutableStateOf<DateAsk?>(null)
    var time by mutableStateOf<TimeAsk?>(null)
}

internal data class TimeAsk(val h: Int, val m: Int, val onSet: (String) -> Unit)

/** Opens the time picker at [time24] ("HH:mm"); [onSet] gets the picked "HH:mm". */
fun showTimePicker(context: Context, time24: String, onSet: (String) -> Unit) {
    val parts = time24.split(":")
    DatePickerRequests.time = TimeAsk(parts.getOrNull(0)?.toIntOrNull() ?: 9, parts.getOrNull(1)?.toIntOrNull() ?: 0, onSet)
}

@Composable
private fun TimePickerHost() {
    val ask = DatePickerRequests.time ?: return
    val state = androidx.compose.material3.rememberTimePickerState(ask.h, ask.m, is24Hour = false)
    val close = { DatePickerRequests.time = null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(onClick = {
                ask.onSet(state.hour.toString().padStart(2, '0') + ":" + state.minute.toString().padStart(2, '0'))
                close()
            }) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
        text = { androidx.compose.material3.TimePicker(state = state) },
    )
}

private fun isoToUtcMs(iso: String): Long? =
    runCatching { LocalDate.parse(iso).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds() }.getOrNull()

private fun utcMsToIso(ms: Long): String =
    Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.UTC).date.toString()

/** Put once at the app's root: shows the date picker that [showDatePicker] asked for. */
@Composable
fun DatePickerHost() {
    TimePickerHost()
    val ask = DatePickerRequests.current ?: return
    val minMs = ask.minIso?.let(::isoToUtcMs)
    val maxMs = ask.maxIso?.let(::isoToUtcMs)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = isoToUtcMs(ask.seedIso),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                (minMs == null || utcTimeMillis >= minMs) && (maxMs == null || utcTimeMillis <= maxMs)
        },
    )
    val close = { DatePickerRequests.current = null }
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { ask.onSet(utcMsToIso(it)) }
                close()
            }) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
    ) { DatePicker(state = state) }
}

/** Opens the date picker at [seedIso]; [minIso] / [maxIso] bound the pickable days (null = any). */
fun showDatePicker(context: Context, seedIso: String, minIso: String?, maxIso: String?, onSet: (String) -> Unit) {
    DatePickerRequests.current = DateAsk(seedIso, minIso, maxIso) { picked ->
        onSet(if (minIso != null && picked < minIso) minIso else if (maxIso != null && picked > maxIso) maxIso else picked)
    }
}

fun showDatePicker(context: Context, seedIso: String, minIso: String?, onSet: (String) -> Unit) =
    showDatePicker(context, seedIso, minIso, null, onSet)
