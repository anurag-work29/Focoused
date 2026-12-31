package com.focoused.app.security

import java.net.URI
import java.util.Locale

internal enum class InstagramRoute { INSTAGRAM, AUTH, ACCOUNTS_CENTER, HOME, REELS, EXTERNAL }

internal object InstagramRoutes {
    const val inbox = "https://www.instagram.com/direct/inbox/"
    val instagramHosts = setOf("www.instagram.com", "instagram.com", "m.instagram.com")
    const val homePath = "^/+$|^$"
    const val reelsPath = "^/+(?:(?:reels?|[^/]+/reels)(?:/|$))"
    private val home = Regex(homePath)
    private val reels = Regex(reelsPath, RegexOption.IGNORE_CASE)
    private val accountHosts = setOf("accountscenter.instagram.com", "accountscenter.facebook.com")
    private val facebookHosts = setOf("www.facebook.com", "m.facebook.com", "facebook.com")
    const val authenticationPath =
        "^/+(?:(?:accounts/)?(?:login|signup|challenge|checkpoint|consent|two_factor|oauth|onetap|switch|switch_account|password/reset))(?:/|$)"
    private val authPath = Regex(authenticationPath)
    private val facebookAuth = Regex(
        "^/+(?:login(?:\\.php)?|checkpoint|recover|(?:v[0-9.]+/)?dialog/oauth|privacy/consent|security/2fac/setup)(?:/|$)"
    )
    private val ambiguousPath = Regex("%2f|%5c|%25|//", RegexOption.IGNORE_CASE)

    fun classify(url: String): InstagramRoute {
        val uri = httpsUri(url) ?: return InstagramRoute.EXTERNAL
        val host = uri.host.lowercase(Locale.ROOT)
        val path = uri.path
        if (ambiguousPath.containsMatchIn(uri.rawPath.trimEnd('/')) ||
            path.contains('\\') || path.split('/').any { it == "." || it == ".." }
        ) return InstagramRoute.EXTERNAL

        return when {
            host in accountHosts -> InstagramRoute.ACCOUNTS_CENTER
            host in facebookHosts && facebookAuth.containsMatchIn(path) -> InstagramRoute.AUTH
            host !in instagramHosts -> InstagramRoute.EXTERNAL
            home.containsMatchIn(path) -> InstagramRoute.HOME
            reels.containsMatchIn(path) -> InstagramRoute.REELS
            authPath.containsMatchIn(path) -> InstagramRoute.AUTH
            else -> InstagramRoute.INSTAGRAM
        }
    }

    fun allowsPage(url: String): Boolean = when (classify(url)) {
        InstagramRoute.INSTAGRAM, InstagramRoute.AUTH, InstagramRoute.ACCOUNTS_CENTER -> true
        else -> false
    }

    fun isInstagramOrigin(url: String): Boolean =
        httpsUri(url)?.host?.lowercase(Locale.ROOT) in instagramHosts

    fun sameInstagramOrigin(first: String, second: String): Boolean =
        isInstagramOrigin(first) && httpsUri(first)?.host.equals(httpsUri(second)?.host, ignoreCase = true)

    fun allowsFrame(url: String): Boolean = when (classify(url)) {
        InstagramRoute.HOME, InstagramRoute.REELS -> false
        else -> url == "about:blank" || httpsUri(url) != null ||
            (url.startsWith("blob:") && isInstagramOrigin(url.removePrefix("blob:")))
    }

    private fun httpsUri(url: String): URI? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return uri.takeIf {
            it.scheme.equals("https", ignoreCase = true) && it.host != null &&
                it.rawUserInfo == null && (it.port == -1 || it.port == 443)
        }
    }
}
