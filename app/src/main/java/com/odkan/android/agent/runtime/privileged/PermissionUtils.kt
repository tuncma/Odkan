package com.odkan.android.agent.runtime.privileged

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.odkan.android.agent.runtime.event.UniversalNotificationListenerService
import com.odkan.android.agent.runtime.input.AiAccessibilityService

object PermissionUtils {

    fun isAccessibilityPermissionGranted(context: Context): Boolean {
        if (AiAccessibilityService.instance != null) {
            return true
        }

        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        val expectedPackage = context.packageName

        return enabledServices.any { service ->
            service.resolveInfo?.serviceInfo?.packageName == expectedPackage &&
                service.resolveInfo?.serviceInfo?.name == AiAccessibilityService::class.java.name
        }
    }

    fun isOverlayPermissionGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun isNotificationAccessGranted(context: Context): Boolean {
        if (UniversalNotificationListenerService.isConnected) return true
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val cn = ComponentName(context, UniversalNotificationListenerService::class.java)
        return flat.split(":").any { item ->
            ComponentName.unflattenFromString(item) == cn || item.contains(context.packageName)
        }
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }
}
