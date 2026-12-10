package com.example.mindnotes2.data.local

//Room database configuration

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [NoteEntity::class], version = 5, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mindnotes_database"
                )
                    .addMigrations(object : Migration(4, 5) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE notes ADD COLUMN reviewGroupId INTEGER")
                            db.execSQL("ALTER TABLE notes ADD COLUMN pendingReminderDate TEXT")
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
