package com.odkan.android.agent.engine

import com.odkan.android.agent.runtime.input.DualLayerInputEngine
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import java.util.ArrayDeque

class LoopGuard(
    private val inputEngine: DualLayerInputEngine,
    private val executionManager: UniversalExecutionManager,
    private val targetDisplayId: Int,
    private val maxRepeatThreshold: Int = 3,
    private val maxCircuitBreakerAttempts: Int = 3
) {
    private var lastUiHash: String = ""
    private var repeatCount: Int = 0
    private var healingAttempts: Int = 0

    // A-B-A-B veya A-B-C-A-B-C döngüsel salınımları yakalamak için kayan pencere (Ring Buffer)
    private val hashHistoryRingBuffer = ArrayDeque<String>(6)

    fun evaluateState(currentHash: String): LoopGuardStatus {
        if (currentHash.isEmpty() || currentHash == "EMPTY_TREE") {
            return LoopGuardStatus.HEALTHY
        }

        // 1. Düz kilitlenme (Statik aynı ekranda takılma)
        if (currentHash == lastUiHash) {
            repeatCount++
        } else {
            repeatCount = 0
            lastUiHash = currentHash
        }

        // 2. Kayan pencereye ekleme ve salınım analizi (A-B-A-B)
        if (hashHistoryRingBuffer.size >= 6) {
            hashHistoryRingBuffer.removeFirst()
        }
        hashHistoryRingBuffer.addLast(currentHash)

        val isOscillating = detectOscillation()

        return if (repeatCount >= maxRepeatThreshold || isOscillating) {
            if (healingAttempts >= maxCircuitBreakerAttempts) {
                LoopGuardStatus.CIRCUIT_BREAKER_TRIPPED
            } else {
                LoopGuardStatus.STUCK_DETECTED
            }
        } else {
            LoopGuardStatus.HEALTHY
        }
    }

    private fun detectOscillation(): Boolean {
        if (hashHistoryRingBuffer.size < 4) return false
        val list = hashHistoryRingBuffer.toList()
        val n = list.size

        // A-B-A-B paterni kontrolü
        if (n >= 4 && list[n - 1] == list[n - 3] && list[n - 2] == list[n - 4] && list[n - 1] != list[n - 2]) {
            return true
        }

        // A-B-C-A-B-C paterni kontrolü
        if (n >= 6 && list[n - 1] == list[n - 4] && list[n - 2] == list[n - 5] && list[n - 3] == list[n - 6]) {
            return true
        }

        return false
    }

    suspend fun attemptSelfHealing(packageName: String): Boolean {
        if (healingAttempts >= maxCircuitBreakerAttempts) {
            return false
        }
        healingAttempts++

        when (healingAttempts) {
            1 -> {
                // Kademe 1: Güvenli geri tuşu (Shizuku gerektirmez)
                inputEngine.executeBackAction()
                kotlinx.coroutines.delay(350)
            }
            2 -> {
                // Kademe 2: Dış boşluğa dokunma + geri tuşu (modal / overlay kapatma)
                inputEngine.executeVerifiedTap(10f, 10f)
                kotlinx.coroutines.delay(250)
                inputEngine.executeBackAction()
                kotlinx.coroutines.delay(350)
            }
            else -> {
                // Kademe 3: Uygulamayı zorla durdurup yeniden başlatma (yalnızca Shizuku varsa)
                if (executionManager.isPrivilegedAvailable()) {
                    executionManager.runPrivileged("am force-stop $packageName")
                    kotlinx.coroutines.delay(300)
                    executionManager.runPrivileged("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $packageName --display $targetDisplayId -f 0x10000000")
                } else {
                    inputEngine.executeBackAction()
                    kotlinx.coroutines.delay(350)
                }
            }
        }

        repeatCount = 0
        hashHistoryRingBuffer.clear()
        return true
    }

    fun reset() {
        lastUiHash = ""
        repeatCount = 0
        healingAttempts = 0
        hashHistoryRingBuffer.clear()
    }
}

enum class LoopGuardStatus {
    HEALTHY,
    STUCK_DETECTED,
    CIRCUIT_BREAKER_TRIPPED
}
