package com.odkan.android.agent.runtime.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AudioJournalEntity::class,
        UserMemoryEntity::class,
        ScheduledTaskEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AgentDatabase : RoomDatabase() {

    abstract fun audioJournalDao(): AudioJournalDao
    abstract fun userMemoryDao(): UserMemoryDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao

    companion object {
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS heuristic_rules")
            }
        }

        @Volatile
        private var INSTANCE: AgentDatabase? = null

        fun getInstance(context: Context): AgentDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AgentDatabase::class.java,
                    "odkan_agent.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
