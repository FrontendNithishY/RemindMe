package com.remindme.app.sched

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        if (id < 0) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (app as RemindMeApp).repo
                val r = repo.get(id)
                if (r != null && r.status == Status.ACTIVE) {
                    Notifier.show(app, r)
                    val next = ReminderScheduler.nextTrigger(r.triggerAt, r.repeatType)
                    if (next != null) {
                        val u = r.copy(triggerAt = next, updatedAt = System.currentTimeMillis())
                        repo.update(u)
                        ReminderScheduler.schedule(app, u)
                    } else if (r.type == Type.NORMAL) {
                        repo.setStatus(r.id, Status.COMPLETED)
                    }
                    // Voice/call reminders stay ACTIVE until the user answers or dismisses.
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
