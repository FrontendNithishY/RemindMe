package com.remindme.app.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.remindme.app.R
import com.remindme.app.data.Reminder
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: MainViewModel, onEdit: (Reminder) -> Unit) {
    val list by vm.reminders.collectAsState()
    val is24h by vm.is24h.collectAsState()
    val theme by vm.theme.collectAsState()
    val defaultSnooze by vm.snoozeMinutes.collectAsState()

    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var dateFilter by remember { mutableStateOf<LocalDate?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Reminder?>(null) }
    var toSnooze by remember { mutableStateOf<Reminder?>(null) }

    val now = System.currentTimeMillis()
    val shown = list
        .filter { query.isBlank() || it.title.contains(query, true) || it.description.contains(query, true) }
        .filter {
            val ds = displayStatus(it, now)
            statusFilter == null || ds == statusFilter || (statusFilter == "UPCOMING" && ds == "SNOOZED")
        }
        .filter { typeFilter == null || it.type == typeFilter }
        .filter { dateFilter == null || it.effectiveDate(now) == dateFilter }
        .sortedByDescending { it.effectiveTriggerAt(now) }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.padding(top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "History",
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (theme == AppTheme.MURUGAR) {
                Spacer(Modifier.width(8.dp))
                MurugarVelBadge(20.dp)
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search reminders") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(statusFilter == null, { statusFilter = null }, { Text("All") })
            listOf("UPCOMING", Status.COMPLETED, Status.DISMISSED, Status.MISSED).forEach { s ->
                FilterChip(statusFilter == s, { statusFilter = if (statusFilter == s) null else s }, { Text(statusLabel(s)) })
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(Type.NORMAL, Type.VOICE, Type.CALL).forEach { t ->
                FilterChip(typeFilter == t, { typeFilter = if (typeFilter == t) null else t }, { Text(typeLabel(t)) })
            }
            FilterChip(
                dateFilter != null,
                { if (dateFilter != null) dateFilter = null else showPicker = true },
                { Text(dateFilter?.toString() ?: "Date") }
            )
        }

        if (shown.isEmpty()) {
            Text(
                "No matching reminders.",
                modifier = Modifier.padding(top = 32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            items(shown.size) { i ->
                val r = shown[i]
                ReminderRow(r, is24h, onClick = { onEdit(r) }) {
                    Row {
                        IconButton(onClick = { toSnooze = r }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_snooze),
                                contentDescription = "Snooze",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { toDelete = r }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            }
        }
    }

    if (showPicker) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        dateFilter = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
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

    toDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete reminder?") },
            text = { Text("\"${r.title}\" will be permanently deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(r); toDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
        )
    }
}
