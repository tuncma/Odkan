package com.odkan.android.agent.runtime.event

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentLinkedDeque

data class TriageNotificationEvent(
    val key: String,
    val packageName: String,
    val title: String,
    val content: String,
    val postTime: Long
)

class UniversalNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val MAX_RECENT_EVENTS = 40
        private val _notificationEvents = MutableSharedFlow<TriageNotificationEvent>(extraBufferCapacity = 64)
        val notificationEvents: SharedFlow<TriageNotificationEvent> = _notificationEvents.asSharedFlow()

        private val recentNotifications = ConcurrentLinkedDeque<TriageNotificationEvent>()

        @Volatile
        var instance: UniversalNotificationListenerService? = null
            private set

        @Volatile
        var isConnected: Boolean = false
            private set

        private fun extractEvent(sbn: StatusBarNotification): TriageNotificationEvent? {
            val extras = sbn.notification.extras ?: return null
            if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
            val title = extras.getCharSequence("android.title")?.toString()
                ?: extras.getCharSequence("android.title.big")?.toString()
                ?: ""
            val bigText = extras.getCharSequence("android.bigText")?.toString()
            val textLines = extras.getCharSequenceArray("android.textLines")
                ?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
                ?.joinToString(" | ")
            val text = bigText?.takeIf { it.isNotBlank() }
                ?: textLines?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence("android.text")?.toString()
                ?: ""
            if (title.isBlank() && text.isBlank()) return null
            return TriageNotificationEvent(
                key = sbn.key,
                packageName = sbn.packageName,
                title = title,
                content = text,
                postTime = sbn.postTime
            )
        }

        fun getSnapshot(limit: Int = 20, packageFilter: String? = null): List<TriageNotificationEvent> {
            val active = try {
                if (isConnected) {
                    instance?.activeNotifications?.mapNotNull { extractEvent(it) }
                } else null
            } catch (_: Exception) {
                null
            }

            val source = active ?: recentNotifications.toList()
            return source
                .filter { packageFilter.isNullOrBlank() || it.packageName.contains(packageFilter, ignoreCase = true) }
                .sortedByDescending { it.postTime }
                .take(limit)
        }

        fun clearNotifications(
            key: String? = null,
            packageFilter: String? = null,
            clearAll: Boolean = false
        ): Int {
            val service = instance
            if (!isConnected || service == null) return -1

            return try {
                val activeList = service.activeNotifications?.toList().orEmpty()
                if (!key.isNullOrBlank()) {
                    val target = activeList.firstOrNull { it.key == key } ?: return 0
                    if (!target.isClearable) return 0
                    service.cancelNotification(key)
                    recentNotifications.removeIf { it.key == key }
                    1
                } else if (clearAll && packageFilter.isNullOrBlank()) {
                    val clearable = activeList.filter { it.isClearable }
                    service.cancelAllNotifications()
                    clearable.forEach { sbn -> recentNotifications.removeIf { it.key == sbn.key } }
                    clearable.size
                } else if (!packageFilter.isNullOrBlank()) {
                    val matches = activeList.filter {
                        it.isClearable && it.packageName.contains(packageFilter, ignoreCase = true)
                    }
                    matches.forEach { sbn ->
                        service.cancelNotification(sbn.key)
                        recentNotifications.removeIf { it.key == sbn.key }
                    }
                    matches.size
                } else {
                    0
                }
            } catch (_: Exception) {
                0
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        isConnected = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        instance = null
        recentNotifications.clear()
    }

    override fun onDestroy() {
        super.onDestroy()
        isConnected = false
        instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        val event = extractEvent(sbn) ?: return

        recentNotifications.removeIf { it.key == event.key }
        recentNotifications.addFirst(event)
        while (recentNotifications.size > MAX_RECENT_EVENTS) {
            recentNotifications.pollLast()
        }
        _notificationEvents.tryEmit(event)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn != null) {
            recentNotifications.removeIf { it.key == sbn.key }
        }
    }
}
