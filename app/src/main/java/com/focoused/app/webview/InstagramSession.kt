package com.focoused.app.webview

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.focoused.app.EnglishLocale
import com.focoused.app.R
import com.focoused.app.security.InstagramRoute
import com.focoused.app.security.InstagramRoutes
import java.io.ByteArrayInputStream
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.atomic.AtomicBoolean

internal class InstagramSession(
    private val activity: Activity,
    private val container: FrameLayout,
    private val pickMedia: (Intent) -> Unit,
    private val requestCapturePermissions: (Array<String>) -> Unit,
    private val notify: (String) -> Unit,
    private val updateScreen: (loading: Boolean, failure: String?, canGoBack: Boolean) -> Unit
) {
    private val cookies by lazy(LazyThreadSafetyMode.NONE) { CookieManager.getInstance() }
    private val filter by lazy(LazyThreadSafetyMode.NONE) { InstagramFilter(activity) }
    private var main: BrowserView? = null
    private var popup: BrowserView? = null
    private var pendingUpload: Upload? = null
    private var pendingCapture: Capture? = null
    private var captureDialog: AlertDialog? = null
    private var permissionResultPending = false
    private var pickerResultPending = false
    private var lastPage: String? = null
    private var retryUrl = InstagramRoutes.inbox
    private var redirectedHome = false
    private var recoveringFrom: String? = null
    private var loading = true
    private var failure: String? = null
    private var foreground = false
    private var mainCanGoBack = false
    private var lastScreen: Screen? = null

    private class BrowserView(activity: Activity) : WebView(activity) {
        var filterInstalled = false
    }

    private data class Screen(val loading: Boolean, val failure: String?, val canGoBack: Boolean)

    private data class Upload(
        val view: WebView,
        val page: String,
        val callback: ValueCallback<Array<Uri>>,
        val mimeTypes: List<String>
    )

    private data class Capture(
        val view: WebView,
        val page: String,
        val request: PermissionRequest,
        val resources: Map<String, String>
    )

    fun start(state: Bundle?) {
        val view = createWebView()
        main = view
        container.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        refreshScreen()
        if (state == null || view.restoreState(state) == null) loadPage(view, retryUrl)
        else updateBackState(view)
    }

    fun saveState(state: Bundle) {
        main?.saveState(state)
    }

    fun resume() {
        main?.onResume()
        popup?.onResume()
    }

    fun pause() {
        main?.onPause()
        popup?.onPause()
    }

    fun setForeground(active: Boolean) {
        if (foreground == active) return
        foreground = active
        main?.let(::setFilterActivity)
        popup?.let(::setFilterActivity)
        if (!active && main != null) CookiePersistence.flushAsync(cookies)
    }

    private fun setFilterActivity(view: BrowserView) {
        if (view.filterInstalled) view.evaluateJavascript(filter.setActiveScript(foreground), null)
    }

    fun destroy() {
        closePopup(refresh = false)
        val view = main
        main = null
        view?.let(::releaseView)
    }

    fun retry() {
        redirectedHome = false
        recoveringFrom = null
        failure = null
        loading = true
        val view = main
        if (view == null) {
            start(null)
        } else {
            refreshScreen()
            loadPage(view, retryUrl)
        }
    }

    fun back() {
        val view = popup ?: main ?: return
        val offset = backOffset(view)
        if (offset != null) {
            if (view === main) failure = null
            view.goBackOrForward(offset)
            refreshScreen()
        } else if (view === popup) {
            closePopup()
        }
    }

    private fun createWebView(): BrowserView {
        // Activity startup can apply an older configuration after Application.onCreate.
        EnglishLocale.ensureProcessDefault()
        return BrowserView(activity).apply {
            // Instagram's own scripts render the website and handle authentication.
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(true)
            settings.safeBrowsingEnabled = true
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(this, false)
            webViewClient = pageClient
            webChromeClient = createChromeClient(this)
        }
    }

    private fun closePopup(refresh: Boolean = true, rendererGone: Boolean = false) {
        val view = popup ?: return
        popup = null
        releaseView(view, rendererGone)
        if (refresh) refreshScreen()
    }

    private fun releaseView(view: BrowserView, rendererGone: Boolean = false) {
        cancelRequests(view, rendererGone)
        container.removeView(view)
        if (!rendererGone) {
            view.stopLoading()
            view.webChromeClient = null
            view.webViewClient = WebViewClient()
        }
        view.destroy()
    }

    private fun backOffset(view: WebView): Int? {
        if (!view.canGoBack()) return null
        val history = view.copyBackForwardList()
        val index = (history.currentIndex - 1 downTo 0).firstOrNull {
            InstagramRoutes.allowsPage(history.getItemAtIndex(it).url)
        } ?: return null
        return index - history.currentIndex
    }

    private fun refreshScreen() {
        val screen = Screen(
            loading && popup == null,
            failure.takeIf { popup == null },
            popup != null || mainCanGoBack
        )
        if (screen == lastScreen) return
        lastScreen = screen
        updateScreen(screen.loading, screen.failure, screen.canGoBack)
    }

    private fun updateBackState(view: WebView) {
        if (view === main) mainCanGoBack = backOffset(view) != null
        refreshScreen()
    }

    private fun noticeFor(route: InstagramRoute) {
        val message = when (route) {
            InstagramRoute.HOME -> R.string.home_unavailable
            InstagramRoute.REELS -> R.string.reels_unavailable
            else -> R.string.link_unavailable
        }
        notify(activity.getString(message))
    }

    private fun openInboxAfterLogin(view: WebView) {
        if (redirectedHome) {
            fail(R.string.redirect_error)
            return
        }
        redirectedHome = true
        view.stopLoading()
        retryUrl = InstagramRoutes.inbox
        loadPage(view, retryUrl)
    }

    private fun handleUnexpectedPage(view: WebView, url: String) {
        if (view === popup) {
            if (url != "about:blank") {
                noticeFor(InstagramRoutes.classify(url))
                view.post { if (popup === view) closePopup() }
            }
            return
        }
        if (view !== main) return
        if (recoveringFrom == url) return
        recoveringFrom = url
        val route = InstagramRoutes.classify(url)
        if (route == InstagramRoute.HOME &&
            (lastPage == null || lastPage?.let(InstagramRoutes::classify) == InstagramRoute.AUTH)
        ) {
            openInboxAfterLogin(view)
        } else {
            view.stopLoading()
            noticeFor(route)
            loading = true
            refreshScreen()
            loadPage(view, lastPage ?: InstagramRoutes.inbox)
        }
    }

    private fun loadPage(view: WebView, url: String) {
        if (InstagramRoutes.isInstagramOrigin(url)) view.loadUrl(url, EnglishLocale.requestHeaders)
        else view.loadUrl(url)
    }

    private fun fail(message: Int) {
        loading = false
        failure = activity.getString(message)
        refreshScreen()
    }

    private fun onVisiblePage(view: WebView, url: String) {
        if (view !== main && view !== popup) return
        if (view === main && failure != null) return
        if (view.url != url || !InstagramRoutes.allowsPage(url)) return
        val browser = view as BrowserView
        if (!browser.filterInstalled && InstagramRoutes.isInstagramOrigin(url)) {
            browser.filterInstalled = true
            view.evaluateJavascript(filter.script(foreground), null)
        }
        if (view === main && failure == null) {
            lastPage = url
            retryUrl = url
            loading = false
            if (InstagramRoutes.classify(url) == InstagramRoute.INSTAGRAM) redirectedHome = false
        }
        updateBackState(view)
    }

    private val pageClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (!request.isForMainFrame) return !InstagramRoutes.allowsFrame(url)
            if (InstagramRoutes.allowsPage(url) || (view === popup && url == "about:blank")) return false
            val route = InstagramRoutes.classify(url)
            val previous = (view.url ?: lastPage)?.let(InstagramRoutes::classify)
            if (view === main && route == InstagramRoute.HOME &&
                (previous == InstagramRoute.AUTH || request.isRedirect)
            ) {
                view.post { if (main === view) openInboxAfterLogin(view) }
            } else {
                noticeFor(route)
                if (view === popup && (view.url == null || view.url == "about:blank")) {
                    view.post { if (popup === view) closePopup() }
                }
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // Also guard top-level form submissions, which skip shouldOverrideUrlLoading.
            if (!request.isForMainFrame) return null
            val url = request.url.toString()
            if (url == "about:blank" || InstagramRoutes.allowsPage(url)) return null
            return WebResourceResponse(
                "text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(byteArrayOf())
            )
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (view !== main && view !== popup) return
            (view as BrowserView).filterInstalled = false
            if (!InstagramRoutes.allowsPage(url)) {
                handleUnexpectedPage(view, url)
                return
            }
            cancelRequests(view)
            if (view === main) {
                recoveringFrom = null
                retryUrl = url
                failure = null
                refreshScreen()
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view !== main && view !== popup) return
            if (!InstagramRoutes.allowsPage(url)) {
                // onPageStarted handles document navigations. This catches same-document history changes.
                if (view.url == url) handleUnexpectedPage(view, url)
                return
            }
            if (view === main) {
                lastPage = url
                retryUrl = url
            }
            updateBackState(view)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            onVisiblePage(view, url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            onVisiblePage(view, url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || !InstagramRoutes.allowsPage(request.url.toString())) return
            if (view === main) fail(R.string.connection_error)
            else if (view === popup) {
                notify(activity.getString(R.string.connection_error))
                view.post { if (popup === view) closePopup() }
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === popup) {
                closePopup(rendererGone = true)
                notify(activity.getString(R.string.renderer_error))
            } else if (view === main) {
                closePopup(refresh = false, rendererGone = true)
                main = null
                mainCanGoBack = false
                releaseView(view as BrowserView, rendererGone = true)
                fail(R.string.renderer_error)
            }
            return true
        }
    }

    private fun cancelRequests(view: WebView, rendererGone: Boolean = false) {
        pendingCapture?.takeIf { it.view === view }?.let {
            pendingCapture = null
            captureDialog?.dismiss()
            captureDialog = null
            if (!rendererGone) it.request.deny()
        }
        pendingUpload?.takeIf { it.view === view }?.let {
            pendingUpload = null
            if (!rendererGone) it.callback.onReceiveValue(null)
        }
    }

    fun onMediaResult(resultCode: Int, data: Intent?) {
        pickerResultPending = false
        val upload = pendingUpload ?: return
        pendingUpload = null
        val selection = if (resultCode == Activity.RESULT_OK && upload.view.url == upload.page) {
            WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        } else null
        val media = selection?.filter { uri ->
            uri.scheme == "content" && runCatching {
                val mime = activity.contentResolver.getType(uri) ?: return@runCatching false
                upload.mimeTypes.any { mime == it || (it.endsWith("/*") && mime.startsWith(it.dropLast(1))) }
            }.getOrDefault(false)
        }.orEmpty()
        upload.callback.onReceiveValue(media.toTypedArray().takeIf { it.isNotEmpty() })
    }

    private fun allowedCapture(capture: Capture): Boolean {
        val page = capture.view.url ?: return false
        return capture.view === (popup ?: main) &&
            capture.page == page && InstagramRoutes.allowsPage(page) &&
            InstagramRoutes.sameInstagramOrigin(capture.request.origin.toString(), page)
    }

    fun onCapturePermissionsResult() {
        permissionResultPending = false
        val capture = pendingCapture ?: return
        pendingCapture = null
        captureDialog = null
        val granted = capture.resources.filterValues(::hasPermission).keys.toTypedArray()
        if (allowedCapture(capture) && granted.isNotEmpty()) capture.request.grant(granted)
        else capture.request.deny()
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    private fun denyCapture(capture: Capture) {
        if (pendingCapture !== capture) return
        pendingCapture = null
        captureDialog = null
        capture.request.deny()
    }

    private fun askForCapture(view: WebView, request: PermissionRequest) {
        val page = view.url
        val resources = request.resources.mapNotNull { resource ->
            when (resource) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> resource to Manifest.permission.RECORD_AUDIO
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> resource to Manifest.permission.CAMERA
                else -> null
            }
        }.toMap()
        if (view !== (popup ?: main) || page == null || resources.isEmpty() ||
            pendingCapture != null || permissionResultPending
        ) {
            request.deny()
            return
        }
        val capture = Capture(view, page, request, resources)
        if (!allowedCapture(capture)) {
            request.deny()
            return
        }
        pendingCapture = capture
        val message = when {
            resources.size == 2 -> R.string.camera_mic_request
            Manifest.permission.CAMERA in resources.values -> R.string.camera_request
            else -> R.string.mic_request
        }
        captureDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.capture_title)
            .setMessage(message)
            .setPositiveButton(R.string.allow) { _, _ ->
                captureDialog = null
                val missing = resources.values.filterNot(::hasPermission).toTypedArray()
                if (!allowedCapture(capture)) denyCapture(capture)
                else if (missing.isEmpty()) onCapturePermissionsResult()
                else {
                    permissionResultPending = true
                    requestCapturePermissions(missing)
                }
            }
            .setNegativeButton(R.string.deny) { _, _ -> denyCapture(capture) }
            .setOnCancelListener { denyCapture(capture) }
            .show()
    }

    private fun createChromeClient(owner: WebView): WebChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || view !== main || popup != null ||
                view.url?.let(InstagramRoutes::allowsPage) != true
            ) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val window = createWebView()
            popup = window
            container.addView(window, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            transport.webView = window
            resultMsg.sendToTarget()
            refreshScreen()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (window === popup) closePopup()
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams
        ): Boolean {
            val page = webView.url
            if (pickerResultPending || page == null || !InstagramRoutes.isInstagramOrigin(page) ||
                !InstagramRoutes.allowsPage(page)
            ) {
                filePathCallback.onReceiveValue(null)
                return true
            }
            val media = listOf("image/*", "video/*", "audio/*")
            val requested = fileChooserParams.acceptTypes.flatMap { it.split(',') }
                .map { it.trim().lowercase() }
                .filter { accept -> media.any { accept.startsWith(it.dropLast(1)) } }
                .distinct()
            val types = requested.ifEmpty { media }
            pendingUpload = Upload(webView, page, filePathCallback, types)
            pickerResultPending = true
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = types.singleOrNull() ?: "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            }
            runCatching { pickMedia(intent) }.onFailure {
                pickerResultPending = false
                pendingUpload = null
                filePathCallback.onReceiveValue(null)
                notify(activity.getString(R.string.picker_unavailable))
            }
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) = askForCapture(owner, request)

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingCapture?.request !== request) return
            pendingCapture = null
            captureDialog?.dismiss()
            captureDialog = null
        }
    }
}

private object CookiePersistence {
    private val pending = AtomicBoolean()

    fun flushAsync(cookies: CookieManager) {
        if (!pending.compareAndSet(false, true)) return
        ForkJoinPool.commonPool().execute {
            try {
                cookies.flush()
            } finally {
                pending.set(false)
            }
        }
    }
}
