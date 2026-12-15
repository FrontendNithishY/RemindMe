package com.remindme.app.sched

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.remindme.app.R
import com.remindme.app.data.Reminder
import com.remindme.app.data.Type
import com.remindme.app.ui.CallActivity
import com.remindme.app.ui.MainActivity

object Notifier {
    private const val CALL_CHANNEL = "remindme_call"

    /** Returns the URI if it can still be opened, otherwise null (caller falls back to default). */
    fun usableUri(ctx: Context, uri: String?): Uri? {
        if (uri == null) return null
        return try {
            val u = Uri.parse(uri)
            ctx.contentResolver.openAssetFileDescriptor(u, "r")?.close()
            u
        } catch (e: Exception) {
            null
        }
    }

    private fun callChannel(nm: NotificationManager): String {
        if (nm.getNotificationChannel(CALL_CHANNEL) == null) {
            val ch = NotificationChannel(
                CALL_CHANNEL, "Call reminders", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming-call style reminders. The ringtone is played by the call screen."
                setSound(null, null)
                enableVibration(true)
            }
            nm.createNotificationChannel(ch)
        }
        return CALL_CHANNEL
    }

    // A channel's sound cannot change after creation, so each ringtone gets its own channel.
    private fun soundChannel(ctx: Context, nm: NotificationManager, uri: String?): String {
        val usable = usableUri(ctx, uri)
        val id = "remindme_s_" + (usable?.toString()?.hashCode() ?: 0)
        if (nm.getNotificationChannel(id) == null) {
            val ch = NotificationChannel(id, "Reminders", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(
                usable ?: Settings.System.DEFAULT_NOTIFICATION_URI,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            nm.createNotificationChannel(ch)
        }
        return id
    }

    fun show(ctx: Context, r: Reminder) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return

        val isCall = r.type == Type.CALL
        val channel = if (isCall) callChannel(nm) else soundChannel(ctx, nm, r.ringtoneUri)

        val tap = if (r.type == Type.NORMAL) {
            Intent(ctx, MainActivity::class.java)
        } else {
            Intent(ctx, CallActivity::class.java)
                .putExtra(CallActivity.EXTRA_ID, r.id)
                .putExtra(CallActivity.EXTRA_TRIGGER, r.triggerAt)
                .putExtra(CallActivity.EXTRA_AUTO, r.type == Type.VOICE)
        }
        tap.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            ctx, r.id.toInt(), tap,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(r.title)
            .setContentText(
                if (isCall) "Incoming reminder call" else r.description.ifBlank { "Reminder" }
            )
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (isCall) {
            b.setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(pi, true)
                .setTimeoutAfter(60_000)
        } else {
            b.setCategory(NotificationCompat.CATEGORY_REMINDER)
        }
        nm.notify(r.id.toInt(), b.build())
    }

    fun cancel(ctx: Context, id: Long) {
        ctx.getSystemService(NotificationManager::class.java).cancel(id.toInt())
    }
}
