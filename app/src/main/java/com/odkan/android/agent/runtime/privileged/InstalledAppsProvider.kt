package com.odkan.android.agent.runtime.privileged

import android.content.Context
import android.content.Intent

data class InstalledAppInfo(
    val appName: String,
    val packageName: String
)

object InstalledAppsProvider {

    /**
     * Cihazda başlatılabilir (Launcher) tüm uygulamaların adını ve paket adını döner.
     */
    fun getLaunchableApps(context: Context, filterQuery: String? = null): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        val query = filterQuery?.trim()?.lowercase().orEmpty()

        return resolveInfos
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty() || pkg == context.packageName) return@mapNotNull null
                InstalledAppInfo(appName = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .filter { app ->
                query.isEmpty() ||
                    app.appName.lowercase().contains(query) ||
                    app.packageName.lowercase().contains(query)
            }
            .sortedBy { it.appName.lowercase() }
    }
}
