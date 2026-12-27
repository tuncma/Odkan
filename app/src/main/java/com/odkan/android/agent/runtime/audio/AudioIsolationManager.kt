package com.odkan.android.agent.runtime.audio

import android.content.Context
import com.odkan.android.agent.runtime.memory.AgentDatabase
import com.odkan.android.agent.runtime.memory.AudioJournalEntity
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AudioIsolationManager(
    private val context: Context,
    private val executionManager: UniversalExecutionManager
) {
    private val audioJournalDao = AgentDatabase.getInstance(context).audioJournalDao()
    private val coroutineScope = CoroutineScope(Dispatchers.IO)
    private val originalStates = mutableMapOf<String, String>()

    init {
        // Uygulama yeniden başlatıldığında veritabanındaki yarım kalan rollback'leri yükle
        coroutineScope.launch {
            val pending = audioJournalDao.getAllPendingRollbacks()
            pending.forEach { entity ->
                originalStates[entity.packageName] = entity.originalState
            }
        }
    }

    fun isolatePackageAudio(packageName: String): Boolean {
        // Eğer paket zaten izole edilmişse orijinal durumu ezme (Race condition ve overwrite koruması)
        if (originalStates.containsKey(packageName)) {
            return true
        }

        // 1. Orijinal AppOps durumunu oku ve kaydet
        val checkResult = executionManager.runPrivileged("cmd appops get $packageName PLAY_AUDIO")
        val currentState = when {
            checkResult.stdout.contains("allow", ignoreCase = true) -> "allow"
            checkResult.stdout.contains("ignore", ignoreCase = true) -> "ignore"
            checkResult.stdout.contains("deny", ignoreCase = true) -> "deny"
            else -> "default"
        }
        originalStates[packageName] = currentState

        // 2. Durumu diskteki Room veritabanına kalıcı olarak yaz (Crash-resilience)
        coroutineScope.launch {
            audioJournalDao.recordMute(
                AudioJournalEntity(
                    packageName = packageName,
                    originalState = currentState
                )
            )
        }

        // 3. Ses erişimini sessizce düşür (ignore)
        val muteResult = executionManager.runPrivileged("cmd appops set $packageName PLAY_AUDIO ignore")
        return muteResult.isSuccess
    }

    fun rollbackPackageAudio(packageName: String): Boolean {
        val originalState = originalStates.remove(packageName) ?: "default"
        val restoreResult = executionManager.runPrivileged("cmd appops set $packageName PLAY_AUDIO $originalState")

        coroutineScope.launch {
            audioJournalDao.removeJournal(packageName)
        }
        return restoreResult.isSuccess
    }

    fun rollbackAll() {
        val packagesToRollback = originalStates.keys.toList()
        packagesToRollback.forEach { pkg ->
            rollbackPackageAudio(pkg)
        }

        coroutineScope.launch {
            audioJournalDao.clearAll()
        }
    }
}
