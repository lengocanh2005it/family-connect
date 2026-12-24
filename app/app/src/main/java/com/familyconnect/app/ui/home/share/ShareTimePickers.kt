package com.familyconnect.app.ui.home.share

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ExactTimeRows(
    dateTime: LocalDateTime,
    onDate: (LocalDate) -> Unit,
    onTime: (LocalTime) -> Unit,
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = DateTimeFormatter.ofPattern(if (dateTime.year == LocalDate.now().year) "EEE, d MMM" else "EEE, d MMM yyyy", locale)
    val dateText = dateTime.format(dateFormat)
    val timeText = dateTime.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale))
    Column(Modifier.padding(bottom = AppSpacing.small)) {
        ValueRow(label = stringResource(R.string.share_date), value = dateText, onClick = { showDatePicker(context, dateTime.toLocalDate(), onDate) })
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = AppSpacing.regular),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
        ValueRow(label = stringResource(R.string.share_time), value = timeText, onClick = { showTimePicker(context, dateTime.toLocalTime(), is24Hour, onTime) })
    }
}

private fun showDatePicker(context: Context, initial: LocalDate, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    DatePickerDialog(
        context,
        R.style.Theme_FamilyConnect_Picker,
        { _, year, month, day -> onPick(LocalDate.of(year, month + 1, day)) },
        initial.year,
        initial.monthValue - 1,
        initial.dayOfMonth,
    ).apply {
        datePicker.minDate = today.toEpochMillis()
    }.show()
}

private fun showTimePicker(context: Context, initial: LocalTime, is24Hour: Boolean, onPick: (LocalTime) -> Unit) {
    TimePickerDialog(
        context,
        R.style.Theme_FamilyConnect_Picker,
        { _, hour, minute -> onPick(LocalTime.of(hour, minute)) },
        initial.hour,
        initial.minute,
        is24Hour,
    ).show()
}

private fun LocalDate.toEpochMillis(): Long = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    val description = stringResource(R.string.share_value_change_accessibility, label, value)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .heightIn(min = 52.dp)
            .padding(horizontal = AppSpacing.regular),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(
            value,
            modifier = Modifier
                .weight(1f)
                .padding(start = AppSpacing.medium),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
        Icon(
            Lucide.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .padding(start = AppSpacing.tiny)
                .size(16.dp),
        )
    }
}

