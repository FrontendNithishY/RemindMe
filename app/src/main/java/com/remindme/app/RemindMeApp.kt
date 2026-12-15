package com.remindme.app

import android.app.Application
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.remindme.app.data.AppDatabase
import com.remindme.app.data.Repository

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE reminders ADD COLUMN repeatLimit INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE reminders ADD COLUMN repeatCount INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE reminders ADD COLUMN snoozeTriggerAt INTEGER")
    }
}

class RemindMeApp : Application() {
    val repo: Repository by lazy {
        val db = Room.databaseBuilder(this, AppDatabase::class.java, "remindme.db")
            .addMigrations(MIGRATION_1_2)
            .build()
        Repository(db.dao())
    }
}
