package com.odkan.android.agent.runtime.privileged

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val launchable: Boolean = true,
    val settingsAction: String? = null
)

object InstalledAppsProvider {

    private const val ACTION_SETTINGS = "com.android.settings.action.SETTINGS"

    /**
     * Cihazda başlatılabilir (Launcher) uygulamaları, filtre verildiğinde ise
     * başlatıcı ikonu olmayan sistem/ayar uygulamalarını (örn. Android Auto) da döner.
     */
    fun getLaunchableApps(context: Context, filterQuery: String? = null): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val terms = filterQuery
            ?.split(",")
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        fun matches(name: String, pkg: String): Boolean {
            if (terms.isEmpty()) return true
            val lowName = name.lowercase()
            val lowPkg = pkg.lowercase()
            return terms.any { term -> lowName.contains(term) || lowPkg.contains(term) }
        }

        val launchables = pm.queryIntentActivities(mainIntent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty() || pkg == context.packageName) return@mapNotNull null
                InstalledAppInfo(appName = label, packageName = pkg, launchable = true)
            }
            .distinctBy { it.packageName }
            .filter { matches(it.appName, it.packageName) }

        if (terms.isEmpty()) {
            return launchables.sortedBy { it.appName.lowercase() }
        }

        val seenPackages = launchables.map { it.packageName }.toMutableSet()
        seenPackages.add(context.packageName)
        val extraMatches = mutableListOf<InstalledAppInfo>()

        // Başlatıcı ikonu olmayıp Ayarlar ekranı sunan uygulamalar (ör. Android Auto)
        val settingsIntent = Intent(ACTION_SETTINGS)
        pm.queryIntentActivities(settingsIntent, PackageManager.MATCH_DEFAULT_ONLY).forEach { info ->
            val pkg = info.activityInfo?.packageName ?: return@forEach
            if (!seenPackages.add(pkg)) return@forEach
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
            if (matches(label, pkg)) {
                extraMatches.add(
                    InstalledAppInfo(
                        appName = label,
                        packageName = pkg,
                        launchable = false,
                        settingsAction = ACTION_SETTINGS
                    )
                )
            }
        }

        // Diğer yüklü paket/sistem uygulamaları (yalnızca filtre eşleşenler)
        pm.getInstalledApplications(0).forEach { appInfo ->
            val pkg = appInfo.packageName
            if (!seenPackages.add(pkg)) return@forEach
            val label = appInfo.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
            if (matches(label, pkg)) {
                val hasSettings = pm.resolveActivity(
                    Intent(ACTION_SETTINGS).setPackage(pkg),
                    PackageManager.MATCH_DEFAULT_ONLY
                ) != null
                extraMatches.add(
                    InstalledAppInfo(
                        appName = label,
                        packageName = pkg,
                        launchable = false,
                        settingsAction = if (hasSettings) ACTION_SETTINGS else null
                    )
                )
            }
        }

        val prioritizedExtra = extraMatches
            .sortedWith(
                compareByDescending<InstalledAppInfo> { it.settingsAction != null }
                    .thenBy { it.appName.lowercase() }
            )
            .take(30)

        return (launchables + prioritizedExtra).sortedBy { it.appName.lowercase() }
    }
}
