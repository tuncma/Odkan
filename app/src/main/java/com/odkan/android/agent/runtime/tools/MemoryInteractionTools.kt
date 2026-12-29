package com.odkan.android.agent.runtime.tools

import com.odkan.android.agent.runtime.memory.UserMemoryEntity
import org.json.JSONArray
import org.json.JSONObject

object RecallTool : AgentTool {
    override val name = "recall"
    override val description = "Searches the dynamic memory pool for relevant user preferences, habits, aliases, or past app experiences matching a query."
    override val parametersSchema = schema(
        properties = mapOf(
            "query" to prop("STRING", "Keywords to search for (e.g. 'getir ekmek', 'profile', 'address'). Leave empty for recent notes.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val query = args.optString("query", "").trim().lowercase()
        val all = ctx.userMemoryDao.getAll()
        val tokens = query.split(Regex("\\s+")).filter { it.length >= 2 }

        val matched = if (tokens.isEmpty()) {
            all.take(5)
        } else {
            all.map { item ->
                val hay = "${item.memoryKey} ${item.category} ${item.value}".lowercase()
                val score = tokens.count { hay.contains(it) }
                item to score
            }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(5)
                .map { it.first }
        }

        val arr = JSONArray()
        matched.forEach { item ->
            arr.put(JSONObject().apply {
                put("key", item.memoryKey)
                put("tags", item.category)
                put("value", item.value)
            })
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("count", matched.size)
                put("memories", arr)
            },
            statusMessage = trEn("Hafıza sorgulandı", "Memory queried")
        )
    }
}

object RememberTool : AgentTool {
    override val name = "remember"
    override val description = "Saves or updates a concise durable user fact, preference, or learned app experience in the memory pool."
    override val parametersSchema = schema(
        properties = mapOf(
            "key" to prop("STRING", "Unique snake_case identifier (e.g. 'getir_bread_pref', 'user_age')."),
            "value" to prop("STRING", "Concise factual statement or learned lesson."),
            "tags" to prop("STRING", "Optional short search tags (e.g. 'getir shopping', 'profile').")
        ),
        required = listOf("key", "value")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val key = args.getString("key").trim()
        val value = args.getString("value").trim()
        val tags = args.optString("tags", "general").trim().ifEmpty { "general" }
        ctx.userMemoryDao.upsert(UserMemoryEntity(memoryKey = key, category = tags, value = value))
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("saved", true)
                put("key", key)
            },
            statusMessage = trEn("Hafızaya kaydedildi", "Saved to memory")
        )
    }
}

object AskUserTool : AgentTool {
    override val name = "ask_user"
    override val description = "Pauses execution and asks the user a clarifying question, disambiguation choice, or confirmation before proceeding."
    override val parametersSchema = schema(
        properties = mapOf(
            "question" to prop("STRING", "Clear, concise question in the user's language."),
            "options" to JSONObject().apply {
                put("type", "ARRAY")
                put("description", "Optional short selectable answer choices.")
                put("items", JSONObject().apply { put("type", "STRING") })
            }
        ),
        required = listOf("question")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val question = args.getString("question")
        val opts = mutableListOf<String>()
        val optArray = args.optJSONArray("options")
        if (optArray != null) {
            for (i in 0 until optArray.length()) {
                val item = optArray.optString(i).trim()
                if (item.isNotEmpty()) opts.add(item)
            }
        }
        return ToolExecutionOutcome.AskUser(question = question, options = opts)
    }
}

object FinishTaskTool : AgentTool {
    override val name = "finish_task"
    override val description = "Completes the session and delivers a concise plain-text result to the user (no Markdown or emojis). Set succeeded=true ONLY when directly verified in the latest screen_dom/tool output; set succeeded=false if not found or failed."
    override val parametersSchema = schema(
        properties = mapOf(
            "summary" to prop("STRING", "1-2 short plain-text sentences summarizing the actual outcome in Reply Language (no markdown **, no bullet lists, no emojis, unless user explicitly asked for a detailed list)."),
            "succeeded" to prop("BOOLEAN", "True ONLY if the requested task was actually verified complete; false if blocked, not found, or unverified."),
            "evidence" to prop("STRING", "Exact element/state from the latest screen_dom or tool output proving completion (e.g. 'Pil yüzdesini göster [on]'), or brief failure reason if succeeded=false."),
            "learned_key" to prop("STRING", "Optional snake_case key if a durable user preference or non-obvious app obstacle solution was learned in this session."),
            "learned_note" to prop("STRING", "Optional 1-sentence lesson to save into the memory pool for future sessions.")
        ),
        required = listOf("summary", "succeeded")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val summary = args.getString("summary")
        val succeeded = args.optBoolean("succeeded", true)
        val evidence = args.optString("evidence", "").trim()
        val learnedNote = args.optString("learned_note", "").trim()
        if (succeeded && learnedNote.isNotEmpty()) {
            val learnedKey = args.optString("learned_key", "").trim()
                .ifEmpty { "lesson_${System.currentTimeMillis()}" }
            ctx.userMemoryDao.upsert(
                UserMemoryEntity(
                    memoryKey = learnedKey,
                    category = "experience",
                    value = learnedNote
                )
            )
        }
        return ToolExecutionOutcome.Finish(summary = summary, succeeded = succeeded, evidence = evidence)
    }
}
