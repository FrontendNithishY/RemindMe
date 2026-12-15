package com.remindme.app

import android.app.Application
import androidx.room.Room
import com.remindme.app.data.AppDatabase
import com.remindme.app.data.Repository

class RemindMeApp : Application() {
    val repo: Repository by lazy {
        val db = Room.databaseBuilder(this, AppDatabase::class.java, "remindme.db").build()
        Repository(db.dao())
    }
}
