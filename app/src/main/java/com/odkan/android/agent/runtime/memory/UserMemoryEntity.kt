package com.odkan.android.agent.runtime.memory

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_memory")
data class UserMemoryEntity(
    @PrimaryKey
    val memoryKey: String,
    val category: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)
