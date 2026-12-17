package com.remindme.app.sched

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.remindme.app.R
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.Status
import com.remindme.app.ui.CallActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Foreground service backing incoming and ongoing Call reminders so Android shows a system
 * CallStyle notification, rings reliably even when unlocked/locked, and launches CallActivity
 * over the lock screen via fullScreenIntent.
 */
class CallForegroundService : Service() {
    companion object {
        const val ACTION_INCOMING = "com.remindme.app.CALL_INCOMING"
        const val ACTION_ANSWERED = "com.remindme.app.CALL_ANSWERED"
        const val ACTION_DECLINE = "com.remindme.app.CALL_DECLINE"
        const val ACTION_END = "com.remindme.app.CALL_END"
        const val ACTION_SNOOZE = "com.remindme.app.CALL_SNOOZE"

        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TRIGGER = "trigger"
        private const val EXTRA_RINGTONE = "ringtone"
        private const val EXTRA_VOLUME = "volume"
        private const val EXTRA_REPEAT_BADGE = "repeat_badge"
        private const val EXTRA_SNOOZE_MIN = "snooze_min"
        private const val RING_TIMEOUT_MS = 60_000L
        private const val CHANNEL_ID = "om_call_v2"

        /** Emits reminder IDs ended/declined/snoozed from notification buttons so CallActivity closes. */
        val endedCalls = MutableSharedFlow<Long>(extraBufferCapacity = 4)

        @Volatile
        var activeCallId: Long? = null
            private set

        @Volatile
        var isRinging: Boolean = false
            private set

        fun startIncoming(
            ctx: Context,
            r: Reminder,
            defaultSnoozeMinutes: Int,
            occurrenceNumber: Int,
            isSnooze: Boolean
        ) {
            val badge = buildString {
                if (isSnooze) append("Snoozed call")
                if (r.repeatType != Repeat.NEVER && r.repeatLimit > 0 && occurrenceNumber > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$occurrenceNumber/${r.repeatLimit}")
                }
            }
            val i = Intent(ctx, CallForegroundService::class.java)
                .setAction(ACTION_INCOMING)
                .putExtra(ReminderScheduler.EXTRA_ID, r.id)
                .putExtra(EXTRA_TITLE, r.title)
                .putExtra(EXTRA_TRIGGER, r.triggerAt)
                .putExtra(EXTRA_RINGTONE, r.ringtoneUri)
                .putExtra(EXTRA_VOLUME, r.volume)
                .putExtra(EXTRA_REPEAT_BADGE, badge)
                .putExtra(EXTRA_SNOOZE_MIN, defaultSnoozeMinutes)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun markAnswered(ctx: Context, r: Reminder) {
            if (activeCallId != r.id) return
            val i = Intent(ctx, CallForegroundService::class.java)
                .setAction(ACTION_ANSWERED)
                .putExtra(ReminderScheduler.EXTRA_ID, r.id)
                .putExtra(EXTRA_TITLE, r.title)
                .putExtra(EXTRA_TRIGGER, r.triggerAt)
            runCatching { ctx.startService(i) }
        }

        fun stop(ctx: Context) {
            activeCallId = null
            isRinging = false
            runCatching { ctx.stopService(Intent(ctx, CallForegroundService::class.java)) }
        }
    }

    private var ringtone: Ringtone? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentId: Long = -1L
    private var currentTitle: String = "Reminder"
    private var currentTrigger: Long = 0L

    private val ringTimeout = Runnable {
        val id = currentId
        if (id >= 0) finishFromService(id, Status.MISSED)
        else stopSelfCleanly()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val id = intent?.getLongExtra(ReminderScheduler.EXTRA_ID, currentId) ?: currentId

        when (action) {
            ACTION_INCOMING -> {
                if (id < 0) {
                    stopSelfCleanly()
                    return START_NOT_STICKY
                }
                currentId = id
                currentTitle = intent?.getStringExtra(EXTRA_TITLE) ?: "Reminder"
                currentTrigger = intent?.getLongExtra(EXTRA_TRIGGER, 0L) ?: 0L
                val ringtoneUri = intent?.getStringExtra(EXTRA_RINGTONE)
                val volume = intent?.getFloatExtra(EXTRA_VOLUME, 1f) ?: 1f
                val badge = intent?.getStringExtra(EXTRA_REPEAT_BADGE).orEmpty()
                val snoozeMin = intent?.getIntExtra(EXTRA_SNOOZE_MIN, 5) ?: 5

                activeCallId = id
                val notif = buildIncomingNotification(id, currentTitle, currentTrigger, badge, snoozeMin)
                promoteForeground(notifId(id), notif)
                startRinging(ringtoneUri, volume)
                handler.removeCallbacks(ringTimeout)
                handler.postDelayed(ringTimeout, RING_TIMEOUT_MS)
            }

            ACTION_ANSWERED -> {
                stopRinging()
                handler.removeCallbacks(ringTimeout)
                if (id >= 0) {
                    currentId = id
                    intent?.getStringExtra(EXTRA_TITLE)?.let { currentTitle = it }
                    val trig = intent?.getLongExtra(EXTRA_TRIGGER, currentTrigger) ?: currentTrigger
                    currentTrigger = trig
                    val notif = buildOngoingNotification(id, currentTitle, trig)
                    promoteForeground(notifId(id), notif)
                }
            }

            ACTION_DECLINE, ACTION_END -> {
                val targetStatus = if (action == ACTION_END) Status.COMPLETED else Status.DISMISSED
                if (id >= 0) finishFromService(id, targetStatus) else stopSelfCleanly()
            }

            ACTION_SNOOZE -> {
                val mins = intent?.getIntExtra(SnoozeReceiver.EXTRA_MINUTES, 5) ?: 5
                if (id >= 0) snoozeFromService(id, mins) else stopSelfCleanly()
            }

            else -> {
                stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceCompat.startForeground(
                this, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            )
        } else {
            startForeground(id, notification)
        }
    }

    private fun ensureChannel(): NotificationManager {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID, "Call reminders", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming-call reminders shown over the lock screen."
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(true)
                setBypassDnd(true)
            }
            nm.createNotificationChannel(ch)
        }
        return nm
    }

    private fun notifId(id: Long): Int = (id.toInt() and 0x0FFFFFFF) + 10_000

    private fun reqCode(id: Long, slot: Int): Int = ((id.toInt() and 0x0FFFFFFF) * 8) + slot

    private fun buildIncomingNotification(
        id: Long,
        title: String,
        triggerAt: Long,
        badge: String,
        snoozeMin: Int
    ): Notification {
        val nm = ensureChannel()

        val fullScreenIntent = Intent(this, CallActivity::class.java)
            .putExtra(CallActivity.EXTRA_ID, id)
            .putExtra(CallActivity.EXTRA_TRIGGER, triggerAt)
            .putExtra(CallActivity.EXTRA_AUTO, false)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val fullScreenPi = PendingIntent.getActivity(
            this, reqCode(id, 0), fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(this, CallActivity::class.java)
            .putExtra(CallActivity.EXTRA_ID, id)
            .putExtra(CallActivity.EXTRA_TRIGGER, triggerAt)
            .putExtra(CallActivity.EXTRA_AUTO, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val answerPi = PendingIntent.getActivity(
            this, reqCode(id, 1), answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(this, CallForegroundService::class.java)
            .setAction(ACTION_DECLINE)
            .putExtra(ReminderScheduler.EXTRA_ID, id)
        val declinePi = PendingIntent.getService(
            this, reqCode(id, 2), declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, CallForegroundService::class.java)
            .setAction(ACTION_SNOOZE)
            .putExtra(ReminderScheduler.EXTRA_ID, id)
            .putExtra(SnoozeReceiver.EXTRA_MINUTES, snoozeMin)
        val snoozePi = PendingIntent.getService(
            this, reqCode(id, 3), snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val caller = Person.Builder()
            .setName(title)
            .setImportant(true)
            .build()

        val subtitle = if (badge.isNotBlank()) "OM Reminder · $badge" else "OM Incoming Reminder"

        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(fullScreenPi)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(caller, declinePi, answerPi)
                    .setAnswerButtonColorHint(0xFF0B9E3A.toInt())
                    .setDeclineButtonColorHint(0xFFE51919.toInt())
            )
            .addAction(0, "Snooze ${snoozeMin}m", snoozePi)

        val canFsi = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            nm.canUseFullScreenIntent()
        if (canFsi) {
            b.setFullScreenIntent(fullScreenPi, true)
        }
        return b.build()
    }

    private fun buildOngoingNotification(id: Long, title: String, triggerAt: Long): Notification {
        ensureChannel()
        val openIntent = Intent(this, CallActivity::class.java)
            .putExtra(CallActivity.EXTRA_ID, id)
            .putExtra(CallActivity.EXTRA_TRIGGER, triggerAt)
            .putExtra(CallActivity.EXTRA_AUTO, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPi = PendingIntent.getActivity(
            this, reqCode(id, 4), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(this, CallForegroundService::class.java)
            .setAction(ACTION_END)
            .putExtra(ReminderScheduler.EXTRA_ID, id)
        val endPi = PendingIntent.getService(
            this, reqCode(id, 5), endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val caller = Person.Builder()
            .setName(title)
            .setImportant(true)
            .build()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText("OM Reminder active")
            .setContentIntent(openPi)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setSilent(true)
            .setStyle(
                NotificationCompat.CallStyle.forOngoingCall(caller, endPi)
                    .setDeclineButtonColorHint(0xFFE51919.toInt())
            )
            .build()
    }

    private fun startRinging(uriStr: String?, volume: Float) {
        stopRinging()
        val am = getSystemService(AudioManager::class.java)
        val m = am.mode
        if (m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION ||
            m == AudioManager.MODE_RINGTONE
        ) {
            return
        }
        val uri = Notifier.usableUri(this, uriStr)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                isLooping = true
                this.volume = volume.coerceIn(0.1f, 1f)
            } else {
                @Suppress("DEPRECATION")
                streamType = AudioManager.STREAM_RING
            }
            play()
            isRinging = true
        }
    }

    private fun stopRinging() {
        isRinging = false
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private fun finishFromService(id: Long, status: String) {
        stopRinging()
        handler.removeCallbacks(ringTimeout)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (application as RemindMeApp).repo
                val r = repo.get(id)
                if (r != null) {
                    val now = System.currentTimeMillis()
                    val isFinal = r.repeatType == Repeat.NEVER ||
                        (r.repeatLimit > 0 && r.repeatCount >= r.repeatLimit)
                    if (isFinal) {
                        repo.update(r.copy(status = status, snoozeTriggerAt = null, updatedAt = now))
                    } else {
                        repo.update(r.copy(snoozeTriggerAt = null, updatedAt = now))
                    }
                }
            } finally {
                endedCalls.tryEmit(id)
                stopSelfCleanly()
            }
        }
    }

    private fun snoozeFromService(id: Long, minutes: Int) {
        stopRinging()
        handler.removeCallbacks(ringTimeout)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (application as RemindMeApp).repo
                val r = repo.get(id)
                if (r != null) {
                    ReminderScheduler.applySnooze(applicationContext, repo, r, minutes)
                }
            } finally {
                endedCalls.tryEmit(id)
                stopSelfCleanly()
            }
        }
    }

    private fun stopSelfCleanly() {
        stopRinging()
        handler.removeCallbacks(ringTimeout)
        activeCallId = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopRinging()
        handler.removeCallbacks(ringTimeout)
        activeCallId = null
        super.onDestroy()
    }
}
