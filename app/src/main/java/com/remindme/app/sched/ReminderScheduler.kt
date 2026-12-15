package com.remindme.app.sched

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Repeat
import com.remindme.app.data.Reminder
import com.remindme.app.data.Status
import com.remindme.app.ui.MainActivity
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Uses AlarmManager.setAlarmClock(): it fires on time even in Doze and, unlike
 * setExact*(), needs no SCHEDULE_EXACT_ALARM permission. Trade-off: Android shows an
 * alarm icon in the status bar while a reminder is pending.
 */
object ReminderScheduler {

    private fun alarmIntent(ctx: Context, id: Long): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            ctx, id.toInt(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, r: Reminder) {
        cancel(ctx, r.id)
        if (r.status != Status.ACTIVE || r.triggerAt <= System.currentTimeMillis()) return
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.setAlarmClock(AlarmManager.AlarmClockInfo(r.triggerAt, show), alarmIntent(ctx, r.id))
    }

    fun cancel(ctx: Context, id: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(alarmIntent(ctx, id))
    }

    /** Re-creates every pending alarm (after reboot, time-zone change, app update). */
    suspend fun rescheduleAll(ctx: Context) {
        val repo = (ctx.applicationContext as RemindMeApp).repo
        val now = System.currentTimeMillis()
        for (r in repo.active()) {
            if (r.triggerAt > now) {
                schedule(ctx, r)
                continue
            }
            val next = nextTrigger(r.triggerAt, r.repeatType)
            if (next != null) {
                val u = r.copy(triggerAt = next, updatedAt = now)
                repo.update(u)
                schedule(ctx, u)
            } else {
                // Fired (or should have) while the device was off.
                repo.setStatus(r.id, Status.MISSED)
            }
        }
    }

    /** Next occurrence strictly after now, or null when the reminder does not repeat. */
    fun nextTrigger(from: Long, repeat: String): Long? {
        if (repeat == Repeat.NEVER) return null
        val zone = ZoneId.systemDefault()
        val nowLdt = LocalDateTime.now(zone)
        var dt = Instant.ofEpochMilli(from).atZone(zone).toLocalDateTime()
        do {
            dt = when (repeat) {
                Repeat.DAILY -> dt.plusDays(1)
                Repeat.WEEKLY -> dt.plusWeeks(1)
                Repeat.MONTHLY -> dt.plusMonths(1)
                Repeat.YEARLY -> dt.plusYears(1)
                else -> return null
            }
        } while (!dt.isAfter(nowLdt))
        return dt.atZone(zone).toInstant().toEpochMilli()
    }

    const val EXTRA_ID = "id"
}
