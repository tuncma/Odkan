package com.odkan.android.agent.runtime.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.odkan.android.agent.OdkanApplication
import com.odkan.android.agent.settings.AgentExecutionMode
import java.util.concurrent.TimeUnit

class ScheduledTaskWorker(context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val appContext = applicationContext
        val database = AgentDatabase.getInstance(appContext)
        val dao = database.scheduledTaskDao()
        val now = System.currentTimeMillis()

        val pendingTasks = dao.getPending()
        val dueTasks = pendingTasks.filter { it.nextRunTime <= now }

        val app = appContext.applicationContext as? OdkanApplication
        val orchestrator = app?.orchestrator

        dueTasks.forEach { task ->
            dao.updateStatus(task.id, "RUNNING", task.nextRunTime)

            try {
                val success = orchestrator?.executeAutonomousGoal(
                    userGoal = task.title,
                    mode = AgentExecutionMode.PRIMARY_DISPLAY,
                    bringToFrontOnFinish = false
                ) == true

                val nextRun = now + 24 * 60 * 60 * 1000L
                val isRepeating = task.cronExpression.isNotBlank() &&
                    !task.cronExpression.equals("once", ignoreCase = true)
                val nextStatus = when {
                    !success -> "FAILED"
                    isRepeating -> "PENDING"
                    else -> "COMPLETED"
                }
                dao.updateStatus(task.id, nextStatus, nextRun)
            } catch (_: Exception) {
                dao.updateStatus(task.id, "FAILED", now + 60 * 60 * 1000L)
            }
        }

        // Bekleyen bir sonraki görev varsa WorkManager'ı ona göre yeniden planla
        val nextPending = dao.getPending().minByOrNull { it.nextRunTime }
        if (nextPending != null) {
            val delayMs = (nextPending.nextRunTime - System.currentTimeMillis()).coerceAtLeast(1000L)
            enqueue(appContext, delayMs)
        }

        return Result.success()
    }

    companion object {
        const val WORKER_NAME = "ScheduledTaskWorker"

        fun enqueue(context: Context, delayMs: Long = 60_000L) {
            val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
                .setInitialDelay(delayMs.coerceAtLeast(1000L), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORKER_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}