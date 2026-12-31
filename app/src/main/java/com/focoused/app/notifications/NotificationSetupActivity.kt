package com.focoused.app.notifications

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.focoused.app.EnglishLocale
import com.focoused.app.R

class NotificationSetupActivity : ComponentActivity() {
    private val diagnostics = RelayDiagnostics()
    private var continueEnable = false
    private var waitingForSystem = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        waitingForSystem = false
        if (granted && !RelaySettings.hasAccess(this)) openNotificationAccess()
        else showSetup(rebind = granted)
    }
    private val settings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        waitingForSystem = false
        val continueToAccess = continueEnable && RelaySettings.canPost(this) && !RelaySettings.hasAccess(this)
        continueEnable = false
        if (continueToAccess) openNotificationAccess()
        else showSetup(rebind = true)
    }

    override fun attachBaseContext(newBase: Context) =
        super.attachBaseContext(EnglishLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        continueEnable = savedInstanceState?.getBoolean("continueEnable") == true
        waitingForSystem = savedInstanceState?.getBoolean("waitingForSystem") == true
        if (!waitingForSystem) showSetup()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("continueEnable", continueEnable)
        outState.putBoolean("waitingForSystem", waitingForSystem)
        super.onSaveInstanceState(outState)
    }

    private fun showSetup(rebind: Boolean = false) {
        val status = RelayStatus.read(this)
        diagnostics.state(RelayDiagnostics.Event.SETUP, status)
        if (rebind && status.ready) NotificationListenerService.requestRebind(RelaySettings.listener(this))
        val postingPrompt = Build.VERSION.SDK_INT >= 33 && !RelaySettings.requestedPosting(this)
        val nextLabel = when {
            !status.enabled -> R.string.notification_enable
            !status.canPost && postingPrompt -> R.string.notification_allow_posting
            !status.canPost -> R.string.notification_settings
            !status.hasAccess -> R.string.notification_access_settings
            else -> R.string.notification_settings
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.notification_setup)
            .setMessage(getString(R.string.notification_setup_detail) + "\n\n" + statusDetails(status))
            .setPositiveButton(nextLabel) { _, _ ->
                RelayNotifications(this).createChannels()
                if (!status.enabled) RelaySettings.setEnabled(this, true)
                when {
                    !status.canPost && postingPrompt -> {
                        RelaySettings.recordPostingRequest(this)
                        waitingForSystem = true
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    !status.canPost -> openAppNotifications(enableFlow = true)
                    !status.hasAccess -> openNotificationAccess()
                    !status.enabled -> showSetup(rebind = true)
                    else -> openAppNotifications(enableFlow = false)
                }
            }
            .setNegativeButton(R.string.notification_done) { _, _ -> finish() }
            .apply {
                if (status.enabled) {
                    setNeutralButton(R.string.notification_disable) { _, _ ->
                        RelaySettings.setEnabled(this@NotificationSetupActivity, false)
                        RelayNotifications(this@NotificationSetupActivity).clear()
                        finish()
                    }
                }
            }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun statusDetails(status: RelayStatus): String {
        fun onOff(value: Boolean) = getString(if (value) R.string.notification_state_on else R.string.notification_state_off)
        fun channel(value: ChannelStatus) = getString(when (value) {
            ChannelStatus.MISSING -> R.string.notification_channel_missing
            ChannelStatus.OFF -> R.string.notification_state_off
            ChannelStatus.SILENT -> R.string.notification_channel_silent
            ChannelStatus.SOUND_ALLOWED -> R.string.notification_state_on
        })
        return listOf(
            getString(R.string.notification_status_relay, onOff(status.enabled)),
            getString(R.string.notification_status_posting, onOff(status.canPost)),
            getString(R.string.notification_status_access, onOff(status.hasAccess)),
            getString(R.string.notification_status_message_channel, channel(status.messages)),
            getString(R.string.notification_status_call_channel, channel(status.calls)),
            getString(when (status.source) {
                SourceStatus.UNAVAILABLE -> R.string.notification_source_unavailable
                SourceStatus.ANDROID_ALERTS_OFF -> R.string.notification_source_alerts_off
                SourceStatus.AVAILABLE -> R.string.notification_source_available
            })
        ).joinToString("\n")
    }

    private fun openNotificationAccess() {
        waitingForSystem = true
        val opened = Build.VERSION.SDK_INT >= 30 && runCatching {
            settings.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    RelaySettings.listener(this@NotificationSetupActivity).flattenToString()
                )
            })
        }.isSuccess
        if (!opened) {
            runCatching { settings.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure {
                    waitingForSystem = false
                    showSetup()
                }
        }
    }

    private fun openAppNotifications(enableFlow: Boolean) {
        continueEnable = enableFlow
        waitingForSystem = true
        runCatching {
            settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            })
        }.onFailure {
            continueEnable = false
            waitingForSystem = false
            showSetup()
        }
    }
}
