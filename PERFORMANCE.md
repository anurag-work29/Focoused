# Focoused 1.1.1 performance audit

The audit compares the installed build’s source, Focoused 1.1.0, with the 1.1.1 source. The app keeps the same Instagram pages, loading and error views, animation behavior, package name, launcher icon, and WebView data directory.

## What changed

| Area | Findings and changes |
| --- | --- |
| DOM mutation CPU | In 1.1.0, any observed child or attribute change could trigger a full-document control scan. The filter now processes changed controls and newly added subtrees in a single animation-frame batch. It follows up on previously hidden controls so removed, relocated, or recycled items recover their original layout. A document scan still runs at initial setup, when relative links may change after in-page navigation, and after observation resumes. |
| Background work | The filter disconnects its MutationObserver and cancels queued frame work while the Activity is stopped or its document is hidden. On resume it checks the current DOM once. Click and navigation guards stay in place. The audit found no app-owned polling loop, service, wake-lock permission, or scheduled task to remove. |
| WebView lifetime and memory | The app keeps the same WebView on ordinary background and foreground transitions. It retains the platform’s WebView pause and resume callbacks and saved-history restoration. Closed or destroyed windows release their view, pending upload and capture callbacks, dialog, and browser clients. During normal navigation the app submits the filter once per document and avoids redundant native view updates. |
| Cookies and network | Cookie persistence still uses WebView’s cookie store. An explicit flush is coalesced and moved off the UI thread when the Activity stops. Subresource requests skip unnecessary app-side URL conversion. The app keeps WebView’s normal cache behavior and leaves Instagram’s requests, media, calls, and browser scripts under WebView and Instagram control. |
| Startup and rendering | Filter file parsing and cookie-manager initialization are deferred until needed. Hardware acceleration is explicitly enabled, matching the previous platform default. The final build retains the original WebView startup sequence. An experiment that deferred WebView initialization produced earlier loading frames, but reached sign-in only after the emulator’s network was restored. Its timings are excluded from the final comparison. |
| Dependencies, resources, and permissions | Removed an unused string and replaced two explicit Lifecycle dependencies with version constraints. AndroidX Activity still resolves the Lifecycle components it needs. The app uses Android Views and WebView, so there are no Jetpack Compose recompositions. Internet, camera, and microphone permissions are still needed for Instagram and user-approved media. |
| Release build | Release builds now run R8 optimization and Android resource shrinking. The installable optimized APK uses the same development certificate as 1.1.0. The Gradle release artifact stays unsigned for normal release signing. |

The app does not call the WebView-wide `pauseTimers()` API, lower renderer priority on backgrounding, clear cache on resume, or stop Instagram’s own scripts. These controls could interrupt web calls or increase reloads. Android WebView’s existing lack of background Web Push support is unchanged.

Platform references for [WebView startup](https://developer.android.com/develop/ui/views/layout/webapps/optimize-webview-startup), [WebView lifecycle APIs](https://developer.android.com/reference/android/webkit/WebView), [cookie persistence](https://developer.android.com/reference/android/webkit/CookieManager#flush()), and [R8 optimization](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization).

## Measured DOM workload

The headless Chromium fixture started with 400 synthetic chat rows and three navigation links. It then appended five rows per batch for 40 batches. The initial pass matched 803 controls in both builds. The table counts queries after that pass, and the controls returned by those queries. The incremental filter also checks its small set of previously hidden controls separately.

| Metric across 40 batches | 1.1.0 | 1.1.1 |
| --- | ---: | ---: |
| Whole-document queries | 40 | 0 |
| Queries scoped to new row subtrees | 0 | 200 |
| Controls returned by DOM queries | 40,320 | 400 |

That is a 99.0% reduction in controls returned by DOM queries for this synthetic workload. It does not quantify real-world app CPU time, RAM consumption, or battery drain.

## APK size

| Build artifact | 1.1.0 | 1.1.1 | Change |
| --- | ---: | ---: | ---: |
| Unsigned release APK | 1,886,261 bytes | 129,149 bytes | 93.2% smaller |
| Debug APK | 2,564,969 bytes | 2,568,502 bytes | 0.1% larger |

The [installable optimized APK](app/build/outputs/apk/release/focoused-1.1.1-optimized.apk) is 144,532 bytes including its development signature. The release comparison uses unsigned artifacts on both sides.

## Emulator startup and memory

Both release builds displayed Instagram’s original sign-in page. The final build returned to that page in the same app process after six seconds in the background.

| Android 16 emulator observation | 1.1.0 release | Final 1.1.1 release |
| --- | ---: | ---: |
| Cold first-frame times recovered from Android’s activity log | 17,794 and 22,468 ms | 47,047 ms |
| App-process foreground PSS at the sign-in page | 77,937 KiB | 100,406 KiB |
| App-process PSS six seconds after going to Home | 69,473 KiB | 100,498 KiB |

ADB timed out waiting for the cold launches. The first-frame values are the draws Android eventually logged. Memory figures are individual `dumpsys meminfo` snapshots from the main app process. They exclude the isolated WebView renderer. The guest’s network and memory pressure varied, and the memory readings included different amounts of swap. These samples were higher on 1.1.1 and do not establish a startup or RAM improvement.

## Verification scope

All five route-policy tests passed in both debug and release. They exercise trusted URLs, authentication routes, ordinary Instagram sections, embedded media, and Home and Reels blocking. Chromium fixtures passed checks for navigation layout, retained styling and links, reused controls, background suspension, foreground catch-up, and DOM query counts. Android lint reported zero errors and three warnings in each build type. The retained warnings cover JavaScript required by Instagram, the Android 12 backup-rule API, and an adaptive icon resource qualifier.

Device testing used an isolated Android 16 emulator and a fresh app profile with no Instagram account. The guest rendered the Instagram sign-in page despite attempts to disable its network adapters, so network behavior was not controlled. Signed-in messaging, call continuity, chat memory use, time to a signed-in inbox, and physical-device battery drain were not measured.
