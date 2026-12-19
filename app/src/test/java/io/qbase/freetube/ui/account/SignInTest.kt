package io.qbase.freetube.ui.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInTest {
    @Test
    fun `only https Google and YouTube pages are allowed`() {
        assertTrue(SignIn.isAllowedUrl(SignIn.START_URL))
        assertTrue(SignIn.isAllowedUrl("https://accounts.google.com/v3/signin/challenge/pwd"))
        assertTrue(SignIn.isAllowedUrl("https://accounts.google.co.uk/CheckCookie"))
        assertTrue(SignIn.isAllowedUrl("https://myaccount.google.com/"))
        assertTrue(SignIn.isAllowedUrl("https://m.youtube.com/"))
        assertTrue(SignIn.isAllowedUrl("https://consent.youtube.com/m"))
        assertFalse(SignIn.isAllowedUrl("http://accounts.google.com/"))
        assertFalse(SignIn.isAllowedUrl("https://google.com.evil.net/"))
        assertFalse(SignIn.isAllowedUrl("https://evilgoogle.com/"))
        assertFalse(SignIn.isAllowedUrl("https://notyoutube.com/"))
        assertFalse(SignIn.isAllowedUrl("javascript:alert(1)"))
        assertFalse(SignIn.isAllowedUrl("intent://x#Intent;end"))
    }

    @Test
    fun `back on YouTube after the sign-in redirect`() {
        assertTrue(SignIn.isBackOnYoutube("https://m.youtube.com/"))
        assertTrue(SignIn.isBackOnYoutube("https://www.youtube.com/?app=m"))
        assertFalse(SignIn.isBackOnYoutube("https://www.youtube.com/signin?action_handle_signin=true"))
        assertFalse(SignIn.isBackOnYoutube("https://accounts.google.com/ServiceLogin"))
    }

    @Test
    fun `browser user agent drops the WebView markers`() {
        val webView = "Mozilla/5.0 (Linux; Android 17; sdk_gphone64_x86_64 Build/CP2A; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.34 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Linux; Android 17; sdk_gphone64_x86_64 Build/CP2A) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/143.0.7499.34 Mobile Safari/537.36",
            SignIn.browserUserAgent(webView),
        )
    }
}
