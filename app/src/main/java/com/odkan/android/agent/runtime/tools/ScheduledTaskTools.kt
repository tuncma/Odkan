package com.odkan.android.agent.runtime.tools

import com.odkan.android.agent.runtime.memory.AgentDatabase
import com.odkan.android.agent.runtime.memory.ScheduledTaskEntity
import com.odkan.android.agent.runtime.memory.ScheduledTaskWorker
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object ScheduleTaskTool : AgentTool {
    override val name = "schedule_task"
    override val description = "Schedules a task to run at a specific time. Stores the task in local database and triggers it via WorkManager."
    override val parametersSchema = schema(
        properties = mapOf(
            "title" to prop("STRING", "Task goal instruction to execute when triggered (e.g. 'Bugünkü hava durumunu oku')."),
            "description" to prop("STRING", "Optional detailed description."),
            "cron_expression" to prop("STRING", "Use 'once' for one-time execution (default), or 'daily' / cron string for daily repeat."),
            "next_run_time" to prop("INTEGER", "Epoch milliseconds when the task should first run."),
            "tool_name" to prop("STRING", "Optional hint tool name."),
            "tool_args" to prop("STRING", "Optional JSON string of arguments.")
        ),
        required = listOf("title", "next_run_time")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val title = args.getString("title").trim()
        val description = args.optString("description", "").trim().ifEmpty { null }
        val cronExpr = args.optString("cron_expression", "once").trim().ifEmpty { "once" }
        val nextRun = args.getLong("next_run_time")
        val toolName = args.optString("tool_name", "").trim()
        val toolArgs = args.optString("tool_args", "{}").trim()
        val id = UUID.randomUUID().toString()

        val db = AgentDatabase.getInstance(ctx.appContext)
        val dao = db.scheduledTaskDao()

        dao.insert(
            ScheduledTaskEntity(
                id = id,
                title = title,
                description = description,
                cronExpression = cronExpr,
                nextRunTime = nextRun,
                status = "PENDING",
                toolName = toolName,
                toolArgs = toolArgs
            )
        )

        // WorkManager'ı tetikle
        val delayMs = (nextRun - System.currentTimeMillis()).coerceAtLeast(1000L)
        ScheduledTaskWorker.enqueue(ctx.appContext, delayMs)

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("task_id", id)
                put("next_run_time", nextRun)
            },
            statusMessage = "Zamanlanmış görev oluşturuldu: $title"
        )
    }
}

object ListScheduledTasksTool : AgentTool {
    override val name = "list_scheduled_tasks"
    override val description = "Lists all scheduled tasks with their status and next run time."
    override val parametersSchema = schema(
        properties = mapOf(
            "status" to prop("STRING", "Optional filter: PENDING, RUNNING, COMPLETED, FAILED, CANCELLED, or ALL.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val filter = args.optString("status", "ALL").uppercase()
        val db = AgentDatabase.getInstance(ctx.appContext)
        val dao = db.scheduledTaskDao()

        val all = dao.getAllOnce()

        val arr = JSONArray()
        all.forEach { t ->
            if (filter == "ALL" || t.status == filter) {
                arr.put(JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("description", t.description ?: "")
                    put("cron_expression", t.cronExpression)
                    put("next_run_time", t.nextRunTime)
                    put("status", t.status)
                    put("tool_name", t.toolName)
                    put("tool_args", t.toolArgs)
                    put("created_at", t.createdAt)
                })
            }
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("count", arr.length())
                put("tasks", arr)
            },
            statusMessage = "${arr.length()} zamanlanmış görev listelendi"
        )
    }
}

object CancelScheduledTaskTool : AgentTool {
    override val name = "cancel_scheduled_task"
    override val description = "Cancels a scheduled task by its ID."
    override val parametersSchema = schema(
        properties = mapOf(
            "id" to prop("STRING", "The ID of the scheduled task to cancel.")
        ),
        required = listOf("id")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val id = args.getString("id").trim()
        val db = AgentDatabase.getInstance(ctx.appContext)
        val dao = db.scheduledTaskDao()

        dao.deleteById(id)

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("id", id)
            },
            statusMessage = "Zamanlanmış görev iptal edildi: $id"
        )
    }
}