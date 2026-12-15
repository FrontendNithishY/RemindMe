package com.remindme.app.sched

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.Repository
import com.remindme.app.data.Status
import com.remindme.app.ui.MainActivity
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Uses AlarmManager.setAlarmClock(): it fires on time even in Doze and, unlike
 * setExact*(), needs no SCHEDULE_EXACT_ALARM permission.
 */
object ReminderScheduler {

    private fun requestCode(id: Long, isSnooze: Boolean): Int =
        ((id.toInt() and 0x3FFFFFFF) shl 1) or (if (isSnooze) 1 else 0)

    private fun alarmIntent(ctx: Context, id: Long, isSnooze: Boolean): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_SNOOZE, isSnooze)
        return PendingIntent.getBroadcast(
            ctx, requestCode(id, isSnooze), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, r: Reminder) {
        cancel(ctx, r.id)
        if (r.status != Status.ACTIVE) return
        val now = System.currentTimeMillis()
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canRepeatMore = r.repeatType == Repeat.NEVER || r.repeatLimit == 0 || r.repeatCount < r.repeatLimit
        if (canRepeatMore && r.triggerAt > now) {
            am.setAlarmClock(
                AlarmManager.AlarmClockInfo(r.triggerAt, show),
                alarmIntent(ctx, r.id, isSnooze = false)
            )
        }

        val snoozeAt = r.snoozeTriggerAt
        if (snoozeAt != null && snoozeAt > now) {
            am.setAlarmClock(
                AlarmManager.AlarmClockInfo(snoozeAt, show),
                alarmIntent(ctx, r.id, isSnooze = true)
            )
        }
    }

    fun cancel(ctx: Context, id: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(alarmIntent(ctx, id, isSnooze = false))
        am.cancel(alarmIntent(ctx, id, isSnooze = true))
    }

    /** Snoozes [r] by [minutes] without disrupting a repeating reminder's base schedule. */
    suspend fun applySnooze(ctx: Context, repo: Repository, r: Reminder, minutes: Int) {
        val now = System.currentTimeMillis()
        val snoozeAt = now + minutes.coerceAtLeast(1) * 60_000L
        val updated = if (r.repeatType == Repeat.NEVER) {
            r.copy(triggerAt = snoozeAt, snoozeTriggerAt = snoozeAt, status = Status.ACTIVE, updatedAt = now)
        } else {
            r.copy(snoozeTriggerAt = snoozeAt, status = Status.ACTIVE, updatedAt = now)
        }
        repo.update(updated)
        Notifier.cancel(ctx, r.id)
        schedule(ctx, updated)
    }

    /** Re-creates every pending alarm (after reboot, time-zone change, app update). */
    suspend fun rescheduleAll(ctx: Context) {
        val repo = (ctx.applicationContext as RemindMeApp).repo
        val now = System.currentTimeMillis()
        for (r in repo.active()) {
            val snoozeAt = r.snoozeTriggerAt
            val validSnooze = snoozeAt?.takeIf { it > now }

            if (r.triggerAt > now) {
                val u = if (snoozeAt != null && validSnooze == null) {
                    r.copy(snoozeTriggerAt = null, updatedAt = now).also { repo.update(it) }
                } else r
                schedule(ctx, u)
                continue
            }

            if (r.repeatType != Repeat.NEVER && (r.repeatLimit == 0 || r.repeatCount < r.repeatLimit)) {
                val (next, newCount) = advancePastMissed(
                    r.triggerAt, r.repeatType, r.repeatCount, r.repeatLimit, now
                )
                if (next != null) {
                    val u = r.copy(
                        triggerAt = next,
                        repeatCount = newCount,
                        snoozeTriggerAt = validSnooze,
                        updatedAt = now
                    )
                    repo.update(u)
                    schedule(ctx, u)
                } else if (validSnooze != null) {
                    val u = r.copy(repeatCount = newCount, snoozeTriggerAt = validSnooze, updatedAt = now)
                    repo.update(u)
                    schedule(ctx, u)
                } else {
                    repo.update(
                        r.copy(
                            status = Status.MISSED,
                            repeatCount = newCount,
                            snoozeTriggerAt = null,
                            updatedAt = now
                        )
                    )
                }
            } else if (validSnooze != null) {
                schedule(ctx, r)
            } else {
                repo.update(r.copy(status = Status.MISSED, snoozeTriggerAt = null, updatedAt = now))
            }
        }
    }

    /** Next occurrence strictly after [now], or null when the reminder does not repeat. */
    fun nextTrigger(from: Long, repeat: String, now: Long = System.currentTimeMillis()): Long? {
        if (repeat == Repeat.NEVER) return null
        val zone = ZoneId.systemDefault()
        val nowLdt = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        var dt = Instant.ofEpochMilli(from).atZone(zone).toLocalDateTime()
        do {
            dt = step(dt, repeat) ?: return null
        } while (!dt.isAfter(nowLdt))
        return dt.atZone(zone).toInstant().toEpochMilli()
    }

    private fun advancePastMissed(
        from: Long,
        repeat: String,
        currentCount: Int,
        limit: Int,
        now: Long
    ): Pair<Long?, Int> {
        val zone = ZoneId.systemDefault()
        val nowLdt = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        var dt = Instant.ofEpochMilli(from).atZone(zone).toLocalDateTime()
        var count = currentCount + 1 // occurrence at [from] has already elapsed
        while (limit == 0 || count < limit) {
            dt = step(dt, repeat) ?: return null to count
            if (dt.isAfter(nowLdt)) {
                return dt.atZone(zone).toInstant().toEpochMilli() to count
            }
            count++
        }
        return null to count
    }

    private fun step(dt: LocalDateTime, repeat: String): LocalDateTime? = when (repeat) {
        Repeat.DAILY -> dt.plusDays(1)
        Repeat.WEEKLY -> dt.plusWeeks(1)
        Repeat.MONTHLY -> dt.plusMonths(1)
        Repeat.YEARLY -> dt.plusYears(1)
        else -> null
    }

    const val EXTRA_ID = "id"
    const val EXTRA_SNOOZE = "snooze"
}
