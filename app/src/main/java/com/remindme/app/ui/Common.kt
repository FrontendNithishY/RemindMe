package com.remindme.app.ui

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.remindme.app.R
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val zone get() = ZoneId.systemDefault()

fun Reminder.isSnoozed(now: Long = System.currentTimeMillis()): Boolean =
    status == Status.ACTIVE && snoozeTriggerAt != null && snoozeTriggerAt > now

fun Reminder.effectiveTriggerAt(now: Long = System.currentTimeMillis()): Long =
    snoozeTriggerAt?.takeIf { status == Status.ACTIVE && it > now } ?: triggerAt

fun Reminder.date(): LocalDate = Instant.ofEpochMilli(triggerAt).atZone(zone).toLocalDate()

fun Reminder.effectiveDate(now: Long = System.currentTimeMillis()): LocalDate =
    Instant.ofEpochMilli(effectiveTriggerAt(now)).atZone(zone).toLocalDate()

fun fmtDate(ms: Long): String =
    DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())
        .format(Instant.ofEpochMilli(ms).atZone(zone))

fun fmtTime(ms: Long, is24h: Boolean): String =
    DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", Locale.getDefault())
        .format(Instant.ofEpochMilli(ms).atZone(zone))

fun typeLabel(type: String) = when (type) {
    Type.CALL -> "Call"
    Type.VOICE -> "Voice"
    else -> "Notification"
}

fun repeatSummary(r: Reminder): String {
    if (r.repeatType == Repeat.NEVER) return ""
    val base = r.repeatType.lowercase()
    return if (r.repeatLimit > 0) " · $base (${r.repeatCount}/${r.repeatLimit})" else " · $base"
}

/** Status shown to the user. An ACTIVE reminder whose time has passed counts as missed/overdue. */
fun displayStatus(r: Reminder, now: Long = System.currentTimeMillis()): String =
    if (r.status == Status.ACTIVE) {
        when {
            r.isSnoozed(now) -> "SNOOZED"
            r.triggerAt < now -> Status.MISSED
            else -> "UPCOMING"
        }
    } else r.status

fun statusLabel(s: String) = when (s) {
    "UPCOMING" -> "Upcoming"
    "SNOOZED" -> "Snoozed"
    Status.COMPLETED -> "Completed"
    Status.DISMISSED -> "Dismissed"
    Status.MISSED -> "Missed"
    else -> "Active"
}

@Composable
fun MurugarMedallion(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_murugar_theme),
        contentDescription = "Murugar Vel",
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape)
    )
}

@Composable
fun MurugarVelBadge(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_murugar_vel),
        contentDescription = "Murugar Vel icon",
        modifier = modifier.size(size)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnoozeDialog(
    reminderTitle: String,
    defaultMinutes: Int,
    onDismiss: () -> Unit,
    onSnooze: (Int) -> Unit
) {
    val presets = remember(defaultMinutes) {
        (listOf(defaultMinutes, 5, 10, 15, 30, 60)).distinct().sorted()
    }
    var customText by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(defaultMinutes) }
    var useCustom by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Snooze reminder") },
        text = {
            Column {
                Text("\"$reminderTitle\"")
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presets.forEach { m ->
                        val label = if (m >= 60 && m % 60 == 0) "${m / 60} hr" else "$m min"
                        FilterChip(
                            selected = !useCustom && selected == m,
                            onClick = {
                                useCustom = false
                                selected = m
                            },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = useCustom,
                        onClick = { useCustom = true },
                        label = { Text("Custom") }
                    )
                }
                if (useCustom) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { s -> customText = s.filter { it.isDigit() }.take(4) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Minutes (1 - 1440)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }
        },
        confirmButton = {
            val mins = if (useCustom) customText.toIntOrNull()?.coerceIn(1, 1440) else selected
            TextButton(
                enabled = mins != null,
                onClick = { if (mins != null) onSnooze(mins) }
            ) { Text("Snooze") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun LockScreenCallBanner(modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (tick < 0) return

    val nm = ctx.getSystemService(NotificationManager::class.java)
    if (nm.canUseFullScreenIntent()) return

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Allow lock-screen calls",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    "Grant full-screen access so calls appear when your phone is locked.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:${ctx.packageName}")
                    )
                )
            }) { Text("Allow") }
        }
    }
}
