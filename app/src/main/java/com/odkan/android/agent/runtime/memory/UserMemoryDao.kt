package com.odkan.android.agent.runtime.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface UserMemoryDao {

    @Query("SELECT * FROM user_memory ORDER BY updatedAt DESC")
    suspend fun getAll(): List<UserMemoryEntity>

    @Query("SELECT * FROM user_memory WHERE category = :category ORDER BY updatedAt DESC")
    suspend fun getByCategory(category: String): List<UserMemoryEntity>

    @Query("SELECT * FROM user_memory WHERE memoryKey = :key LIMIT 1")
    suspend fun getByKey(key: String): UserMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: UserMemoryEntity)

    @Query("DELETE FROM user_memory WHERE memoryKey = :key")
    suspend fun deleteByKey(key: String)
}
