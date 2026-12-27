package com.odkan.android.agent.runtime.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: ScheduledTaskEntity)

    @Query("SELECT * FROM scheduled_tasks WHERE status = 'PENDING' ORDER BY nextRunTime ASC")
    suspend fun getPending(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks ORDER BY nextRunTime ASC")
    fun getAll(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks ORDER BY nextRunTime ASC")
    suspend fun getAllOnce(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun getById(id: String): ScheduledTaskEntity?

    @Query("UPDATE scheduled_tasks SET status = :status, nextRunTime = :nextRunTime WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, nextRunTime: Long)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM scheduled_tasks WHERE status = 'CANCELLED'")
    suspend fun clearCancelled()
}