package com.focoused.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramRoutesTest {
    @Test
    fun leavesInstagramFeaturesAndOrdinaryPostsAvailable() {
        listOf(
            InstagramRoutes.inbox, "/direct/t/123/", "/direct/requests/",
            "/explore/", "/explore/search/", "/stories/someone/123/", "/stories/highlights/123/",
            "/someone/", "/someone/followers/", "/p/abc/", "/tv/abc/",
            "/accounts/edit/", "/accounts/activity/", "/accounts/switch/",
            "/accounts/login/?next=%2Fdirect%2Finbox%2F", "/accounts/login/two_factor/",
            "/accounts/password/reset/", "/challenge/", "/checkpoint/", "/consent/",
            "/oauth/authorize/", "/reelkeeper/", "/profile/reels_archive/"
        ).forEach { path ->
            val url = if (path.startsWith("https:")) path else "https://www.instagram.com$path"
            assertTrue(url, InstagramRoutes.allowsPage(url))
        }
    }

    @Test
    fun blocksHomeAndReelsAcrossOfficialInstagramHosts() {
        listOf(
            "https://www.instagram.com", "https://www.instagram.com/?from=login",
            "https://m.instagram.com/#feed", "https://instagram.com///"
        ).forEach { assertEquals(it, InstagramRoute.HOME, InstagramRoutes.classify(it)) }
        listOf(
            "https://www.instagram.com/reels/", "https://www.instagram.com/reel/abc/",
            "https://instagram.com/reels/audio/123/", "https://m.instagram.com/creator/reels/",
            "https://m.instagram.com/ReElS/", "https://www.instagram.com/%72eels/"
        ).forEach { assertEquals(it, InstagramRoute.REELS, InstagramRoutes.classify(it)) }
    }

    @Test
    fun retainsAccountCenterAndVerifiesCaptureOrigins() {
        listOf(
            "https://accountscenter.instagram.com/password_and_security/",
            "https://accountscenter.facebook.com/password_and_security/",
            "https://www.facebook.com/dialog/oauth",
            "https://www.facebook.com/v22.0/dialog/oauth",
            "https://www.facebook.com/login.php"
        ).forEach { assertTrue(it, InstagramRoutes.allowsPage(it)) }
        assertEquals(InstagramRoute.AUTH, InstagramRoutes.classify("https://www.instagram.com/accounts/login/"))
        assertEquals(InstagramRoute.INSTAGRAM, InstagramRoutes.classify("https://www.instagram.com/accounts/edit/"))
        assertTrue(InstagramRoutes.sameInstagramOrigin("https://WWW.instagram.com:443", InstagramRoutes.inbox))
        assertFalse(InstagramRoutes.sameInstagramOrigin("https://instagram.com", InstagramRoutes.inbox))
        assertFalse(InstagramRoutes.sameInstagramOrigin("https://www.instagram.com:444", InstagramRoutes.inbox))
        assertFalse(InstagramRoutes.sameInstagramOrigin("https://accountscenter.instagram.com", InstagramRoutes.inbox))
    }

    @Test
    fun rejectsUntrustedAndAmbiguousTopLevelRoutes() {
        listOf(
            "http://www.instagram.com/direct/inbox/",
            "https://www.instagram.com.evil.example/direct/inbox/",
            "https://evil.example@www.instagram.com/direct/inbox/",
            "https://www.instagram.com@evil.example/direct/inbox/",
            "https://www.instagram.com:444/direct/inbox/",
            "https://www.instagram.com/direct/../reels/",
            "https://www.instagram.com/direct/%2e%2e/reels/",
            "https://www.instagram.com/direct/%2F..%2Freels/",
            "https://www.instagram.com/direct/%5c..%5creels/",
            "https://www.instagram.com/direct/%252f..%252freels/",
            "https://www.instagram.com/direct//reels/",
            "https://www.facebook.com/",
            "https://www.facebook.com/watch/",
            "intent://www.instagram.com/direct/inbox/",
            "file:///direct/inbox/",
            "about:blank",
            "https://www.instagram.com/direct/%"
        ).forEach { assertFalse(it, InstagramRoutes.allowsPage(it)) }
    }

    @Test
    fun allowsSecureEmbeddedFeaturesWithoutOpeningTheirOriginsAsTopLevelPages() {
        val verification = "https://www.google.com/recaptcha/api2/anchor"
        val embeddedMedia = "https://media.giphy.com/media/example/giphy.gif"
        listOf(verification, embeddedMedia).forEach {
            assertTrue(InstagramRoutes.allowsFrame(it))
            assertFalse(InstagramRoutes.allowsPage(it))
        }
        assertFalse(InstagramRoutes.allowsFrame("https://www.instagram.com/reel/abc/"))
        assertFalse(InstagramRoutes.allowsFrame("file:///data/private"))
    }
}
