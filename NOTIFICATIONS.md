# Focoused notifications

Focoused can relay eligible notifications the official Instagram Android app posts on the same device. Chromium disables the Web Notification and Push APIs in Android WebView. A Focoused-only installation therefore has no reliable event source for Instagram messages or calls when its WebView is minimized, locked, or closed. [Chromium WebView source](https://chromium.googlesource.com/chromium/src/+/HEAD/android_webview/lib/aw_main_delegate.cc)

The relay uses Android’s event-driven notification listener. On reconnect it silently checks currently active Instagram alerts newer than its last observed timestamp. Instagram handles message delivery and authentication. [Android notification-listener documentation](https://developer.android.com/reference/android/service/notification/NotificationListenerService)

## Independent background delivery

The signed-in Instagram website can show new messages in the inbox. It offers Focoused no documented background message feed for personal accounts. Meta’s published messaging integration is for professional accounts and receives events through a webhook endpoint. Automated inbox reads require Meta’s express permission even when the session is already signed in. [Meta Instagram Messaging](https://developers.facebook.com/documentation/business-messaging/instagram-messaging/) · [Instagram Terms of Use](https://srt.facebook.com/help/instagram/581066165581870/)

A 15-second foreground-service loop would still need that message source. Android can suspend network access during Doze, and Android 15 and later apply a background time limit to `dataSync` foreground services for apps targeting API 35 or higher. With the official app absent, Focoused can show messages when the user opens its inbox, and the notification relay has no source for new alerts. [Android Doze](https://developer.android.com/training/monitoring-device-state/doze-standby) · [Foreground service timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout)

## Set up on a phone

1. Keep the official Instagram Android app installed and signed in to the account whose alerts you want. Enable the Instagram alerts you want relayed.
2. Long-press **Focoused** in your launcher and choose **Notification setup**. Choose **Enable relay** and allow Focoused to post Android notifications when asked.
3. In Android’s notification-access screen, grant access to **Focoused**. Android grants listeners access to a wider set of alerts. Focoused filters events by Instagram’s package and the current Android profile before reading their contents.
4. Use Focoused’s system app notification settings to adjust **Instagram messages** and **Instagram calls**. On One UI, sound, vibration, badges, lock-screen visibility, and Do Not Disturb are controlled through Samsung’s Android settings. Instagram must keep its own notifications enabled to supply events, so its originals may also appear.

Use the same shortcut to disable the relay and clear its alerts. Revoke Focoused’s notification access in Android settings to remove the system grant. The relay is off until you opt in. [Android notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission) · [Android notification channels](https://developer.android.com/develop/ui/views/notifications/channels)

### What the Galaxy S22 check found

The installed 1.2.0 build was denied **Focoused alerts**, and Android **Notification access** for its relay was off. No Focoused message or call category had been created. Either missing permission blocks the relay. The official Instagram installation in the phone’s primary profile had permission to post, but its signed-in alert behavior was not tested. The phone was not in Doze at the time of inspection.

Focoused 1.2.1 shows the posting permission, listener grant, channel states, and official app availability in **Notification setup**. It can resume setup after Android settings and directs you to the notification-access screen if that grant is still needed. If Instagram itself posts no alert, check its message settings and Samsung’s **Sleeping apps** and **Deep sleeping apps**. The relay uses Android listener callbacks, and upstream Instagram delivery depends on the official app and the system’s power and notification settings. [Samsung notification troubleshooting](https://www.samsung.com/us/support/troubleshoot/TSG10001486/) · [Android Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby)

## Supported behavior and limits

| Feature | Behavior |
| --- | --- |
| Direct messages, group chats, and requests | Relays alerts Instagram identifies as messages or conversations. A request appears when Instagram posts it with that metadata. Instagram activity alerts without messaging metadata are ignored. |
| Sender, preview, and picture | Uses the sender and preview supplied by Instagram. An included bitmap avatar can be shown without fetching an image. Private lock-screen versions omit the sender, preview, and picture when Android hides sensitive content. Source notifications marked secret are skipped. |
| Grouping and badge | Stable Android conversation identifiers group updates to a single conversation when present. Otherwise the source notification identity is used. Focoused skips repeated copies of the same event and keeps a bounded in-memory record to avoid recreating a dismissed copy on redispatch. The mirror skips repeat sound or vibration when Android reports that the original alert already sounded. An original Instagram card and its optional Focoused mirror may both appear. For a single set of cards, use Instagram’s alerts and leave the relay off. The badge counts pending mirrored messages. |
| Notification tap | Reuses Instagram’s original Android opening action when supplied. This can open the conversation in the official app. A notification without a valid opening action and the group summary open Focoused’s inbox. Android does not expose a reliable WebView conversation URL from Instagram’s pending action. |
| Quick reply | Available only when Instagram supplies its own text reply action. Android delivers the reply directly through that action. Android 12 and later require unlocking for the relayed action. |
| Incoming calls | Relays source notifications explicitly marked as incoming calls by Android metadata. It does not synthesize call signaling or start a full-screen ringing UI. Live call availability depends on the official app. |
| Background and locked screen | Android can deliver source events while Focoused’s activity is backgrounded or closed if the system listener is bound and permissions are enabled. Force-stopping either app, system restrictions, or Instagram withholding the source alert can prevent delivery. Lock-screen presentation depends on the phone’s settings. |

Focoused keeps the opt-in setting and latest observed notification timestamp on-device. Android’s notification store holds the visible alerts according to the user’s settings. The relay makes no network requests and uses no polling, foreground service, or wake lock. [Android lock-screen notification visibility](https://developer.android.com/design/ui/mobile/guides/home-screen/notifications#lock-screen-notifications)

The `FocousedAlerts` Android log tag records permission and channel states, listener connection events, and one-time delivery or skip reasons. It excludes message previews, sender names, notification keys, credentials, and cookies.

## Verification

The signed 1.2.0 release was tested on an Android 16 emulator with a synthetic Android notification source. It relayed a DM while Focoused was foregrounded, a group alert and an incoming-call alert while minimized, and a message request while the device was PIN-locked. The lock-screen capture showed generic Focoused text with private previews hidden. The notification shade displayed the supplied avatar and an inline reply. A synthetic reply reached the original pending action, and tapping a mirrored alert opened the corresponding fixture conversation. The tests also confirmed the opt-in shortcut, unrelated and secret alert filtering, source-removal cleanup, and catch-up after restoring listener access. Android reported the expected sound and vibration settings for both channels.

All five route-policy tests passed in debug and release. Android lint reported zero errors. Live Instagram delivery, Galaxy S22 behavior, and physical sound and vibration were outside the emulator test.

The 1.2.1 emulator checks confirmed that Android posting denial blocks the relay. With both permissions enabled, synthetic source alerts relayed with Focoused foregrounded, minimized, PIN-locked, and during forced deep Doze. Posting twice to one conversation updated a single Focoused card. Both Android channels reported sound enabled, and diagnostics contained no synthetic preview or sender text. The Doze test begins after Android receives a local source notification. Instagram’s live push delivery on the Galaxy S22 remains a separate check.
