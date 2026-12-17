package com.remindme.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.remindme.app.R
import com.remindme.app.data.Reminder
import com.remindme.app.data.Status
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun HomeScreen(vm: MainViewModel, onEdit: (Reminder) -> Unit, onSettings: () -> Unit) {
    val list by vm.reminders.collectAsState()
    val is24h by vm.is24h.collectAsState()
    val theme by vm.theme.collectAsState()
    val defaultSnooze by vm.snoozeMinutes.collectAsState()
    var toSnooze by remember { mutableStateOf<Reminder?>(null) }

    val now = System.currentTimeMillis()
    val today = LocalDate.now()
    val active = list.filter { it.status == Status.ACTIVE }
    val overdue = active.filter { it.effectiveTriggerAt(now) < now }
    val todayList = active.filter { it.effectiveTriggerAt(now) >= now && it.effectiveDate(now) == today }
        .sortedBy { it.effectiveTriggerAt(now) }
    val upcoming = active.filter { it.effectiveTriggerAt(now) >= now && it.effectiveDate(now).isAfter(today) }
        .sortedBy { it.effectiveTriggerAt(now) }
    val done = list.filter { it.status == Status.COMPLETED }.sortedByDescending { it.triggerAt }.take(5)

    val isMurugar = theme == AppTheme.MURUGAR

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isMurugar) {
                    MurugarMedallion(44.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.app_name),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (isMurugar) {
                            Spacer(Modifier.width(6.dp))
                            MurugarVelBadge(20.dp)
                        }
                    }
                    Text(
                        fmtDate(System.currentTimeMillis()),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                }
            }
            Spacer(Modifier.height(16.dp))
            LockScreenCallBanner()
        }

        if (active.isEmpty() && done.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 64.dp),
                    horizontalAlignment = if (isMurugar) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    if (isMurugar) {
                        MurugarMedallion(92.dp)
                        Spacer(Modifier.height(16.dp))
                    }
                    Text("Nothing scheduled", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tap + to create your first reminder.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        section("Overdue", overdue, is24h, onEdit, onSnooze = { toSnooze = it }, vm = vm)
        section("Today", todayList, is24h, onEdit, onSnooze = { toSnooze = it }, vm = vm)
        section("Upcoming", upcoming, is24h, onEdit, onSnooze = { toSnooze = it }, vm = vm)
        section("Completed", done, is24h, onEdit, onSnooze = { toSnooze = it }, vm = vm)
    }

    toSnooze?.let { r ->
        SnoozeDialog(
            reminderTitle = r.title,
            defaultMinutes = defaultSnooze,
            onDismiss = { toSnooze = null },
            onSnooze = { mins ->
                vm.snooze(r, mins)
                toSnooze = null
            }
        )
    }
}

private fun LazyListScope.section(
    title: String,
    rows: List<Reminder>,
    is24h: Boolean,
    onEdit: (Reminder) -> Unit,
    onSnooze: (Reminder) -> Unit,
    vm: MainViewModel
) {
    if (rows.isEmpty()) return
    item {
        Text(
            title,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
    }
    items(rows.size) { i ->
        val r = rows[i]
        ReminderRow(r, is24h, onClick = { onEdit(r) }) {
            Row {
                IconButton(onClick = { onSnooze(r) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_snooze),
                        contentDescription = "Snooze",
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (r.status == Status.ACTIVE) {
                    IconButton(onClick = { vm.markDone(r) }) {
                        Icon(Icons.Filled.Check, contentDescription = "Mark done")
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }
}

@Composable
fun ReminderRow(
    r: Reminder,
    is24h: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    val now = System.currentTimeMillis()
    val snoozed = r.isSnoozed(now)
    val displayTime = r.effectiveTriggerAt(now)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                if (snoozed) {
                    "Snoozed until ${fmtDate(displayTime)} · ${fmtTime(displayTime, is24h)}"
                } else {
                    "${fmtDate(r.triggerAt)} · ${fmtTime(r.triggerAt, is24h)}"
                },
                fontSize = 13.sp,
                color = if (snoozed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val volSuffix = if (r.volume < 0.99f) " · vol ${(r.volume * 100).roundToInt()}%" else ""
            Text(
                "${typeLabel(r.type)}${repeatSummary(r)}$volSuffix · ${statusLabel(displayStatus(r, now))}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        trailing()
    }
}
