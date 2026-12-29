package com.odkan.android.agent.runtime.tools

import com.odkan.android.agent.runtime.event.UniversalNotificationListenerService
import org.json.JSONArray
import org.json.JSONObject

object ReadNotificationsTool : AgentTool {
    override val name = "read_notifications"
    override val description = "Reads recent or active device notifications (unread messages, emails, alerts) without opening apps."
    override val parametersSchema = schema(
        properties = mapOf(
            "package_filter" to prop("STRING", "Optional package substring filter."),
            "limit" to prop("INTEGER", "Maximum number of notifications to return (default 15).")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val filter = args.optString("package_filter").takeIf { it.isNotBlank() }
        val limit = args.optInt("limit", 15).coerceIn(1, 30)
        val events = UniversalNotificationListenerService.getSnapshot(limit = limit, packageFilter = filter)
        val arr = JSONArray()
        events.forEach { ev ->
            arr.put(JSONObject().apply {
                put("key", ev.key)
                put("package", ev.packageName)
                put("title", ev.title)
                put("content", ev.content)
                put("timestamp", ev.postTime)
            })
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("listener_connected", UniversalNotificationListenerService.isConnected)
                put("count", events.size)
                put("notifications", arr)
            },
            statusMessage = trEn("Bildirimler okunuyor", "Reading notifications")
        )
    }
}

object ClearNotificationsTool : AgentTool {
    override val name = "clear_notifications"
    override val description = "Clears/dismisses active device notifications by notification key, by package_filter, or all dismissible notifications (clear_all=true)."
    override val parametersSchema = schema(
        properties = mapOf(
            "key" to prop("STRING", "Optional exact notification key returned by read_notifications."),
            "package_filter" to prop("STRING", "Optional package name substring (e.g. 'whatsapp') to clear matching notifications."),
            "clear_all" to prop("BOOLEAN", "Set true to dismiss all clearable notifications.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val key = args.optString("key").takeIf { it.isNotBlank() }
        val filter = args.optString("package_filter").takeIf { it.isNotBlank() }
        val clearAll = args.optBoolean("clear_all", false)

        if (key == null && filter == null && !clearAll) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Provide key, package_filter, or clear_all=true.")
                }
            )
        }

        val cleared = UniversalNotificationListenerService.clearNotifications(
            key = key,
            packageFilter = filter,
            clearAll = clearAll
        )
        if (cleared < 0) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Notification access permission is not enabled for Odkan.")
                }
            )
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("cleared_count", cleared)
            }
        )
    }
}
