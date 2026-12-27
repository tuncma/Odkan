package com.odkan.android.agent.engine

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    private val idGen = AtomicLong(1)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _logs = MutableStateFlow<List<AgentLogEntry>>(emptyList())
    val logs: StateFlow<List<AgentLogEntry>> = _logs.asStateFlow()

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

        val current = _logs.value
        val updated = (listOf(entry) + current).take(MAX_ENTRIES)
        _logs.value = updated
    }

    fun clear() {
        _logs.value = emptyList()
    }

    fun exportAsText(): String {
        return _logs.value.reversed().joinToString("\n\n") { e ->
            val dur = if (e.durationMs != null) " [${e.durationMs}ms]" else ""
            "${e.timestamp} [${e.category}]$dur ${e.title}\n${e.detail}".trim()
        }
    }
}
