package com.focoused.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.scale
import com.focoused.app.MainActivity
import com.focoused.app.R

internal class RelayNotifications(
    private val context: Context,
    private val diagnostics: RelayDiagnostics = RelayDiagnostics()
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var channelsCreated = false
    private val deliveredPosts = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > 128
    }

    fun createChannels() {
        if (channelsCreated) return
        manager.createNotificationChannels(listOf(
            NotificationChannel(MESSAGES, context.getString(R.string.notification_messages), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PRIVATE },
            NotificationChannel(CALLS, context.getString(R.string.notification_calls), NotificationManager.IMPORTANCE_HIGH)
                .apply { enableVibration(true); setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PRIVATE }
        ))
        channelsCreated = true
    }

    fun post(source: StatusBarNotification, ranking: Ranking?, quiet: Boolean = false) {
        val original = source.notification
        if (original.visibility == Notification.VISIBILITY_SECRET ||
            original.flags and Notification.FLAG_GROUP_SUMMARY != 0
        ) {
            diagnostics.once(RelayDiagnostics.Event.SECRET_OR_SUMMARY)
            remove(source.key)
            return
        }

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(original)
        val last = style?.messages?.lastOrNull()
        val isCall = original.category == Notification.CATEGORY_CALL &&
            (original.extras.getInt("android.callType") == 1 || trusted(original.fullScreenIntent) != null)
        val isConversation = Build.VERSION.SDK_INT >= 31 && ranking?.isConversation == true
        if (!isCall && (original.category == Notification.CATEGORY_CALL ||
                (!isConversation && style == null && original.category != Notification.CATEGORY_MESSAGE))
        ) {
            diagnostics.once(RelayDiagnostics.Event.UNSUPPORTED_SOURCE)
            remove(source.key)
            return
        }

        createChannels()
        val channelId = if (isCall) CALLS else MESSAGES
        if (manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
            diagnostics.once(RelayDiagnostics.Event.CHANNEL_OFF)
            return
        }

        val name = text(last?.person?.name ?: original.extras.getCharSequence(Notification.EXTRA_TITLE), 120)
        val conversation = text(style?.conversationTitle, 120)
        val title = when {
            conversation != null && !isCall && name != null && conversation != name -> "$conversation · $name"
            name != null -> name
            else -> context.getString(if (isCall) R.string.notification_incoming_call else R.string.notification_messages)
        }
        val preview = text(last?.text ?: original.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: original.extras.getCharSequence(Notification.EXTRA_TEXT), 500)
            ?: context.getString(if (isCall) R.string.notification_incoming_call else R.string.notification_new_message)
        val shortcutId = if (Build.VERSION.SDK_INT >= 31) ranking?.conversationShortcutInfo?.id else null
        val identity = shortcutId ?: original.shortcutId ?: source.key
        val tag = (if (isCall) CALL_TAG else MESSAGE_TAG) + identity
        val previous = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
        val eventTime = last?.timestamp ?: original.`when`.takeIf { it > 0 } ?: source.postTime
        val count = original.number.coerceAtLeast(1)

        val duplicate = previous?.extras?.let {
            it.getLong(EXTRA_EVENT_TIME) == eventTime &&
                it.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title &&
                it.getCharSequence(Notification.EXTRA_TEXT)?.toString() == preview &&
                previous.number == count
        } == true
        // Android can redispatch a child after assigning or changing its group.
        val alreadyDelivered = deliveredPosts[source.key] == source.postTime
        if ((duplicate && previous?.extras?.getString(EXTRA_SOURCE_KEY) == source.key) ||
            (previous == null && alreadyDelivered)
        ) {
            deliveredPosts[source.key] = source.postTime
            diagnostics.once(RelayDiagnostics.Event.DUPLICATE)
            return
        }
        val alertedBySource = Build.VERSION.SDK_INT >= 29 &&
            (ranking?.lastAudiblyAlertedMillis ?: 0L) >= source.postTime
        val silent = quiet || duplicate || alertedBySource || (ranking != null &&
            (ranking.importance < NotificationManager.IMPORTANCE_DEFAULT || !ranking.matchesInterruptionFilter())) ||
            original.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
        val open = trusted(original.contentIntent) ?: if (isCall) trusted(original.fullScreenIntent) else null
        val builder = base(channelId, title, preview)
            .setCategory(if (isCall) Notification.CATEGORY_CALL else Notification.CATEGORY_MESSAGE)
            .setWhen(eventTime)
            .setNumber(if (isCall) 0 else count)
            .setContentIntent(open ?: inbox())
            .setStyle(Notification.BigTextStyle().bigText(preview))
            .setPublicVersion(redacted(channelId, isCall))
            .addExtras(Bundle().apply {
                putString(EXTRA_SOURCE_KEY, source.key)
                putLong(EXTRA_EVENT_TIME, eventTime)
            })
        avatar(last?.person?.icon, original)?.let(builder::setLargeIcon)
        if (!isCall) {
            builder.setGroup(MESSAGE_GROUP)
            replyAction(original)?.let(builder::addAction)
        }
        // Platform group alert behavior can silence this update without a secondary channel.
        if (silent) {
            if (isCall) builder.setGroup(SILENT_CALL_GROUP)
            builder.setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY).setOnlyAlertOnce(true)
        }
        try {
            manager.notify(tag, CHILD_ID, builder.build())
        } catch (_: SecurityException) {
            diagnostics.once(RelayDiagnostics.Event.POST_PERMISSION_OFF)
            return
        }
        deliveredPosts[source.key] = source.postTime
        diagnostics.once(if (isCall) RelayDiagnostics.Event.CALL_DELIVERED else RelayDiagnostics.Event.MESSAGE_DELIVERED)
        if (!isCall) refreshSummary(pendingChild = tag to count)
    }

    private fun base(channel: String, title: String, text: String): Notification.Builder =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)

    private fun redacted(channel: String, call: Boolean): Notification =
        base(
            channel, context.getString(R.string.app_name),
            context.getString(if (call) R.string.notification_incoming_call else R.string.notification_new_message)
        ).build()

    private fun trusted(intent: PendingIntent?): PendingIntent? = intent?.takeIf { it.creatorPackage == INSTAGRAM }

    private fun inbox(): PendingIntent =
        PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun replyAction(original: Notification): Notification.Action? {
        val action = original.actions?.firstOrNull {
            trusted(it.actionIntent) != null && it.remoteInputs.orEmpty().any { input -> input.allowFreeFormInput }
        } ?: return null
        if (Build.VERSION.SDK_INT < 31) return action
        // Keep Instagram's real PendingIntent and identifiers, and require unlocking before reply.
        return Notification.Action.Builder(action.getIcon(), action.title, action.actionIntent)
            .addExtras(action.extras)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .setAuthenticationRequired(true)
            .apply { action.remoteInputs.orEmpty().forEach(::addRemoteInput) }
            .build()
    }

    private fun avatar(person: IconCompat?, original: Notification): Bitmap? = runCatching {
        val drawable = when (person?.type) {
            IconCompat.TYPE_BITMAP, IconCompat.TYPE_ADAPTIVE_BITMAP -> person.loadDrawable(context)
            else -> null
        } ?: if (Build.VERSION.SDK_INT >= 28) {
            val icon = original.getLargeIcon()
            if (icon?.type == Icon.TYPE_BITMAP || icon?.type == Icon.TYPE_ADAPTIVE_BITMAP) {
                icon.loadDrawable(context)
            } else null
        } else null
        val bitmap = when (drawable) {
            is BitmapDrawable -> drawable.bitmap
            null -> {
                @Suppress("DEPRECATION")
                original.largeIcon
            }
            else -> Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also {
                drawable.setBounds(0, 0, 128, 128)
                drawable.draw(Canvas(it))
            }
        }
        val longest = bitmap?.let { maxOf(it.width, it.height) } ?: return@runCatching null
        if (longest <= 128) bitmap
        else bitmap.scale((bitmap.width * 128L / longest).toInt().coerceAtLeast(1),
            (bitmap.height * 128L / longest).toInt().coerceAtLeast(1), true)
    }.getOrNull()

    fun remove(sourceKey: String) {
        val removed = manager.activeNotifications.filter {
            isChild(it.tag) && it.notification.extras.getString(EXTRA_SOURCE_KEY) == sourceKey
        }
        removed.forEach { manager.cancel(it.tag, CHILD_ID) }
        if (removed.any { isMessageTag(it.tag) }) refreshSummary(removedTags = removed.mapNotNull { it.tag }.toSet())
    }

    fun prune(activeSourceKeys: Set<String>) {
        val stale = manager.activeNotifications.filter {
            isChild(it.tag) && it.notification.extras.getString(EXTRA_SOURCE_KEY) !in activeSourceKeys
        }
        stale.forEach { manager.cancel(it.tag, CHILD_ID) }
        refreshSummary(removedTags = stale.mapNotNull { it.tag }.toSet())
    }

    fun clear() {
        manager.activeNotifications.filter { isChild(it.tag) || it.tag == SUMMARY_TAG }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    fun refreshSummary(pendingChild: Pair<String, Int>? = null, removedTags: Set<String> = emptySet()) {
        if (!RelaySettings.enabled(context) || !RelaySettings.canPost(context)) return
        val active = manager.activeNotifications
        val summary = active.firstOrNull { it.tag == SUMMARY_TAG }
        val counts = active.asSequence()
            .filter { isMessageTag(it.tag) && it.tag !in removedTags }
            .associate { it.tag to it.notification.number.coerceAtLeast(1) }.toMutableMap()
        if (pendingChild != null) counts[pendingChild.first] = pendingChild.second
        if (counts.isEmpty()) {
            if (summary != null) manager.cancel(SUMMARY_TAG, SUMMARY_ID)
            return
        }
        val count = counts.values.sumOf { it.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (summary?.notification?.number == count) return
        manager.notify(
            SUMMARY_TAG, SUMMARY_ID,
            base(MESSAGES, context.getString(R.string.notification_messages),
                context.resources.getQuantityString(R.plurals.notification_pending, count, count))
                .setGroup(MESSAGE_GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                .setOnlyAlertOnce(true)
                .setNumber(count)
                .setContentIntent(inbox())
                .build()
        )
    }

    private fun text(value: CharSequence?, limit: Int): String? =
        value?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(limit)

    companion object {
        const val INSTAGRAM = "com.instagram.android"
        const val MESSAGES = "instagram_messages"
        const val CALLS = "instagram_calls"
        private const val MESSAGE_TAG = "instagram-message:"
        private const val CALL_TAG = "instagram-call:"
        private const val SUMMARY_TAG = "instagram-summary"
        private const val MESSAGE_GROUP = "instagram-messages"
        private const val SILENT_CALL_GROUP = "instagram-silent-calls"
        private const val CHILD_ID = 1
        private const val SUMMARY_ID = 2
        private const val EXTRA_SOURCE_KEY = "com.focoused.source_key"
        private const val EXTRA_EVENT_TIME = "com.focoused.event_time"

        fun isMessageTag(tag: String?): Boolean = tag?.startsWith(MESSAGE_TAG) == true

        private fun isChild(tag: String?): Boolean = isMessageTag(tag) || tag?.startsWith(CALL_TAG) == true
    }
}
