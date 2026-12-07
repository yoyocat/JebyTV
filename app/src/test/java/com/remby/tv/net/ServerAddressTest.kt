package com.remby.tv.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerAddressTest {

    @Test
    fun `bare lan address gets http so home servers do not fail on tls`() {
        assertEquals("http://192.168.1.10:8096", ServerAddress.normalize("192.168.1.10:8096"))
        assertEquals("http://10.0.0.5:8096", ServerAddress.normalize("10.0.0.5:8096"))
        assertEquals("http://172.20.1.5", ServerAddress.normalize("172.20.1.5"))
        assertEquals("http://localhost:8096", ServerAddress.normalize("localhost:8096"))
    }

    @Test
    fun `bare public address gets https`() {
        assertEquals("https://emby.example.com", ServerAddress.normalize("emby.example.com"))
        assertEquals("https://172.32.1.5", ServerAddress.normalize("172.32.1.5"))
    }

    @Test
    fun `explicit scheme is left alone`() {
        assertEquals("http://emby.example.com", ServerAddress.normalize("http://emby.example.com"))
        assertEquals("https://192.168.1.10:8096", ServerAddress.normalize("https://192.168.1.10:8096"))
    }

    @Test
    fun `trailing slash and stray spaces are dropped`() {
        assertEquals("http://192.168.1.10:8096", ServerAddress.normalize("  192.168.1.10:8096/  "))
        assertEquals("", ServerAddress.normalize("   "))
    }

    @Test
    fun `private host detection covers the rfc1918 ranges`() {
        assertTrue(ServerAddress.isPrivateHost("192.168.31.7"))
        assertTrue(ServerAddress.isPrivateHost("10.1.2.3"))
        assertTrue(ServerAddress.isPrivateHost("172.16.0.1"))
        assertTrue(ServerAddress.isPrivateHost("172.31.255.254"))
        assertFalse(ServerAddress.isPrivateHost("172.15.0.1"))
        assertFalse(ServerAddress.isPrivateHost("172.32.0.1"))
        assertFalse(ServerAddress.isPrivateHost("8.8.8.8"))
    }
}
