package com.odkan.android.agent.runtime.tools

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.odkan.android.agent.runtime.event.UniversalNotificationListenerService
import com.odkan.android.agent.runtime.memory.UserMemoryEntity
import com.odkan.android.agent.runtime.privileged.InstalledAppsProvider
import com.odkan.android.agent.settings.AgentExecutionMode
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun schema(
    properties: Map<String, JSONObject> = emptyMap(),
    required: List<String> = emptyList()
): JSONObject = JSONObject().apply {
    put("type", "OBJECT")
    put("properties", JSONObject().apply {
        properties.forEach { (k, v) -> put(k, v) }
    })
    if (required.isNotEmpty()) {
        put("required", JSONArray(required))
    }
}

internal fun prop(type: String, description: String): JSONObject = JSONObject().apply {
    put("type", type)
    put("description", description)
}

internal fun captureCompactScreenDom(ctx: ToolExecutionContext): JSONObject {
    val state = ctx.accessibilityService.extractScreenState(ctx.targetDisplayId)
    val sb = StringBuilder()
    state.elements.take(65).forEach { el ->
        val flags = buildList {
            if (el.clickable) add("clk")
            if (el.editable) add("edit")
            if (el.scrollable) add("scr")
        }.joinToString(",")
        val cx = (el.bounds[0] + el.bounds[2]) / 2
        val cy = (el.bounds[1] + el.bounds[3]) / 2
        sb.append("#").append(el.id)
        if (flags.isNotEmpty()) sb.append(" [").append(flags).append("]")
        sb.append(" @").append(cx).append(",").append(cy)
        if (!el.text.isNullOrBlank()) sb.append(" \"").append(el.text.replace("\n", " ")).append("\"")
        if (!el.desc.isNullOrBlank() && el.desc != el.text) sb.append(" (").append(el.desc.replace("\n", " ")).append(")")
        if (!el.viewId.isNullOrBlank()) sb.append(" <").append(el.viewId.substringAfterLast('/')).append(">")
        sb.append('\n')
    }
    return JSONObject().apply {
        put("pkg", state.rootPackage)
        put("count", state.elements.size)
        if (state.isCanvasOrEmpty) put("empty", true)
        put("dom", sb.toString().trimEnd())
    }
}

object ListInstalledAppsTool : AgentTool {
    override val name = "list_installed_apps"
    override val description = "Lists launchable apps installed on the device with their display names and exact Android package names."
    override val parametersSchema = schema(
        properties = mapOf(
            "filter" to prop("STRING", "Optional case-insensitive substring to filter app name or package name.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val filter = args.optString("filter").takeIf { it.isNotBlank() }
        val apps = InstalledAppsProvider.getLaunchableApps(ctx.appContext, filter)
        val array = JSONArray()
        apps.take(120).forEach { app ->
            array.put(JSONObject().apply {
                put("name", app.appName)
                put("package", app.packageName)
            })
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("total_matched", apps.size)
                put("apps", array)
            },
            statusMessage = "Yüklü uygulamalar taranıyor (${apps.size} adet)"
        )
    }
}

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
            statusMessage = "Hafıza sorgulandı"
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
            statusMessage = "Hafızaya kaydedildi"
        )
    }
}

object GetDeviceContextTool : AgentTool {
    override val name = "get_device_context"
    override val description = "Returns current local date, time, day of week, device manufacturer/model/Android version, battery, network, and lock state."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val now = Date()
        val dateTimeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)
        val isTr = com.odkan.android.agent.settings.AgentPreferences.appLanguageFlow.value == "tr"
        val dayOfWeek = SimpleDateFormat("EEEE", if (isTr) Locale("tr") else Locale.US).format(now)

        val bm = ctx.appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1

        val cm = ctx.appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val hasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val km = ctx.appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val am = ctx.appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = when (am?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("datetime", dateTimeStr)
                put("day_of_week", dayOfWeek)
                put("manufacturer", Build.MANUFACTURER)
                put("model", Build.MODEL)
                put("android_version", Build.VERSION.RELEASE)
                put("sdk_int", Build.VERSION.SDK_INT)
                put("battery_percent", battery)
                put("wifi_connected", hasWifi)
                put("cellular_connected", hasCellular)
                put("is_locked", km?.isKeyguardLocked == true)
                put("ringer_mode", ringerMode)
            }
        )
    }
}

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
            statusMessage = "Bildirimler okunuyor"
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

object ReadScreenDomTool : AgentTool {
    override val name = "read_screen_dom"
    override val description = "Captures the lightweight accessibility UI tree of the currently visible screen (elements, ids, texts, bounds)."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val dom = captureCompactScreenDom(ctx)
        val pkg = dom.optString("pkg")
        return ToolExecutionOutcome.Continue(
            responsePayload = dom,
            isEphemeralScreenData = true,
            statusMessage = "Ekran okunuyor (${pkg.ifEmpty { "sistem" }})"
        )
    }
}

object CaptureScreenTool : AgentTool {
    override val name = "capture_screen"
    override val description = "Captures a compressed visual screenshot of the screen. Use ONLY when screen_dom lacks visual details (such as full-screen image ads, unnamed icon buttons, or map traffic colors)."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val b64 = ctx.accessibilityService.captureScreenshotBase64(ctx.targetDisplayId)
        val dm = ctx.appContext.resources.displayMetrics
        return if (b64 != null) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("captured", true)
                    put("real_screen_size", "${dm.widthPixels}x${dm.heightPixels}")
                },
                isEphemeralScreenData = true,
                statusMessage = "Ekran görüntüsü analiz ediliyor",
                imageBase64 = b64
            )
        } else {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("captured", false)
                    put("reason", "Screenshot capture requires Android 11+ (API 30+). Use screen_dom and press_key('BACK') or corner tap.")
                },
                statusMessage = "Bu Android sürümünde görsel yakalama desteklenmiyor"
            )
        }
    }
}

object LaunchAppTool : AgentTool {
    override val name = "launch_app"
    override val description = "Launches an installed application by its exact Android package name and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "package_name" to prop("STRING", "Exact Android package name to launch.")
        ),
        required = listOf("package_name")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val pkg = args.getString("package_name").trim()
        val launched = if (ctx.executionMode == AgentExecutionMode.PRIMARY_DISPLAY) {
            val intent = ctx.appContext.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent != null) {
                ctx.appContext.startActivity(intent)
                true
            } else {
                false
            }
        } else {
            ctx.virtualDisplayManager.launchAppOnVirtualDisplay(pkg)
            true
        }

        if (launched) {
            ctx.onAppLaunched(pkg)
            delay(950)
        }

        val payload = JSONObject().apply {
            put("launched", launched)
            put("package_name", pkg)
            if (!launched) {
                put("error", "No launchable activity found for package '$pkg'. Call list_installed_apps to verify.")
            } else if (ctx.captureDom) {
                put("screen_dom", captureCompactScreenDom(ctx))
            }
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = payload,
            isEphemeralScreenData = launched,
            statusMessage = if (launched) "Uygulama açılıyor: $pkg" else "Uygulama bulunamadı: $pkg",
            voiceMessage = if (launched) "Uygulama açılıyor" else "Uygulama bulunamadı"
        )
    }
}

object OpenSystemSettingsTool : AgentTool {
    override val name = "open_system_settings"
    override val description = "Opens an Android system settings screen (wifi, bluetooth, location, or main settings) and returns screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "panel" to prop("STRING", "One of: wifi, bluetooth, location, all")
        ),
        required = listOf("panel")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val panel = args.optString("panel", "all").lowercase(Locale.ROOT)
        val action = when (panel) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        ctx.appContext.startActivity(intent)
        delay(700)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("opened", true)
                put("panel", panel)
                put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Sistem ayarları açılıyor ($panel)",
            voiceMessage = "Ayarlar açılıyor"
        )
    }
}

object ClickNodeTool : AgentTool {
    override val name = "click_node"
    override val description = "Clicks a UI element by its integer id and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "element_id" to prop("INTEGER", "Integer id of the target element.")
        ),
        required = listOf("element_id")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val id = args.getInt("element_id")
        val ok = ctx.inputEngine.executeClickNode(id)
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("clicked", ok)
                put("element_id", id)
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Öğe #$id tıklandı"
        )
    }
}

object TapCoordsTool : AgentTool {
    override val name = "tap_coords"
    override val description = "Taps specific screen pixel coordinates (x, y) and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "x" to prop("INTEGER", "X coordinate in pixels."),
            "y" to prop("INTEGER", "Y coordinate in pixels.")
        ),
        required = listOf("x", "y")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val x = args.getInt("x").toFloat()
        val y = args.getInt("y").toFloat()
        val ok = ctx.inputEngine.executeVerifiedTap(x, y)
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("tapped", ok)
                put("x", x.toInt())
                put("y", y.toInt())
                put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Koordinata dokunuldu (${x.toInt()}, ${y.toInt()})"
        )
    }
}

object TypeTextTool : AgentTool {
    override val name = "type_text"
    override val description = "Focuses an editable UI element by id, injects the text, and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "element_id" to prop("INTEGER", "Integer id of the editable input field."),
            "text" to prop("STRING", "Text to enter into the field.")
        ),
        required = listOf("element_id", "text")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val id = args.getInt("element_id")
        val text = args.getString("text")
        ctx.inputEngine.executeClickNode(id)
        delay(150)
        val ok = ctx.inputEngine.executeInjectText(id, text)
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("typed", ok)
                put("element_id", id)
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Yazılıyor: ${text.take(30)}",
            voiceMessage = "Aranıyor"
        )
    }
}

object ScrollScreenTool : AgentTool {
    override val name = "scroll_screen"
    override val description = "Scrolls the current screen down or up and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "direction" to prop("STRING", "Either 'down' or 'up'.")
        ),
        required = listOf("direction")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val dir = args.optString("direction", "down").lowercase(Locale.ROOT)
        val metrics = ctx.appContext.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val topY = metrics.heightPixels * 0.28f
        val bottomY = metrics.heightPixels * 0.75f
        val ok = if (dir == "up") {
            ctx.inputEngine.executeSwipe(cx, topY, cx, bottomY)
        } else {
            ctx.inputEngine.executeSwipe(cx, bottomY, cx, topY)
        }
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("scrolled", ok)
                put("direction", dir)
                put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Ekran kaydırılıyor ($dir)"
        )
    }
}

object PressKeyTool : AgentTool {
    override val name = "press_key"
    override val description = "Performs a system navigation or keyboard key action (BACK, HOME, ENTER) and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "key" to prop("STRING", "One of: BACK, HOME, ENTER")
        ),
        required = listOf("key")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val key = args.getString("key").uppercase(Locale.ROOT)
        val ok = when (key) {
            "BACK" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "HOME" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "ENTER" -> {
                ctx.inputEngine.executeKeyPress(KeyEvent.KEYCODE_ENTER)
                true
            }
            else -> false
        }
        delay(400)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("pressed", ok)
                put("key", key)
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Tuş gönderildi ($key)"
        )
    }
}

object WaitTool : AgentTool {
    override val name = "wait_ms"
    override val description = "Pauses briefly to let UI animations or network content finish loading and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "milliseconds" to prop("INTEGER", "Duration to wait in milliseconds (200 to 5000).")
        ),
        required = listOf("milliseconds")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val ms = args.optInt("milliseconds", 1000).coerceIn(200, 5000)
        delay(ms.toLong())
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("waited_ms", ms)
                put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = "Yükleme bekleniyor…"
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
    override val description = "Completes the session and delivers a concise plain-text result to the user (no Markdown or emojis). Optionally saves a learned experience note."
    override val parametersSchema = schema(
        properties = mapOf(
            "summary" to prop("STRING", "1-2 short plain-text sentences summarizing the outcome (no markdown **, no bullet lists, no emojis, unless user explicitly asked for a detailed list)."),
            "learned_key" to prop("STRING", "Optional snake_case key if a durable user preference or non-obvious app obstacle solution was learned in this session."),
            "learned_note" to prop("STRING", "Optional 1-sentence lesson to save into the memory pool for future sessions.")
        ),
        required = listOf("summary")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val summary = args.getString("summary")
        val learnedNote = args.optString("learned_note", "").trim()
        if (learnedNote.isNotEmpty()) {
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
        return ToolExecutionOutcome.Finish(summary = summary)
    }
}

object SearchContactsTool : AgentTool {
    override val name = "search_contacts"
    override val description = "Searches device contacts by name or phone number in the background without opening any app (works while locked)."
    override val parametersSchema = schema(
        properties = mapOf("query" to prop("STRING", "Name or partial phone number to search for.")),
        required = listOf("query")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        if (ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("error", "READ_CONTACTS permission not granted.") })
        }
        val q = args.optString("query").trim()
        val seen = HashSet<String>()
        val arr = JSONArray()
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
        val selectionArgs = arrayOf("%$q%", "%$q%")
        ctx.appContext.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            selection,
            selectionArgs,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && arr.length() < 15) {
                val n = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                val p = if (numIdx >= 0) cursor.getString(numIdx) ?: "" else ""
                if (seen.add("$n|$p")) {
                    arr.put(JSONObject().apply {
                        put("name", n)
                        put("phone", p)
                    })
                }
            }
        }
        if (arr.length() < 15) {
            ctx.appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME, ContactsContract.CommonDataKinds.Email.ADDRESS),
                "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Email.ADDRESS} LIKE ?",
                arrayOf("%$q%", "%$q%"),
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME)
                val emailIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (cursor.moveToNext() && arr.length() < 15) {
                    val n = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                    val e = if (emailIdx >= 0) cursor.getString(emailIdx) ?: "" else ""
                    if (seen.add("$n|$e")) {
                        arr.put(JSONObject().apply {
                            put("name", n)
                            put("email", e)
                        })
                    }
                }
            }
        }
        return ToolExecutionOutcome.Continue(JSONObject().apply {
            put("count", arr.length())
            put("contacts", arr)
        })
    }
}

object ReadCalendarEventsTool : AgentTool {
    override val name = "read_calendar_events"
    override val description = "Reads upcoming calendar events for the next N days without opening any app (works while locked)."
    override val parametersSchema = schema(
        properties = mapOf("days" to prop("INTEGER", "Number of days ahead to read (default 7, max 30)."))
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        if (ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("error", "READ_CALENDAR permission not granted.") })
        }
        val days = args.optInt("days", 7).coerceIn(1, 30)
        val startMs = System.currentTimeMillis()
        val endMs = startMs + days * 24L * 60L * 60L * 1000L
        val arr = JSONArray()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMs.toString())
            .appendPath(endMs.toString())
            .build()
        ctx.appContext.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.EVENT_LOCATION
            ),
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { c ->
            val tIdx = c.getColumnIndex(CalendarContract.Instances.TITLE)
            val bIdx = c.getColumnIndex(CalendarContract.Instances.BEGIN)
            val eIdx = c.getColumnIndex(CalendarContract.Instances.END)
            val lIdx = c.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
            while (c.moveToNext() && arr.length() < 25) {
                arr.put(JSONObject().apply {
                    put("title", c.getString(tIdx) ?: "")
                    put("start", fmt.format(Date(c.getLong(bIdx))))
                    put("end", fmt.format(Date(c.getLong(eIdx))))
                    put("location", c.getString(lIdx) ?: "")
                })
            }
        }
        return ToolExecutionOutcome.Continue(JSONObject().apply {
            put("count", arr.length())
            put("events", arr)
        })
    }
}

object AddCalendarEventTool : AgentTool {
    override val name = "add_calendar_event"
    override val description = "Creates a calendar event directly in the system calendar without opening UI (works while locked)."
    override val parametersSchema = schema(
        properties = mapOf(
            "title" to prop("STRING", "Event title."),
            "start_iso" to prop("STRING", "Start time in 'yyyy-MM-dd HH:mm' format (24-hour local time)."),
            "duration_minutes" to prop("INTEGER", "Duration in minutes (default 60)."),
            "description" to prop("STRING", "Optional event description.")
        ),
        required = listOf("title", "start_iso")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        if (ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("error", "WRITE_CALENDAR permission not granted.") })
        }
        val title = args.getString("title")
        val startIso = args.getString("start_iso")
        val durationMin = args.optInt("duration_minutes", 60).coerceIn(5, 1440)
        val desc = args.optString("description", "")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
        val startMs = try {
            sdf.parse(startIso)?.time
        } catch (_: Exception) {
            null
        } ?: return ToolExecutionOutcome.Continue(JSONObject().apply { put("error", "Invalid start_iso format. Use yyyy-MM-dd HH:mm.") })

        var calId = -1L
        ctx.appContext.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
            null,
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                calId = c.getLong(0)
                while (c.moveToNext()) {
                    if (c.getInt(1) == 1) {
                        calId = c.getLong(0)
                        break
                    }
                }
            }
        }
        if (calId < 0) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "No writable calendar found on device.") })
        }

        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, startMs + durationMin * 60_000L)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DESCRIPTION, desc)
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        val uri = ctx.appContext.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        return ToolExecutionOutcome.Continue(JSONObject().apply {
            put("success", uri != null)
            put("event_uri", uri?.toString() ?: "")
        })
    }
}

object SetAlarmTool : AgentTool {
    override val name = "set_alarm"
    override val description = "Sets an alarm directly via the system AlarmClock without navigating the Clock UI."
    override val parametersSchema = schema(
        properties = mapOf(
            "hour" to prop("INTEGER", "Hour in 24-hour format (0-23)."),
            "minute" to prop("INTEGER", "Minute (0-59)."),
            "message" to prop("STRING", "Optional alarm label.")
        ),
        required = listOf("hour", "minute")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val hour = args.getInt("hour").coerceIn(0, 23)
        val minute = args.getInt("minute").coerceIn(0, 59)
        val msg = args.optString("message", "")
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                if (msg.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, msg)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.appContext.startActivity(intent)
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", true); put("time", "%02d:%02d".format(hour, minute)) })
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", e.localizedMessage ?: "Failed") })
        }
    }
}

object SetTimerTool : AgentTool {
    override val name = "set_timer"
    override val description = "Starts a countdown timer directly via the system AlarmClock without navigating UI."
    override val parametersSchema = schema(
        properties = mapOf(
            "seconds" to prop("INTEGER", "Duration in seconds."),
            "message" to prop("STRING", "Optional timer label.")
        ),
        required = listOf("seconds")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val seconds = args.getInt("seconds").coerceAtLeast(1)
        val msg = args.optString("message", "")
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                if (msg.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, msg)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.appContext.startActivity(intent)
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", true); put("seconds", seconds) })
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", e.localizedMessage ?: "Failed") })
        }
    }
}

object ToggleFlashlightTool : AgentTool {
    override val name = "toggle_flashlight"
    override val description = "Turns the device camera flashlight ON or OFF immediately in the background (works while locked)."
    override val parametersSchema = schema(
        properties = mapOf("enabled" to prop("BOOLEAN", "true to turn on, false to turn off.")),
        required = listOf("enabled")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val enabled = args.getBoolean("enabled")
        return try {
            val cm = ctx.appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "No flashlight available") })
            cm.setTorchMode(camId, enabled)
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", true); put("enabled", enabled) })
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", e.localizedMessage ?: "Failed") })
        }
    }
}

object ControlVolumeMediaTool : AgentTool {
    override val name = "control_volume_media"
    override val description = "Controls or reads media playback (play_pause, next, previous) and device volume (get_status, mute, unmute, up, down, set_percent, set_ringer_mode) for any stream (media, ring, notification, alarm, system, call)."
    override val parametersSchema = schema(
        properties = mapOf(
            "action" to prop("STRING", "One of: get_status, play_pause, next, previous, mute, unmute, up, down, set_percent, set_ringer_mode."),
            "stream" to prop("STRING", "Volume stream: media (default), ring, notification, alarm, system, call."),
            "percent" to prop("INTEGER", "0-100 when action is set_percent."),
            "ringer_mode" to prop("STRING", "normal, vibrate, or silent when action is set_ringer_mode.")
        ),
        required = listOf("action")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val action = args.getString("action").lowercase()
        val streamName = args.optString("stream", "media").lowercase()
        val streamType = when (streamName) {
            "ring", "zil" -> AudioManager.STREAM_RING
            "notification", "notifications", "bildirim", "bildirimler" -> AudioManager.STREAM_NOTIFICATION
            "alarm" -> AudioManager.STREAM_ALARM
            "system", "sistem" -> AudioManager.STREAM_SYSTEM
            "call", "arama" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val am = ctx.appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            val now = SystemClock.uptimeMillis()
            when (action) {
                "get_status" -> {
                    fun pct(s: Int): Int {
                        val max = am.getStreamMaxVolume(s).coerceAtLeast(1)
                        return kotlin.math.round((am.getStreamVolume(s) * 100.0) / max).toInt()
                    }
                    val rm = when (am.ringerMode) {
                        AudioManager.RINGER_MODE_SILENT -> "silent"
                        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                        else -> "normal"
                    }
                    return ToolExecutionOutcome.Continue(JSONObject().apply {
                        put("media_percent", pct(AudioManager.STREAM_MUSIC))
                        put("ring_percent", pct(AudioManager.STREAM_RING))
                        put("notification_percent", pct(AudioManager.STREAM_NOTIFICATION))
                        put("alarm_percent", pct(AudioManager.STREAM_ALARM))
                        put("ringer_mode", rm)
                        put("music_active", am.isMusicActive)
                    })
                }
                "play_pause" -> {
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
                }
                "next" -> {
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 0))
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT, 0))
                }
                "previous" -> {
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0))
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0))
                }
                "mute" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_MUTE, 0)
                "unmute" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_UNMUTE, 0)
                "up" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "down" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "set_percent" -> {
                    val pct = args.optInt("percent", 50).coerceIn(0, 100)
                    val maxVol = am.getStreamMaxVolume(streamType)
                    val target = kotlin.math.round((maxVol * pct) / 100.0).toInt().coerceIn(0, maxVol)
                    am.setStreamVolume(streamType, target, AudioManager.FLAG_SHOW_UI)
                }
                "set_ringer_mode" -> {
                    val mode = when (args.optString("ringer_mode", "normal").lowercase()) {
                        "silent", "sessiz" -> AudioManager.RINGER_MODE_SILENT
                        "vibrate", "titreşim", "titresim" -> AudioManager.RINGER_MODE_VIBRATE
                        else -> AudioManager.RINGER_MODE_NORMAL
                    }
                    am.ringerMode = mode
                }
                else -> return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "Unknown action: $action") })
            }
            ToolExecutionOutcome.Continue(JSONObject().apply {
                put("success", true)
                put("action", action)
                put("stream", streamName)
            })
        } catch (e: SecurityException) {
            ToolExecutionOutcome.Continue(JSONObject().apply {
                put("success", false)
                put("error", "Do Not Disturb policy access required: ${e.localizedMessage}")
            })
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(JSONObject().apply {
                put("success", false)
                put("error", e.localizedMessage ?: "Volume action failed")
            })
        }
    }
}

object MakePhoneCallTool : AgentTool {
    override val name = "make_phone_call"
    override val description = "Starts a phone call directly to the given phone number, or opens the dialer pre-filled if CALL_PHONE permission is unavailable (use search_contacts first if you only have a name)."
    override val parametersSchema = schema(
        properties = mapOf("phone_number" to prop("STRING", "Phone number to dial.")),
        required = listOf("phone_number")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val num = args.optString("phone_number", "").trim()
        if (num.isBlank()) {
            return ToolExecutionOutcome.Continue(
                JSONObject().apply {
                    put("success", false)
                    put("error", "phone_number is required.")
                }
            )
        }
        val hasCallPerm = ContextCompat.checkSelfPermission(
            ctx.appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val telUri = Uri.fromParts("tel", num, null)
        return try {
            if (hasCallPerm) {
                val intent = Intent(Intent.ACTION_CALL, telUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.appContext.startActivity(intent)
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("phone_number", num)
                        put("method", "direct_call")
                    },
                    statusMessage = "Arama yapılıyor: $num",
                    voiceMessage = "Arama yapılıyor"
                )
            } else {
                val intent = Intent(Intent.ACTION_DIAL, telUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.appContext.startActivity(intent)
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("phone_number", num)
                        put("method", "dialer_intent")
                        put("note", "CALL_PHONE permission not granted; opened dialer pre-filled.")
                    },
                    statusMessage = "Arama ekranı açıldı: $num",
                    voiceMessage = "Arama uygulaması açıldı"
                )
            }
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", e.localizedMessage ?: "Call failed") })
        }
    }
}
