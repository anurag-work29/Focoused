package com.focoused.app.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

internal enum class ChannelStatus { MISSING, OFF, SILENT, SOUND_ALLOWED }
internal enum class SourceStatus { UNAVAILABLE, ANDROID_ALERTS_OFF, AVAILABLE }

internal data class RelayStatus(
    val enabled: Boolean,
    val canPost: Boolean,
    val hasAccess: Boolean,
    val messages: ChannelStatus,
    val calls: ChannelStatus,
    val source: SourceStatus
) {
    val ready: Boolean get() = enabled && canPost && hasAccess

    companion object {
        fun read(context: Context): RelayStatus {
            val manager = context.getSystemService(NotificationManager::class.java)
            fun channel(id: String): ChannelStatus {
                val channel = manager.getNotificationChannel(id) ?: return ChannelStatus.MISSING
                return when {
                    channel.importance == NotificationManager.IMPORTANCE_NONE -> ChannelStatus.OFF
                    channel.importance < NotificationManager.IMPORTANCE_DEFAULT ||
                        (channel.sound == null && !channel.shouldVibrate()) -> ChannelStatus.SILENT
                    else -> ChannelStatus.SOUND_ALLOWED
                }
            }
            val source = try {
                val packages = context.packageManager
                @Suppress("DEPRECATION")
                val instagram = packages.getApplicationInfo(RelayNotifications.INSTAGRAM, 0)
                when {
                    !instagram.enabled -> SourceStatus.UNAVAILABLE
                    Build.VERSION.SDK_INT >= 33 && packages.checkPermission(
                        Manifest.permission.POST_NOTIFICATIONS, RelayNotifications.INSTAGRAM
                    ) != PackageManager.PERMISSION_GRANTED -> SourceStatus.ANDROID_ALERTS_OFF
                    else -> SourceStatus.AVAILABLE
                }
            } catch (_: PackageManager.NameNotFoundException) {
                SourceStatus.UNAVAILABLE
            }
            return RelayStatus(
                RelaySettings.enabled(context), RelaySettings.canPost(context), RelaySettings.hasAccess(context),
                channel(RelayNotifications.MESSAGES), channel(RelayNotifications.CALLS), source
            )
        }
    }
}

internal class RelayDiagnostics {
    enum class Event {
        SETUP, CONNECTED, DISCONNECTED, OPT_IN_OFF, POST_PERMISSION_OFF,
        SECRET_OR_SUMMARY, UNSUPPORTED_SOURCE, CHANNEL_OFF, DUPLICATE,
        MESSAGE_DELIVERED, CALL_DELIVERED, CAUGHT_UP
    }

    private val recorded = mutableSetOf<Event>()

    fun state(event: Event, status: RelayStatus) {
        Log.i(
            "FocousedAlerts",
            "${event.name} enabled=${status.enabled} post=${status.canPost} access=${status.hasAccess} " +
                "messages=${status.messages} calls=${status.calls} source=${status.source}"
        )
    }

    fun once(event: Event) {
        if (recorded.add(event)) Log.i("FocousedAlerts", event.name)
    }
}
