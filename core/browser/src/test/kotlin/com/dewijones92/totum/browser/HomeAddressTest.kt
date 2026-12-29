package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress

class HomeAddressTest {
    @Test
    fun `an address inside a home is home, however it is written`() {
        val home = listOf(
            "192.168.1.1", "10.0.2.2", "172.16.0.1", "172.31.255.254", "127.0.0.1", "169.254.169.254", "100.64.0.1",
            "0.0.0.0", "224.0.0.251", "255.255.255.255", "198.18.0.1",
            "2130706433", "0x7f000001", "0177.0.0.1", "0x7f.1", "127.1", "192.168.257", "１９２.１６８.１.１",
            "192。168。1。1",
            "[::1]", "[::]", "[fe80::1]", "[fd00::1]", "[fc00::1]", "[ff02::fb]", "[::ffff:192.168.1.1]",
            "[64:ff9b::a00:1]",
            "[2002:c0a8:101::1]", "[2001::1]", "[2001:db8::1]",
            "localhost", "LOCALHOST.", "router", "nas.local", "tv.lan", "pi.home", "pi.home.arpa", "box.internal",
            "app.localhost", "", null,
        )
        assertEquals(emptyList<String?>(), home.filterNot(HomeAddress::isHome))
    }

    @Test
    fun `an address on the internet is not home`() {
        val away = listOf(
            "news.example", "www.news.example.", "93.184.215.14", "8.8.8.8", "172.32.0.1", "172.15.0.1", "100.128.0.1",
            "192.169.0.1", "11.0.0.1", "[2606:4700::1111]", "[2a00:1450:4009::200e]", "localhost.example",
            "local.example", "[64:ff9b::808:808]",
        )
        assertEquals(emptyList<String>(), away.filter(HomeAddress::isHome))
    }

    @Test
    fun `what a name turned out to be is judged like an address that is written out`() {
        val found = mapOf(
            "192.168.1.1" to true, "127.0.0.1" to true, "::1" to true, "fd00::1" to true, "64:ff9b::a00:1" to true,
            "8.8.8.8" to false, "2606:4700::1111" to false, "64:ff9b::808:808" to false,
        )
        assertEquals(found, found.mapValues { (address, _) -> HomeAddress.isHome(InetAddress.getByName(address)) })
    }
}
