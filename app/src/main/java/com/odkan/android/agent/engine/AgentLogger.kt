package com.odkan.android.agent.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

enum class LogCategory {
    SESSION,
    LLM_REQ,
    LLM_RES,
    TOOL,
    ERROR
}

data class AgentLogEntry(
    val id: Long,
    val timestamp: String,
    val category: LogCategory,
    val title: String,
    val detail: String,
    val durationMs: Long? = null
)

object AgentLogger {
    private const val TAG = "OdkanAgent"
    private const val MAX_ENTRIES = 150
    private const val LOG_FILE_NAME = "odkan_session_logs.json"
    private val idGen = AtomicLong(1)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val diskExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var logFile: File? = null

    private val _logs = MutableStateFlow<List<AgentLogEntry>>(emptyList())
    val logs: StateFlow<List<AgentLogEntry>> = _logs.asStateFlow()

    fun init(context: Context) {
        if (logFile != null) return
        val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
        logFile = file
        if (!file.exists()) return
        try {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val arr = JSONArray(raw)
            val loaded = mutableListOf<AgentLogEntry>()
            var maxId = 0L
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optLong("id", (i + 1).toLong())
                if (id > maxId) maxId = id
                val cat = try {
                    LogCategory.valueOf(obj.optString("category", LogCategory.SESSION.name))
                } catch (_: Exception) {
                    LogCategory.SESSION
                }
                val dur = if (obj.has("durationMs") && !obj.isNull("durationMs")) obj.optLong("durationMs") else null
                loaded.add(
                    AgentLogEntry(
                        id = id,
                        timestamp = obj.optString("timestamp", ""),
                        category = cat,
                        title = obj.optString("title", ""),
                        detail = obj.optString("detail", ""),
                        durationMs = dur
                    )
                )
            }
            idGen.set(maxId + 1)
            _logs.value = loaded.take(MAX_ENTRIES)
        } catch (_: Exception) {}
    }

    fun log(
        category: LogCategory,
        title: String,
        detail: String = "",
        durationMs: Long? = null
    ) {
        val entry = AgentLogEntry(
            id = idGen.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            category = category,
            title = title,
            detail = detail,
            durationMs = durationMs
        )

        val logLine = "[${entry.category}] ${entry.title}" +
            (if (durationMs != null) " (${durationMs}ms)" else "") +
            (if (detail.isNotBlank()) " -> ${detail.take(300)}" else "")
        if (category == LogCategory.ERROR) Log.e(TAG, logLine) else Log.d(TAG, logLine)

        val updated = (listOf(entry) + _logs.value).take(MAX_ENTRIES)
        _logs.value = updated
        persistAsync(updated)
    }

    fun clear() {
        _logs.value = emptyList()
        persistAsync(emptyList())
    }

    private fun persistAsync(entries: List<AgentLogEntry>) {
        val target = logFile ?: return
        val snapshot = entries.toList()
        diskExecutor.execute {
            try {
                val arr = JSONArray()
                snapshot.forEach { e ->
                    arr.put(JSONObject().apply {
                        put("id", e.id)
                        put("timestamp", e.timestamp)
                        put("category", e.category.name)
                        put("title", e.title)
                        put("detail", e.detail.take(2000))
                        if (e.durationMs != null) put("durationMs", e.durationMs)
                    })
                }
                target.writeText(arr.toString(), Charsets.UTF_8)
            } catch (_: Exception) {}
        }
    }

    fun exportAsText(): String {
        return _logs.value.reversed().joinToString("\n\n") { e ->
            val dur = if (e.durationMs != null) " [${e.durationMs}ms]" else ""
            "${e.timestamp} [${e.category}]$dur ${e.title}\n${e.detail}".trim()
        }
    }
}
