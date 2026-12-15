package com.remindme.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.remindme.app.RemindMeApp
import com.remindme.app.data.Reminder
import com.remindme.app.data.SettingsStore
import com.remindme.app.data.Status
import com.remindme.app.sched.Notifier
import com.remindme.app.sched.ReminderScheduler
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repo = (app as RemindMeApp).repo
    private val store = SettingsStore(app)

    val reminders = repo.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val theme = store.theme.stateIn(viewModelScope, SharingStarted.Eagerly, AppTheme.LIGHT)
    val is24h = store.is24h.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val snoozeMinutes = store.snoozeMinutes.stateIn(viewModelScope, SharingStarted.Eagerly, 5)

    fun setTheme(t: AppTheme) = viewModelScope.launch { store.setTheme(t) }
    fun set24h(v: Boolean) = viewModelScope.launch { store.set24h(v) }
    fun setSnoozeMinutes(m: Int) = viewModelScope.launch { store.setSnoozeMinutes(m) }

    /**
     * Saves a new or edited reminder, replaces its alarm, and cleans up audio files:
     * [drafts] are recordings made in the editor; any not used by the final reminder are deleted,
     * and the previous recording is deleted only if no other reminder still uses it.
     */
    fun save(r: Reminder, previousRecording: String?, drafts: List<String>) =
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val saved = if (r.id == 0L) {
                r.copy(id = repo.insert(r.copy(createdAt = now, updatedAt = now)))
            } else {
                repo.update(r.copy(updatedAt = now))
                r
            }
            ReminderScheduler.schedule(app, saved)
            Notifier.cancel(app, saved.id)

            drafts.filter { it != r.recordingPath }.forEach { runCatching { File(it).delete() } }
            if (previousRecording != null && previousRecording != r.recordingPath) {
                repo.deleteRecordingIfUnused(previousRecording)
            }
        }

    fun discardDrafts(drafts: List<String>) {
        drafts.forEach { runCatching { File(it).delete() } }
    }

    fun snooze(r: Reminder, minutes: Int) = viewModelScope.launch {
        ReminderScheduler.applySnooze(app, repo, r, minutes)
    }

    fun delete(r: Reminder) = viewModelScope.launch {
        ReminderScheduler.cancel(app, r.id)
        Notifier.cancel(app, r.id)
        repo.delete(r.id)
        repo.deleteRecordingIfUnused(r.recordingPath)
    }

    fun markDone(r: Reminder) = viewModelScope.launch {
        ReminderScheduler.cancel(app, r.id)
        Notifier.cancel(app, r.id)
        repo.update(
            r.copy(
                status = Status.COMPLETED,
                snoozeTriggerAt = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }
}
