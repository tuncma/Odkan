package com.odkan.android.agent.runtime.memory

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "audio_rollback_journal")
data class AudioJournalEntity(
    @PrimaryKey
    val packageName: String,
    val originalState: String, // "allow", "ignore", "default"
    val mutedAt: Long = System.currentTimeMillis()
)
