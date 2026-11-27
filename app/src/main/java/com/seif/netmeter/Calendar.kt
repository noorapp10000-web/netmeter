package com.seif.netmeter

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields

@Composable
fun RangeCalendarDialog(
    minDate: LocalDate, maxDate: LocalDate, initial: Pair<LocalDate, LocalDate>?,
    onApply: (LocalDate, LocalDate) -> Unit, onDismiss: () -> Unit,
) {
    val loc = Lang.locale()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var month by remember { mutableStateOf(YearMonth.from(initial?.second ?: maxDate)) }
    var start by remember { mutableStateOf(initial?.first) }
    var end by remember { mutableStateOf(initial?.second) }
    val first = WeekFields.of(loc).firstDayOfWeek
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", loc)
    val minM = YearMonth.from(minDate)
    val maxM = YearMonth.from(maxDate)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(28.dp))
                .padding(20.dp)
        ) {
            Text(t("Select dates"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(t("Select a start day, then an end day"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DateBox(Modifier.weight(1f), t("Start date"), start?.format(fmt), active = start == null || end != null)
                DateBox(Modifier.weight(1f), t("End date"), end?.format(fmt), active = start != null && end == null)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = month > minM, onClick = { month = month.minusMonths(1) }) {
                    Icon(if (rtl) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null)
                }
                Text(
                    month.month.getDisplayName(TextStyle.FULL, loc) + " " + month.year,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
                )
                IconButton(enabled = month < maxM, onClick = { month = month.plusMonths(1) }) {
                    Icon(if (rtl) Icons.Rounded.ChevronLeft else Icons.Rounded.ChevronRight, null)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    Text(
                        first.plus(i.toLong()).getDisplayName(TextStyle.SHORT, loc),
                        Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val offset = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
            val len = month.lengthOfMonth()
            val rows = (offset + len + 6) / 7
            val today = LocalDate.now()
            for (r in 0 until rows) {
                Row(Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val day = r * 7 + c - offset + 1
                        if (day < 1 || day > len) {
                            Spacer(Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val date = month.atDay(day)
                            val enabled = !date.isBefore(minDate) && !date.isAfter(maxDate)
                            val s = start
                            val e = end
                            val isEdge = date == s || date == e
                            val inRange = s != null && e != null && date.isAfter(s) && date.isBefore(e)
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).padding(vertical = 2.dp)
                                    .clip(if (inRange) RoundedCornerShape(10.dp) else CircleShape)
                                    .background(
                                        when {
                                            isEdge -> Accent
                                            inRange -> Accent.copy(alpha = 0.22f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .then(
                                        if (date == today && !isEdge) Modifier.border(1.dp, Accent, CircleShape) else Modifier
                                    )
                                    .clickable(enabled = enabled) {
                                        val s0 = start
                                        if (s0 == null || end != null) { start = date; end = null }
                                        else if (date.isBefore(s0)) { end = s0; start = date }
                                        else end = date
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    day.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when {
                                        isEdge -> Color.White
                                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(t("Cancel")) }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = start != null,
                    shape = RoundedCornerShape(14.dp),
                    onClick = { val s = start; if (s != null) onApply(s, end ?: s) },
                ) { Text(t("Apply")) }
            }
        }
    }
}

@Composable
private fun DateBox(modifier: Modifier, label: String, value: String?, active: Boolean) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp))
            .border(1.5.dp, if (active) Accent else MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "-", style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}
