package com.focoused.app.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit

internal object RelaySettings {
    private const val preference = "instagram_alerts"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(preference, Context.MODE_PRIVATE).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val preferences = context.getSharedPreferences(preference, Context.MODE_PRIVATE)
        val newlyEnabled = enabled && !preferences.getBoolean("enabled", false)
        preferences.edit {
            putBoolean("enabled", enabled)
            if (newlyEnabled) putLong("seen_through", System.currentTimeMillis())
        }
    }

    fun seenThrough(context: Context): Long =
        context.getSharedPreferences(preference, Context.MODE_PRIVATE)
            .getLong("seen_through", System.currentTimeMillis())

    fun recordSeen(context: Context, postTime: Long) {
        val preferences = context.getSharedPreferences(preference, Context.MODE_PRIVATE)
        if (postTime > preferences.getLong("seen_through", 0L)) {
            preferences.edit { putLong("seen_through", postTime) }
        }
    }

    fun listener(context: Context) = ComponentName(context, InstagramNotificationListener::class.java)

    fun hasAccess(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 27) {
        context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(listener(context))
    } else {
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }

    fun requestedPosting(context: Context): Boolean =
        context.getSharedPreferences(preference, Context.MODE_PRIVATE).getBoolean("posting_requested", false)

    fun recordPostingRequest(context: Context) {
        context.getSharedPreferences(preference, Context.MODE_PRIVATE)
            .edit { putBoolean("posting_requested", true) }
    }

    fun canPost(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
}
