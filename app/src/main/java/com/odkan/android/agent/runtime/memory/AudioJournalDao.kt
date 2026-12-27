package com.odkan.android.agent.runtime.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AudioJournalDao {

    @Query("SELECT * FROM audio_rollback_journal")
    suspend fun getAllPendingRollbacks(): List<AudioJournalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordMute(journal: AudioJournalEntity)

    @Query("DELETE FROM audio_rollback_journal WHERE packageName = :packageName")
    suspend fun removeJournal(packageName: String)

    @Query("DELETE FROM audio_rollback_journal")
    suspend fun clearAll()
}
