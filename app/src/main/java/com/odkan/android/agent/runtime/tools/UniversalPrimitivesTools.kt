package com.odkan.android.agent.runtime.tools

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

object SendIntentTool : AgentTool {
    override val name = "send_intent"
    override val description = "Constructs and launches any Android Intent dynamically (Settings screens, URLs, geo maps, wa.me, dialer/call, SET_ALARM, ACTION_SEND share, etc.) and returns screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "action" to prop("STRING", "Android Intent action (e.g. 'android.intent.action.VIEW', 'android.settings.SETTINGS', 'android.intent.action.SET_ALARM')."),
            "uri" to prop("STRING", "Optional data URI (e.g. 'https://...', 'tel:...', 'geo:0,0?q=...', 'smsto:...')."),
            "mime_type" to prop("STRING", "Optional MIME type (e.g. 'text/plain')."),
            "package_name" to prop("STRING", "Optional target package name."),
            "extras_json" to prop("STRING", "Optional JSON object of Intent extras (strings, ints, booleans)."),
            "capture_dom" to prop("BOOLEAN", "Whether to return updated screen_dom after launch (default true).")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val action = args.optString("action", "").trim().ifEmpty { Intent.ACTION_VIEW }
        val uriStr = args.optString("uri", "").trim()
        val mimeType = args.optString("mime_type", "").trim()
        val pkg = args.optString("package_name", "").trim()
        val extrasRaw = args.optString("extras_json", "").trim()
        val wantDom = args.optBoolean("capture_dom", true)

        return try {
            val intent = Intent(action).apply {
                val parsedUri = uriStr.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
                if (parsedUri != null && mimeType.isNotEmpty()) {
                    setDataAndType(parsedUri, mimeType)
                } else if (parsedUri != null) {
                    data = parsedUri
                } else if (mimeType.isNotEmpty()) {
                    type = mimeType
                }
                if (pkg.isNotEmpty()) setPackage(pkg)
                if (extrasRaw.isNotEmpty()) {
                    val obj = JSONObject(extrasRaw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        when (val v = obj.get(k)) {
                            is Boolean -> putExtra(k, v)
                            is Int -> putExtra(k, v)
                            is Long -> putExtra(k, v)
                            is Double -> putExtra(k, v)
                            else -> putExtra(k, v.toString())
                        }
                    }
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.appContext.startActivity(intent)
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("action", action)
                    if (wantDom) put("screen_dom", captureSettledScreenDom(ctx, initialDelayMs = 600L))
                },
                isEphemeralScreenData = wantDom,
                statusMessage = trEn("Intent başlatıldı", "Intent launched")
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Failed to start Intent")
                }
            )
        }
    }
}

object QueryContentTool : AgentTool {
    override val name = "query_content"
    override val description = "Queries any Android ContentProvider URI (e.g. content://sms, content://com.android.contacts/data/phones, content://com.android.calendar/events) dynamically."
    override val parametersSchema = schema(
        properties = mapOf(
            "uri" to prop("STRING", "Content URI to query."),
            "columns" to prop("STRING", "Optional comma-separated column names."),
            "where" to prop("STRING", "Optional SQL WHERE clause without 'WHERE'."),
            "order_by" to prop("STRING", "Optional SQL ORDER BY clause."),
            "limit" to prop("INTEGER", "Max rows to return (default 15, max 30).")
        ),
        required = listOf("uri")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val uriStr = args.optString("uri", "").trim()
        if (uriStr.isBlank()) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "uri is required.") })
        }
        val projection = args.optString("columns", "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }?.toTypedArray()
        val where = args.optString("where", "").trim().ifEmpty { null }
        val orderBy = args.optString("order_by", "").trim().ifEmpty { null }
        val limit = args.optInt("limit", 15).coerceIn(1, 30)

        return withContext(Dispatchers.IO) {
            try {
                val rows = JSONArray()
                ctx.appContext.contentResolver.query(Uri.parse(uriStr), projection, where, null, orderBy)?.use { cursor ->
                    val colNames = cursor.columnNames
                    while (cursor.moveToNext() && rows.length() < limit) {
                        val row = JSONObject()
                        for (i in colNames.indices) {
                            val v = try { cursor.getString(i) } catch (_: Exception) { null }
                            if (v != null) row.put(colNames[i], v.take(200))
                        }
                        rows.put(row)
                    }
                }
                ToolExecutionOutcome.Continue(
                    JSONObject().apply {
                        put("success", true)
                        put("count", rows.length())
                        put("rows", rows)
                    }
                )
            } catch (e: SecurityException) {
                ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "Permission denied: ${e.localizedMessage}") })
            } catch (e: Exception) {
                ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", e.localizedMessage ?: "Query failed") })
            }
        }
    }
}

object ExecShellTool : AgentTool {
    override val name = "exec_shell"
    override val description = "Executes a dynamic Android shell command via Shizuku (settings, dumpsys, am, pm, screencap, ls, etc.). Reports unavailable if Shizuku is not active."
    override val parametersSchema = schema(
        properties = mapOf(
            "command" to prop("STRING", "Shell command to run.")
        ),
        required = listOf("command")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val cmd = args.optString("command", "").trim()
        if (cmd.isBlank()) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "command is required.") })
        }
        val em = ctx.executionManager
        if (em == null || !em.isPrivilegedAvailable()) {
            return ToolExecutionOutcome.Continue(
                JSONObject().apply {
                    put("success", false)
                    put("available", false)
                    put("error", "Shizuku is not active on this device. Use send_intent, query_content, or UI actions instead.")
                }
            )
        }
        val res = withContext(Dispatchers.IO) { em.runPrivileged(cmd) }
        return ToolExecutionOutcome.Continue(
            JSONObject().apply {
                put("success", res.isSuccess)
                put("exit_code", res.exitCode)
                put("stdout", res.stdout.take(3000))
                if (res.stderr.isNotBlank()) put("stderr", res.stderr.take(1000))
            }
        )
    }
}

object TouchGestureTool : AgentTool {
    override val name = "touch_gesture"
    override val description = "Performs advanced touch gestures: long_press, swipe, draw_path, or pinch_zoom."
    override val parametersSchema = schema(
        properties = mapOf(
            "gesture" to prop("STRING", "One of: long_press, swipe, draw_path, pinch_zoom"),
            "element_id" to prop("INTEGER", "Element id for long_press."),
            "x" to prop("INTEGER", "Start/center X pixel."),
            "y" to prop("INTEGER", "Start/center Y pixel."),
            "end_x" to prop("INTEGER", "End X pixel for swipe."),
            "end_y" to prop("INTEGER", "End Y pixel for swipe."),
            "points" to JSONObject().apply {
                put("type", "ARRAY")
                put("description", "Coordinate pairs 'x,y' for draw_path.")
                put("items", prop("STRING", "Point 'x,y'."))
            },
            "zoom_direction" to prop("STRING", "'in' or 'out' for pinch_zoom.")
        ),
        required = listOf("gesture")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val g = args.optString("gesture", "").trim().lowercase(Locale.ROOT)
        val ok = when (g) {
            "long_press" -> when {
                args.has("element_id") -> ctx.inputEngine.executeLongPressNode(args.getInt("element_id"))
                args.has("x") && args.has("y") -> ctx.inputEngine.executeLongPressCoords(args.getInt("x").toFloat(), args.getInt("y").toFloat())
                else -> false
            }
            "swipe" -> ctx.inputEngine.executeSwipe(
                args.optInt("x", 0).toFloat(),
                args.optInt("y", 0).toFloat(),
                args.optInt("end_x", 0).toFloat(),
                args.optInt("end_y", 0).toFloat()
            )
            "draw_path" -> {
                val arr = args.optJSONArray("points")
                val parsed = mutableListOf<Pair<Float, Float>>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val parts = arr.optString(i, "").split(",")
                        if (parts.size == 2) {
                            val px = parts[0].trim().toFloatOrNull()
                            val py = parts[1].trim().toFloatOrNull()
                            if (px != null && py != null) parsed.add(px to py)
                        }
                    }
                }
                ctx.inputEngine.executePath(parsed)
            }
            "pinch_zoom" -> {
                val dm = ctx.appContext.resources.displayMetrics
                val cx = if (args.has("x")) args.getInt("x").toFloat() else dm.widthPixels * 0.5f
                val cy = if (args.has("y")) args.getInt("y").toFloat() else dm.heightPixels * 0.5f
                val zoomIn = args.optString("zoom_direction", "in").lowercase(Locale.ROOT) != "out"
                ctx.inputEngine.executePinchZoom(cx, cy, zoomIn)
            }
            else -> false
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", ok)
                put("gesture", g)
                if (ctx.captureDom) put("screen_dom", captureSettledScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Dokunma hareketi ($g)", "Touch gesture ($g)")
        )
    }
}

object FetchWebTool : AgentTool {
    override val name = "fetch_web"
    override val description = "Silently fetches live web/API data or runs a background web search without opening Chrome on screen. Use for real-time prices, weather, news, or REST APIs when the user did NOT ask to view a page on screen."
    override val parametersSchema = schema(
        properties = mapOf(
            "url" to prop("STRING", "Optional direct URL (http/https) or REST API endpoint to fetch."),
            "search_query" to prop("STRING", "Optional search query when no direct URL is known."),
            "method" to prop("STRING", "HTTP method: GET (default) or POST."),
            "body" to prop("STRING", "Optional body payload for POST requests."),
            "headers_json" to prop("STRING", "Optional JSON object of HTTP request headers.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val rawUrl = args.optString("url", "").trim()
        val query = args.optString("search_query", "").trim()
        val method = args.optString("method", "GET").trim().uppercase(Locale.ROOT).ifEmpty { "GET" }
        val body = args.optString("body", "")
        val headersRaw = args.optString("headers_json", "").trim()

        if (rawUrl.isEmpty() && query.isEmpty()) {
            return ToolExecutionOutcome.Continue(
                JSONObject().apply {
                    put("success", false)
                    put("error", "Provide either 'url' or 'search_query'.")
                }
            )
        }

        return withContext(Dispatchers.IO) {
            if (rawUrl.isNotEmpty()) {
                val res = performHttpFetch(rawUrl, method, body, headersRaw)
                ToolExecutionOutcome.Continue(res, statusMessage = trEn("Web verisi okunuyor", "Reading web data"))
            } else {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val ddgRes = performHttpFetch(
                    "https://html.duckduckgo.com/html/?q=$encoded",
                    "GET",
                    "",
                    ""
                )
                val ddgOk = ddgRes.optBoolean("success", false) &&
                    !ddgRes.optString("content").contains("anomaly", ignoreCase = true) &&
                    !ddgRes.optString("content").contains("captcha", ignoreCase = true) &&
                    ddgRes.optString("content").length > 80
                if (ddgOk) {
                    ToolExecutionOutcome.Continue(ddgRes, statusMessage = trEn("Arka planda araştırılıyor", "Searching the web"))
                } else {
                    val isTr = com.odkan.android.agent.settings.AgentPreferences.appLanguageFlow.value == "tr"
                    val rssLocale = if (isTr) "hl=tr&gl=TR&ceid=TR:tr" else "hl=en-US&gl=US&ceid=US:en"
                    val rssUrl = "https://news.google.com/rss/search?q=$encoded&$rssLocale"
                    val rssRes = performHttpFetch(rssUrl, "GET", "", "")
                    if (rssRes.optBoolean("success", false) && rssRes.optString("content").isNotBlank()) {
                        ToolExecutionOutcome.Continue(rssRes, statusMessage = trEn("Arka planda araştırılıyor", "Searching the web"))
                    } else {
                        ToolExecutionOutcome.Continue(
                            JSONObject().apply {
                                put("success", false)
                                put("needs_browser", true)
                                put("error", "Background search did not return readable snippets; open Chrome with send_intent if needed.")
                            }
                        )
                    }
                }
            }
        }
    }

    private fun performHttpFetch(
        targetUrl: String,
        method: String,
        body: String,
        headersRaw: String
    ): JSONObject {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                setRequestProperty("Accept", "application/json, text/html, application/xml, text/plain")
                if (headersRaw.isNotEmpty()) {
                    val hdrs = JSONObject(headersRaw)
                    val keys = hdrs.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        setRequestProperty(k, hdrs.optString(k))
                    }
                }
                if (method == "POST" && body.isNotEmpty()) {
                    doOutput = true
                    OutputStreamWriter(outputStream, Charsets.UTF_8).use { it.write(body) }
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawText = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
            val contentType = conn.contentType.orEmpty().lowercase(Locale.ROOT)
            val cleaned = if (contentType.contains("html") || contentType.contains("xml") || rawText.trimStart().startsWith("<")) {
                cleanMarkupToText(rawText)
            } else {
                rawText.trim()
            }

            JSONObject().apply {
                put("success", code in 200..299)
                put("status_code", code)
                put("url", conn.url.toString())
                put("content", cleaned.take(3500))
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("success", false)
                put("error", e.localizedMessage ?: e.javaClass.simpleName)
            }
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun cleanMarkupToText(markup: String): String {
        val noScripts = markup
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
        return noScripts
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
