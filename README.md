# Focoused

Focoused opens Instagram Direct in Android WebView. Instagram supplies the pages, typography, messaging components, animations, and themes. Focoused removes the Home Feed and Reels navigation items and blocks those destinations. Explore, Stories, profiles, regular posts, and account settings keep their original Instagram interface.

The app starts at Direct. If an Instagram login redirects to the Home Feed, Focoused sends the main window to Direct instead. The filter changes only the display of the matching navigation items. It keeps shared Reel previews in messages visible and blocks opening the Reel itself. This includes the Reels tabs on profiles. Use Instagram’s own account controls to switch accounts or sign out. The app keeps the previous build’s package name, launcher icon, and WebView profile.

## Build and install

Use JDK 17 or 21 and Android SDK Platform 36. Set `ANDROID_HOME` to the SDK directory or open the project in Android Studio. On Windows, run:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

The [debug APK](app/build/outputs/apk/debug/app-debug.apk) supports Android 8.0 (API 26) and later. A matching debug signing key is required to update an existing installation in place.

Download the signed Focoused 1.2.1 APK from [GitHub Releases](https://github.com/anurag-work29/Focoused/releases). It uses the same development certificate as previous versions. See the [notification guide](NOTIFICATIONS.md) for setup and delivery limits and the [performance audit](PERFORMANCE.md) for optimization measurements.

## Interface language

Focoused sets its Android locale to English (United States). The WebView starts with an English browser language list, and Focoused supplies an English `Accept-Language` preference when it opens an Instagram page directly. Focoused keeps Instagram’s normal locale negotiation, cookies, and session data. Chrome’s WebView implementation derives the browser language preference from Android’s locale list. [Chromium WebView locale handling](https://chromium.googlesource.com/chromium/src/+/master/android_webview/java/src/org/chromium/android_webview/AwContents.java)

If Instagram still returns a generated label or preview in another language, check **More → Settings → Your app and media → Language** for the signed-in account, where Instagram exposes that control. The official Instagram Android app has its own language setting, which can affect the alerts it supplies to the relay. Focoused preserves the original text of messages, usernames, bios, notes, manually assigned group names, and relayed alerts. [Instagram Help Center](https://my.workplace.com/help/instagram/111923612310997/)

The Galaxy S22 reported a device locale of `en-IN` and no app language override for either Focoused or Instagram. That identified the previously inherited locale. The cause of the particular Hindi previews still needs checking in the signed-in Instagram inbox, where the service can supply prelocalized text.

On an Android 16 emulator, a cold launch with a prior `hi-IN` app override changed the Android app locale to `en-US`. A live WebView probe reported `navigator.language = en-US`, `navigator.languages = [en-US]`, and an outgoing `Accept-Language: en-US,en;q=0.9`. The probe read locale fields and the language header only.

## WebView compatibility

| Feature | What Focoused provides |
| --- | --- |
| Audio and video calls | If Instagram exposes a call in its web interface, the app can grant the camera and microphone to the requesting Instagram page with user consent. A user-opened Instagram window can stay separate from its original chat. Call buttons, incoming calls, and live media exchange depend on Instagram and remain unverified on a signed-in device. Background ringing is unavailable. |
| Voice messages | If Instagram exposes its recorder, it can request the microphone. Recording, delivery, and playback remain unverified on a signed-in account. |
| GIFs and stickers | The app keeps Instagram’s composer, picker, and previews intact. If Instagram omits a picker for the current browser or account, Focoused has no replacement. Sending remains unverified in this WebView. |
| Photo and video attachments | The app uses Android’s document picker when Instagram opens its file input. Test upload, delivery, and playback on a signed-in device. |
| Light, dark, and chat themes | Instagram controls its page and conversation themes. WebView supplies the system light or dark preference where the website uses it. Focoused does not recolor the page. |
| Background message notifications | Android WebView disables the Web Notification and Push APIs. An optional Android relay can mirror eligible alerts from the official Instagram Android app. See [notification setup and compatibility](NOTIFICATIONS.md). |

Platform references for [camera and microphone access](https://developer.android.com/reference/android/webkit/PermissionRequest), [WebView theme preferences](https://developer.android.com/develop/ui/views/layout/webapps/dark-theme), and [Chromium’s WebView notification and push configuration](https://chromium.googlesource.com/chromium/src/+/HEAD/android_webview/lib/aw_main_delegate.cc). Meta documents [Instagram messaging, calls, and chat media](https://srt.facebook.com/help/instagram/1245691589716869/) as Instagram features, with availability depending on the client.

## Test checklist

- Verify Instagram sign-in and verification, that the main window lands in Direct, and that a restart preserves the session.
- Check that Home and Reels are absent, and that shared Reel links and redirects cannot open either section. Test that regular posts, Stories, Explore, profiles, settings, and account switching open normally.
- With two consenting accounts, test individual and group conversations, reactions, replies, message requests, emojis, GIFs, stickers, attachments, and voice recording and playback. Test audio and video calls in both directions and deny and grant capture permissions in separate runs.
- On the target Galaxy S22 running One UI 8, verify the keyboard, system back, system light and dark themes, and operation with the installed Android System WebView.
- The [DOM fixture](app/src/test/fixtures/instagram-filter.html) checks dynamic Home and Reels removal, flex layout, preservation of other links and message styling, and reuse of navigation elements.

## Privacy

Sign-in and communication go directly through Instagram’s web interface. Focoused uses the system WebView’s TLS checks, leaves Instagram’s login and security requirements in place, and keeps cookies in the app’s WebView profile. The app adds no backend, analytics, advertising, or credential collection.
