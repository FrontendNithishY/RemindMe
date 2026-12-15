package com.remindme.app.data

import java.io.File
import kotlinx.coroutines.flow.Flow

class Repository(private val dao: ReminderDao) {
    val all: Flow<List<Reminder>> = dao.all()

    suspend fun get(id: Long) = dao.get(id)
    suspend fun active() = dao.active()
    suspend fun insert(r: Reminder) = dao.insert(r)
    suspend fun update(r: Reminder) = dao.update(r)
    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun setStatus(id: Long, status: String) =
        dao.setStatus(id, status, System.currentTimeMillis())

    /** Deletes the audio file only when no reminder still points at it. */
    suspend fun deleteRecordingIfUnused(path: String?) {
        if (path == null) return
        if (dao.countByRecording(path) == 0) runCatching { File(path).delete() }
    }
}
