package com.odkan.android.agent.runtime.tools

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import com.odkan.android.agent.runtime.display.MediaProjectionCapturer
import com.odkan.android.agent.runtime.display.encodeBitmapToJpegBase64
import com.odkan.android.agent.runtime.privileged.InstalledAppsProvider
import com.odkan.android.agent.settings.AgentExecutionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

object ListInstalledAppsTool : AgentTool {
    override val name = "list_installed_apps"
    override val description = "Lists installed apps with names and packages. Omit filter to list all launchable user apps in ONE call, or pass comma-separated keywords (e.g. 'auto, car') to also find non-launcher system/settings apps (such as Android Auto)."
    override val parametersSchema = schema(
        properties = mapOf(
            "filter" to prop("STRING", "Optional comma-separated keywords to filter both launchable and system/settings apps.")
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
                if (!app.launchable) put("launchable", false)
                app.settingsAction?.let { put("settings_action", it) }
            })
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("total_matched", apps.size)
                put("apps", array)
            },
            statusMessage = trEn("Yüklü uygulamalar taranıyor (${apps.size} adet)", "Scanning installed apps (${apps.size})")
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
            statusMessage = trEn("Ekran okunuyor (${pkg.ifEmpty { "sistem" }})", "Reading screen (${pkg.ifEmpty { "system" }})")
        )
    }
}

object CaptureScreenTool : AgentTool {
    override val name = "capture_screen"
    override val description = "Captures a compressed visual screenshot of the screen. Use ONLY when screen_dom lacks visual details (such as full-screen image ads, unnamed icon buttons, or map traffic colors)."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val b64 = ctx.accessibilityService.captureScreenshotBase64(ctx.targetDisplayId)
            ?: captureViaShizuku(ctx)
            ?: MediaProjectionCapturer.captureScreenBase64(ctx.appContext)
        val dm = ctx.appContext.resources.displayMetrics
        return if (b64 != null) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("captured", true)
                    put("real_screen_size", "${dm.widthPixels}x${dm.heightPixels}")
                },
                isEphemeralScreenData = true,
                statusMessage = trEn("Ekran görüntüsü analiz ediliyor", "Analyzing screenshot"),
                imageBase64 = b64
            )
        } else {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("captured", false)
                    put("reason", "Screenshot capture failed or permission was denied.")
                },
                statusMessage = trEn("Ekran görüntüsü alınamadı", "Failed to capture screenshot")
            )
        }
    }

    private suspend fun captureViaShizuku(ctx: ToolExecutionContext): String? {
        val em = ctx.executionManager ?: return null
        if (!em.isPrivilegedAvailable()) return null
        return withContext(Dispatchers.IO) {
            val cacheDir = ctx.appContext.externalCacheDir ?: ctx.appContext.cacheDir
            val tmpFile = File(cacheDir, "odkan_cap_${System.currentTimeMillis()}.png")
            try {
                val cmd = if (ctx.targetDisplayId > 0) {
                    "screencap -d ${ctx.targetDisplayId} -p \"${tmpFile.absolutePath}\""
                } else {
                    "screencap -p \"${tmpFile.absolutePath}\""
                }
                val res = em.runPrivileged(cmd)
                if (!res.isSuccess || !tmpFile.exists() || tmpFile.length() == 0L) return@withContext null
                val bitmap = BitmapFactory.decodeFile(tmpFile.absolutePath) ?: return@withContext null
                try {
                    encodeBitmapToJpegBase64(bitmap)
                } finally {
                    bitmap.recycle()
                }
            } catch (_: Exception) {
                null
            } finally {
                try { tmpFile.delete() } catch (_: Exception) {}
            }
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
            val pm = ctx.appContext.packageManager
            val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: Intent("com.android.settings.action.SETTINGS").setPackage(pkg).takeIf {
                pm.resolveActivity(it, 0) != null
            }?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                ctx.appContext.startActivity(launchIntent)
                true
            } else {
                false
            }
        } else {
            ctx.virtualDisplayManager.launchAppOnVirtualDisplay(pkg)
        }

        if (launched) {
            ctx.onAppLaunched(pkg)
            delay(500)
        }

        val payload = JSONObject().apply {
            put("launched", launched)
            put("package_name", pkg)
            if (!launched) {
                put("error", "No launchable activity found for package '$pkg'. Call list_installed_apps to verify.")
            } else if (ctx.captureDom) {
                put("screen_dom", captureSettledScreenDom(ctx, initialDelayMs = 400L))
            }
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = payload,
            isEphemeralScreenData = launched,
            statusMessage = if (launched) trEn("Uygulama açılıyor: $pkg", "Opening app: $pkg") else trEn("Uygulama bulunamadı: $pkg", "App not found: $pkg"),
            voiceMessage = if (launched) trEn("Uygulama açılıyor", "Opening app") else trEn("Uygulama bulunamadı", "App not found")
        )
    }
}

object OpenSystemSettingsTool : AgentTool {
    override val name = "open_system_settings"
    override val description = "Opens a specific Android system settings screen and returns screen_dom."
    override val parametersSchema = schema(
        properties = mapOf(
            "panel" to prop(
                "STRING",
                "One of: wifi, bluetooth, location, device_info, display, sound, battery, apps, storage, security, privacy, date_time, language, accessibility, airplane_mode, network, all"
            )
        ),
        required = listOf("panel")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val panel = args.optString("panel", "all").trim().lowercase(Locale.ROOT)
        val action = when (panel) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "device_info", "about" -> Settings.ACTION_DEVICE_INFO_SETTINGS
            "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "audio", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "privacy" -> Settings.ACTION_PRIVACY_SETTINGS
            "date_time", "date", "time" -> Settings.ACTION_DATE_SETTINGS
            "language", "locale" -> Settings.ACTION_LOCALE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "airplane_mode", "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "network", "wireless" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        try {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ctx.appContext.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ctx.appContext.startActivity(fallback)
        }
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("opened", true)
                put("panel", panel)
                put("screen_dom", captureSettledScreenDom(ctx, initialDelayMs = 550L))
            },
            isEphemeralScreenData = true,
            statusMessage = trEn("Sistem ayarları açılıyor ($panel)", "Opening system settings ($panel)"),
            voiceMessage = trEn("Ayarlar açılıyor", "Opening settings")
        )
    }
}
