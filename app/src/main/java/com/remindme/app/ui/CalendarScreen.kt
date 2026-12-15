package com.remindme.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.remindme.app.data.Reminder
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun CalendarScreen(vm: MainViewModel, onEdit: (Reminder) -> Unit) {
    val list by vm.reminders.collectAsState()
    val is24h by vm.is24h.collectAsState()
    val theme by vm.theme.collectAsState()

    val minMonth = remember { YearMonth.now() }
    val maxMonth = remember { YearMonth.now().plusYears(5) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }

    val now = System.currentTimeMillis()
    val byDate = list.groupBy { it.effectiveDate(now) }
    val dayItems = byDate[selected].orEmpty()

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { month = month.minusMonths(1) },
                enabled = month.isAfter(minMonth)
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (theme == AppTheme.MURUGAR) {
                    MurugarVelBadge(18.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}",
                    textAlign = TextAlign.Center,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            IconButton(
                onClick = { month = month.plusMonths(1) },
                enabled = month.isBefore(maxMonth)
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
        }
        Row(Modifier.fillMaxWidth()) {
            TextButton(
                onClick = { month = month.minusYears(1).let { if (it.isBefore(minMonth)) minMonth else it } },
                enabled = month.isAfter(minMonth)
            ) { Text("− 1 year") }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { month = month.plusYears(1).let { if (it.isAfter(maxMonth)) maxMonth else it } },
                enabled = month.isBefore(maxMonth)
            ) { Text("+ 1 year") }
        }

        Row(Modifier.fillMaxWidth()) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Text(
                    it,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val offset = month.atDay(1).dayOfWeek.value % 7 // Sunday = 0
        val days = month.lengthOfMonth()
        val rows = (offset + days + 6) / 7
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val dayNum = row * 7 + col - offset + 1
                    Box(Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.Center) {
                        if (dayNum in 1..days) {
                            val d = month.atDay(dayNum)
                            val isSel = d == selected
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSel) MaterialTheme.colorScheme.primary
                                            else androidx.compose.ui.graphics.Color.Transparent
                                        )
                                        .clickable { selected = d },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$dayNum",
                                        fontSize = 14.sp,
                                        color = if (isSel) MaterialTheme.colorScheme.onPrimary
                                        else if (d == LocalDate.now()) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onBackground,
                                        fontWeight = if (d == LocalDate.now()) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                                Box(
                                    Modifier
                                        .padding(top = 1.dp)
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (byDate.containsKey(d)) MaterialTheme.colorScheme.primary
                                            else androidx.compose.ui.graphics.Color.Transparent
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            fmtDate(selected.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
        if (dayItems.isEmpty()) {
            Text(
                "No reminders on this day.",
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            items(dayItems.size) { i ->
                ReminderRow(dayItems[i], is24h, onClick = { onEdit(dayItems[i]) })
            }
        }
    }
}
