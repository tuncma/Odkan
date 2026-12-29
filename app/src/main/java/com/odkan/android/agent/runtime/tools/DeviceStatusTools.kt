package com.odkan.android.agent.runtime.tools

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import com.odkan.android.agent.settings.AgentPreferences
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object GetDeviceContextTool : AgentTool {
    override val name = "get_device_context"
    override val description = "Returns current local date, time, day of week, device manufacturer/model/Android version, battery, network, and lock state."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val now = Date()
        val dateTimeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)
        val isTr = AgentPreferences.appLanguageFlow.value == "tr"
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

object GetBatteryHealthTool : AgentTool {
    override val name = "get_battery_health"
    override val description = "Returns detailed battery status, charging source (AC/USB/wireless), temperature in Celsius, voltage, and health."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val intent = ctx.appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) {
            return ToolExecutionOutcome.Continue(JSONObject().apply { put("success", false); put("error", "Battery info unavailable") })
        }
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = (level * 100) / scale
        val statusInt = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pluggedInt = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val healthInt = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)

        val status = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
            else -> "unknown"
        }
        val chargeSource = when (pluggedInt) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac_adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> "unplugged"
        }
        val health = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            else -> "unknown"
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("percent", pct)
                put("status", status)
                put("charge_source", chargeSource)
                put("temperature_celsius", tempTenths / 10.0)
                put("voltage_mv", voltageMv)
                put("health", health)
            }
        )
    }
}
