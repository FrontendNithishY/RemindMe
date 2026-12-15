package com.remindme.app.ui

import com.remindme.app.data.Reminder
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val zone get() = ZoneId.systemDefault()

fun Reminder.date(): LocalDate = Instant.ofEpochMilli(triggerAt).atZone(zone).toLocalDate()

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

/** Status shown to the user. An ACTIVE reminder whose time has passed counts as missed/overdue. */
fun displayStatus(r: Reminder, now: Long = System.currentTimeMillis()): String =
    if (r.status == Status.ACTIVE) {
        if (r.triggerAt < now) Status.MISSED else "UPCOMING"
    } else r.status

fun statusLabel(s: String) = when (s) {
    "UPCOMING" -> "Upcoming"
    Status.COMPLETED -> "Completed"
    Status.DISMISSED -> "Dismissed"
    Status.MISSED -> "Missed"
    else -> "Active"
}
