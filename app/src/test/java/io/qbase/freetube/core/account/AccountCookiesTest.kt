package io.qbase.freetube.core.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountCookiesTest {
    private val origin = AccountCookies.ORIGIN

    @Test
    fun `hash matches SHA-1 of timestamp, SAPISID and origin`() {
        // sha1("1700000000 abc123 https://www.youtube.com")
        assertEquals(
            "1700000000_9e5071f149fc514366f78b22d1a169786d40ed32",
            AccountCookies.hash("abc123", origin, 1_700_000_000),
        )
    }

    @Test
    fun `jar without a login is not kept`() {
        assertNull(AccountCookies.fromJar(null))
        assertNull(AccountCookies.fromJar("VISITOR_INFO1_LIVE=x; PREF=f6=40000000"))
    }

    @Test
    fun `jar with a login is kept whole`() {
        val jar = "PREF=a; SAPISID=abc123; SID=s; __Secure-3PAPISID=abc123"
        assertEquals(jar, AccountCookies.fromJar(jar))
        assertEquals("__Secure-3PAPISID=z", AccountCookies.fromJar("__Secure-3PAPISID=z"))
    }

    @Test
    fun `authorization sends one hash per API-SID cookie`() {
        val cookies = "SAPISID=abc123; __Secure-1PAPISID=abc123; __Secure-3PAPISID=abc123; SID=s"
        val hash = AccountCookies.hash("abc123", origin, 1_700_000_000)
        assertEquals(
            "SAPISIDHASH $hash SAPISID1PHASH $hash SAPISID3PHASH $hash",
            AccountCookies.authorization(cookies, origin, 1_700_000_000),
        )
    }

    @Test
    fun `authorization falls back to the third-party cookie`() {
        val hash = AccountCookies.hash("z", origin, 1)
        assertEquals("SAPISIDHASH $hash SAPISID3PHASH $hash", AccountCookies.authorization("__Secure-3PAPISID=z", origin, 1))
        assertNull(AccountCookies.authorization("SID=s", origin, 1))
    }
}
