package com.odkan.android.agent.runtime.tools

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale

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
        val ok = ctx.inputEngine.executeClickNodeOrTap(id)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("clicked", ok)
                put("element_id", id)
                if (ctx.captureDom) put("screen_dom", captureSettledScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Öğe tıklandı (#$id)", "Clicked element (#$id)")
        )
    }
}

object LongPressTool : AgentTool {
    override val name = "long_press"
    override val description = "Long-presses either a UI element by element_id OR screen coordinates (x, y) and returns updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "element_id" to prop("INTEGER", "Optional integer id of the element to long-press."),
            "x" to prop("INTEGER", "Optional X pixel coordinate when element_id is omitted."),
            "y" to prop("INTEGER", "Optional Y pixel coordinate when element_id is omitted."),
            "duration_ms" to prop("INTEGER", "Hold duration in ms for coordinate long press (default 650).")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val ok = when {
            args.has("element_id") -> ctx.inputEngine.executeLongPressNode(args.getInt("element_id"))
            args.has("x") && args.has("y") -> ctx.inputEngine.executeLongPressCoords(
                args.getInt("x").toFloat(),
                args.getInt("y").toFloat(),
                args.optLong("duration_ms", 650L)
            )
            else -> false
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("long_pressed", ok)
                put("screen_dom", captureSettledScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Uzun basıldı", "Long-pressed")
        )
    }
}

object TapCoordsTool : AgentTool {
    override val name = "tap_coords"
    override val description = "Taps a specific (x, y) pixel coordinate on screen and returns the updated screen_dom."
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
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("tapped", ok)
                put("x", x.toInt())
                put("y", y.toInt())
                put("screen_dom", captureSettledScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Koordinata dokunuldu (${x.toInt()}, ${y.toInt()})", "Tapped (${x.toInt()}, ${y.toInt()})")
        )
    }
}

object SwipeCoordsTool : AgentTool {
    override val name = "swipe_coords"
    override val description = "Swipes or drags a finger from (start_x, start_y) to (end_x, end_y) in pixels."
    override val parametersSchema = schema(
        properties = mapOf(
            "start_x" to prop("INTEGER", "Start X pixel."),
            "start_y" to prop("INTEGER", "Start Y pixel."),
            "end_x" to prop("INTEGER", "End X pixel."),
            "end_y" to prop("INTEGER", "End Y pixel."),
            "duration_ms" to prop("INTEGER", "Swipe duration in ms (default 350; use 600-1000 for slow drag).")
        ),
        required = listOf("start_x", "start_y", "end_x", "end_y")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val ok = ctx.inputEngine.executeSwipe(
            args.getInt("start_x").toFloat(),
            args.getInt("start_y").toFloat(),
            args.getInt("end_x").toFloat(),
            args.getInt("end_y").toFloat(),
            args.optLong("duration_ms", 350L)
        )
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("swiped", ok)
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Ekran sürüklendi", "Swiped screen")
        )
    }
}

object DrawPathTool : AgentTool {
    override val name = "draw_path"
    override val description = "Draws a continuous freehand finger path across multiple 'x,y' points (useful for circling objects, signatures, drawing canvases, or unlock patterns)."
    override val parametersSchema = schema(
        properties = mapOf(
            "points" to JSONObject().apply {
                put("type", "ARRAY")
                put("description", "Ordered list of points formatted as 'x,y' pixel coordinates (minimum 2 points).")
                put("items", prop("STRING", "Coordinate pair 'x,y', e.g. '400,600'."))
            },
            "duration_ms" to prop("INTEGER", "Total gesture duration in ms (default 750).")
        ),
        required = listOf("points")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val arr = args.optJSONArray("points")
        val parsed = mutableListOf<Pair<Float, Float>>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val raw = arr.optString(i, "").trim()
                val parts = raw.split(",")
                if (parts.size == 2) {
                    val px = parts[0].trim().toFloatOrNull()
                    val py = parts[1].trim().toFloatOrNull()
                    if (px != null && py != null) parsed.add(px to py)
                }
            }
        }
        val ok = ctx.inputEngine.executePath(parsed, args.optLong("duration_ms", 750L))
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("drawn", ok)
                put("point_count", parsed.size)
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Çizim hareketi tamamlandı", "Drawing path completed")
        )
    }
}

object PinchZoomTool : AgentTool {
    override val name = "pinch_zoom"
    override val description = "Performs a two-finger pinch zoom ('in' or 'out') centered on screen or given coordinates."
    override val parametersSchema = schema(
        properties = mapOf(
            "action" to prop("STRING", "Either 'in' (zoom in) or 'out' (zoom out)."),
            "center_x" to prop("INTEGER", "Optional center X pixel (defaults to screen center)."),
            "center_y" to prop("INTEGER", "Optional center Y pixel (defaults to screen center).")
        ),
        required = listOf("action")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val dm = ctx.appContext.resources.displayMetrics
        val cx = if (args.has("center_x")) args.getInt("center_x").toFloat() else dm.widthPixels * 0.5f
        val cy = if (args.has("center_y")) args.getInt("center_y").toFloat() else dm.heightPixels * 0.5f
        val zoomIn = args.optString("action", "in").lowercase(Locale.ROOT) != "out"
        val ok = ctx.inputEngine.executePinchZoom(cx, cy, zoomIn)
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("zoomed", ok)
                put("action", if (zoomIn) "in" else "out")
                if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = if (zoomIn) trEn("Yakınlaştırıldı", "Zoomed in") else trEn("Uzaklaştırıldı", "Zoomed out")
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
        if (!ctx.accessibilityService.isElementEditable(ctx.targetDisplayId, id)) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("typed", false)
                    put("element_id", id)
                    put("error", "Element #$id is not an [edit] text field. Only call type_text on [edit] elements; call click_node($id) first if it is an icon/button.")
                    if (ctx.captureDom) put("screen_dom", captureCompactScreenDom(ctx))
                },
                isEphemeralScreenData = true,
                statusMessage = trEn("Alan yazılamaz (#$id)", "Field is not editable (#$id)")
            )
        }
        val preHash = if (ctx.captureDom) ctx.accessibilityService.extractScreenState(ctx.targetDisplayId).uiHash else null
        ctx.inputEngine.executeClickNode(id)
        delay(150)
        val ok = ctx.inputEngine.executeInjectText(id, text)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("typed", ok)
                put("element_id", id)
                if (ctx.captureDom) {
                    put("screen_dom", captureSettledScreenDom(ctx, initialDelayMs = 700L, maxExtraWaitMs = 2600L, previousUiHash = preHash))
                }
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Yazılıyor: ${text.take(30)}", "Typing: ${text.take(30)}"),
            voiceMessage = trEn("Aranıyor", "Searching")
        )
    }
}

object ScrollScreenTool : AgentTool {
    override val name = "scroll_screen"
    override val description = "Scrolls the current screen (down, up, left, or right) and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "direction" to prop("STRING", "One of: 'down', 'up', 'left', or 'right'.")
        ),
        required = listOf("direction")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val dir = args.optString("direction", "down").lowercase(Locale.ROOT)
        val metrics = ctx.appContext.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val cy = metrics.heightPixels * 0.5f
        val topY = metrics.heightPixels * 0.28f
        val bottomY = metrics.heightPixels * 0.75f
        val leftX = metrics.widthPixels * 0.18f
        val rightX = metrics.widthPixels * 0.82f
        val ok = when (dir) {
            "up" -> ctx.inputEngine.executeSwipe(cx, topY, cx, bottomY)
            "left" -> ctx.inputEngine.executeSwipe(leftX, cy, rightX, cy)
            "right" -> ctx.inputEngine.executeSwipe(rightX, cy, leftX, cy)
            else -> ctx.inputEngine.executeSwipe(cx, bottomY, cx, topY)
        }
        delay(450)
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("scrolled", ok)
                put("direction", dir)
                put("screen_dom", captureCompactScreenDom(ctx))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Ekran kaydırılıyor ($dir)", "Scrolling screen ($dir)")
        )
    }
}

object PressKeyTool : AgentTool {
    override val name = "press_key"
    override val description = "Performs a system navigation or key action (BACK, HOME, ENTER, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, POWER_DIALOG) and returns the updated screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "key" to prop("STRING", "One of: BACK, HOME, ENTER, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, POWER_DIALOG")
        ),
        required = listOf("key")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val key = args.getString("key").uppercase(Locale.ROOT)
        val ok = when (key) {
            "BACK" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "HOME" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "RECENTS" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "NOTIFICATIONS" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "QUICK_SETTINGS" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            "POWER", "POWER_DIALOG" -> ctx.accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            "ENTER" -> {
                ctx.inputEngine.executeKeyPress(KeyEvent.KEYCODE_ENTER)
                true
            }
            else -> false
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("pressed", ok)
                put("key", key)
                if (ctx.captureDom) put("screen_dom", captureSettledScreenDom(ctx, initialDelayMs = 400L))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Tuş gönderildi ($key)", "Pressed key ($key)")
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
            statusMessage = trEn("Yükleme bekleniyor…", "Waiting for content…")
        )
    }
}
