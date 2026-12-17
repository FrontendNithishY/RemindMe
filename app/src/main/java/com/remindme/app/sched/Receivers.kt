package com.remindme.app.sched

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.SettingsStore
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        if (id < 0) return
        val isSnooze = intent.getBooleanExtra(ReminderScheduler.EXTRA_SNOOZE, false)
        val app = context.applicationContext
        val pm = app.getSystemService(PowerManager::class.java)
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OM:ReminderWake").apply {
            setReferenceCounted(false)
            acquire(15_000L)
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (app as RemindMeApp).repo
                val r = repo.get(id)
                if (r != null && r.status == Status.ACTIVE) {
                    val now = System.currentTimeMillis()
                    val defaultSnooze = runCatching { SettingsStore(app).snoozeMinutes.first() }.getOrDefault(5)

                    if (isSnooze) {
                        if (r.snoozeTriggerAt == null) return@launch
                        dispatchAlert(app, pm, r, defaultSnooze, isSnooze = true, occurrenceNumber = r.repeatCount)
                        val hasFutureRepeat = r.repeatType != Repeat.NEVER &&
                            r.triggerAt > now &&
                            (r.repeatLimit == 0 || r.repeatCount < r.repeatLimit)
                        if (!hasFutureRepeat && r.type == Type.NORMAL) {
                            repo.update(r.copy(snoozeTriggerAt = null, status = Status.COMPLETED, updatedAt = now))
                        } else {
                            repo.update(r.copy(snoozeTriggerAt = null, updatedAt = now))
                        }
                    } else {
                        val newCount = if (r.repeatType == Repeat.NEVER) r.repeatCount else r.repeatCount + 1
                        dispatchAlert(app, pm, r, defaultSnooze, isSnooze = false, occurrenceNumber = newCount)
                        val hasMore = r.repeatType != Repeat.NEVER &&
                            (r.repeatLimit == 0 || newCount < r.repeatLimit)
                        val next = if (hasMore) ReminderScheduler.nextTrigger(r.triggerAt, r.repeatType, now) else null
                        if (next != null) {
                            val u = r.copy(
                                triggerAt = next,
                                repeatCount = newCount,
                                snoozeTriggerAt = null,
                                updatedAt = now
                            )
                            repo.update(u)
                            ReminderScheduler.schedule(app, u)
                        } else if (r.type == Type.NORMAL) {
                            repo.update(
                                r.copy(
                                    repeatCount = newCount,
                                    snoozeTriggerAt = null,
                                    status = Status.COMPLETED,
                                    updatedAt = now
                                )
                            )
                        } else {
                            // Voice/call reminders stay ACTIVE until the user answers, snoozes, or dismisses.
                            repo.update(r.copy(repeatCount = newCount, snoozeTriggerAt = null, updatedAt = now))
                        }
                    }
                }
            } finally {
                if (wakeLock.isHeld) runCatching { wakeLock.release() }
                pending.finish()
            }
        }
    }

    private fun dispatchAlert(
        app: Context,
        pm: PowerManager,
        r: Reminder,
        defaultSnooze: Int,
        isSnooze: Boolean,
        occurrenceNumber: Int
    ) {
        if (r.type == Type.CALL) {
            if (!pm.isInteractive) {
                @Suppress("DEPRECATION")
                val screenWake = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "OM:ScreenWake"
                )
                runCatching { screenWake.acquire(4_000L) }
            }
            CallForegroundService.startIncoming(app, r, defaultSnooze, occurrenceNumber, isSnooze)
        } else {
            Notifier.show(app, r, defaultSnooze, isSnooze = isSnooze, occurrenceNumber = occurrenceNumber)
        }
    }
}

class SnoozeReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SNOOZE = "com.remindme.app.ACTION_SNOOZE"
        const val ACTION_DONE = "com.remindme.app.ACTION_DONE"
        const val ACTION_DISMISS = "com.remindme.app.ACTION_DISMISS"
        const val EXTRA_MINUTES = "minutes"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        if (id < 0) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (app as RemindMeApp).repo
                val r = repo.get(id) ?: return@launch
                Notifier.cancel(app, id)
                when (intent.action) {
                    ACTION_SNOOZE -> {
                        val mins = intent.getIntExtra(EXTRA_MINUTES, 5)
                        ReminderScheduler.applySnooze(app, repo, r, mins)
                    }
                    ACTION_DONE, ACTION_DISMISS -> {
                        val now = System.currentTimeMillis()
                        val targetStatus = if (intent.action == ACTION_DONE) Status.COMPLETED else Status.DISMISSED
                        val hasFutureRepeat = r.repeatType != Repeat.NEVER &&
                            r.triggerAt > now &&
                            (r.repeatLimit == 0 || r.repeatCount < r.repeatLimit)
                        if (hasFutureRepeat) {
                            val u = r.copy(snoozeTriggerAt = null, updatedAt = now)
                            repo.update(u)
                            ReminderScheduler.schedule(app, u)
                        } else {
                            ReminderScheduler.cancel(app, r.id)
                            repo.update(r.copy(snoozeTriggerAt = null, status = targetStatus, updatedAt = now))
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderScheduler.rescheduleAll(app)
            } finally {
                pending.finish()
            }
        }
    }
}
