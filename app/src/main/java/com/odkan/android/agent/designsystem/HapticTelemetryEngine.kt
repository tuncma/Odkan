package com.odkan.android.agent.designsystem

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class HapticTelemetryEngine(context: Context) {

    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vibratorManager.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    fun playVirtualTap() {
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 6ms @ 35 amplitude: Hafif mikro impuls
            vibrator.vibrate(VibrationEffect.createOneShot(6, 35))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(6)
        }
    }

    fun playHeuristicHit() {
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 12ms @ 70 amplitude: Mekanik röle oturma hissi
            vibrator.vibrate(VibrationEffect.createOneShot(12, 70))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(12)
        }
    }

    fun playInterventionAlert() {
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Senkopik çift vuruş: 70ms -> 80ms es -> 110ms güçlü vuruş
            val timings = longArrayOf(0, 70, 80, 110)
            val amplitudes = intArrayOf(0, 180, 0, 255)
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(longArrayOf(0, 70, 80, 110), -1)
        }
    }

    fun playCircuitBreaker() {
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 3 kademeli ABS fren hissi
            val timings = longArrayOf(0, 20, 30, 20, 30, 40)
            val amplitudes = intArrayOf(0, 255, 0, 200, 0, 150)
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(longArrayOf(0, 20, 30, 20, 30, 40), -1)
        }
    }
}
