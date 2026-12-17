package com.remindme.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

object Type {
    const val NORMAL = "NORMAL"
    const val VOICE = "VOICE"
    const val CALL = "CALL"
}

object Repeat {
    const val NEVER = "NEVER"
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"
    const val YEARLY = "YEARLY"
}

object Status {
    const val ACTIVE = "ACTIVE"
    const val COMPLETED = "COMPLETED"
    const val DISMISSED = "DISMISSED"
    const val MISSED = "MISSED"
}

@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    /** Next scheduled time this reminder fires, epoch millis. */
    val triggerAt: Long,
    val type: String = Type.NORMAL,
    val ringtoneUri: String? = null,
    val recordingPath: String? = null,
    val speechText: String = "",
    val voiceName: String? = null,
    val speechLang: String? = null,
    val speechSpeed: Float = 1f,
    val speechPitch: Float = 1f,
    val volume: Float = 1f,
    val repeatType: String = Repeat.NEVER,
    /** Total occurrences to trigger when repeating; 0 means unlimited (forever). */
    val repeatLimit: Int = 0,
    /** Number of occurrences that have already triggered. */
    val repeatCount: Int = 0,
    /** Pending snooze trigger time in epoch millis, or null if not snoozed. */
    val snoozeTriggerAt: Long? = null,
    val status: String = Status.ACTIVE,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY triggerAt ASC")
    fun all(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: Long): Reminder?

    @Query("SELECT * FROM reminders WHERE status = 'ACTIVE'")
    suspend fun active(): List<Reminder>

    @Insert
    suspend fun insert(r: Reminder): Long

    @Update
    suspend fun update(r: Reminder)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM reminders WHERE recordingPath = :path")
    suspend fun countByRecording(path: String): Int

    @Query("UPDATE reminders SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, now: Long)
}

@Database(entities = [Reminder::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ReminderDao
}
