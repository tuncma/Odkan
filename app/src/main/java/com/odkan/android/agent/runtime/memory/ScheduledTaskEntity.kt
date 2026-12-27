package com.odkan.android.agent.runtime.memory

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val description: String?,
    val cronExpression: String, //ör. "0 9 * * *" (günlük sabah 09:00)
    val nextRunTime: Long, //epoch millis
    val status: String, //PENDING, RUNNING, COMPLETED, FAILED, CANCELLED
    val toolName: String, //schedule_task için çağrılacak araç adı
    val toolArgs: String, //JSON string
    val createdAt: Long = System.currentTimeMillis()
)