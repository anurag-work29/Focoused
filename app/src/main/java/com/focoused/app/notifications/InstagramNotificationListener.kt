package com.focoused.app.notifications

import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class InstagramNotificationListener : NotificationListenerService() {
    private val diagnostics = RelayDiagnostics()
    private val mirror by lazy { RelayNotifications(this, diagnostics) }

    override fun onListenerConnected() {
        diagnostics.state(RelayDiagnostics.Event.CONNECTED, RelayStatus.read(this))
        if (!RelaySettings.enabled(this) || !RelaySettings.canPost(this)) {
            mirror.clear()
            return
        }
        val current = activeNotifications.orEmpty().filter(::isOfficialSource)
        mirror.prune(current.map { it.key }.toSet())
        // Android may bind after an alert arrives. Catch up once, without re-alerting or
        // recreating dismissed alerts from before the last observed event.
        val seenThrough = RelaySettings.seenThrough(this)
        val rankings = currentRanking
        val pending = current.filter { it.postTime > seenThrough }.sortedBy { it.postTime }
        if (pending.isNotEmpty()) diagnostics.once(RelayDiagnostics.Event.CAUGHT_UP)
        pending.forEach { source ->
            val ranking = Ranking().takeIf { rankings?.getRanking(source.key, it) == true }
            mirror.post(source, ranking, quiet = true)
        }
        current.maxOfOrNull { it.postTime }?.let { RelaySettings.recordSeen(this, it) }
    }

    override fun onListenerDisconnected() {
        diagnostics.state(RelayDiagnostics.Event.DISCONNECTED, RelayStatus.read(this))
        if (!RelaySettings.enabled(this) || !RelaySettings.hasAccess(this)) mirror.clear()
    }

    override fun onNotificationPosted(source: StatusBarNotification, rankingMap: RankingMap) {
        if (source.packageName == packageName && RelayNotifications.isMessageTag(source.tag)) {
            mirror.refreshSummary()
            return
        }
        if (!isOfficialSource(source)) return
        if (!RelaySettings.enabled(this)) {
            diagnostics.once(RelayDiagnostics.Event.OPT_IN_OFF)
            return
        }
        if (!RelaySettings.canPost(this)) {
            diagnostics.once(RelayDiagnostics.Event.POST_PERMISSION_OFF)
            return
        }
        val ranking = Ranking().takeIf { rankingMap.getRanking(source.key, it) }
        mirror.post(source, ranking)
        RelaySettings.recordSeen(this, source.postTime)
    }

    override fun onNotificationRemoved(source: StatusBarNotification) {
        if (isOfficialSource(source)) {
            mirror.remove(source.key)
        } else if (source.packageName == packageName && RelayNotifications.isMessageTag(source.tag)) {
            mirror.refreshSummary()
        }
    }

    private fun isOfficialSource(source: StatusBarNotification): Boolean =
        source.packageName == RelayNotifications.INSTAGRAM && source.user == Process.myUserHandle()
}
