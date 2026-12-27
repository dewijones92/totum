package com.dewijones92.totum.common

import com.dewijones92.totum.common.testing.TestPorts
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket

class TestPortsTest {

    @Test
    fun `a port for a test is never one the system gives to somebody who asks for any port`() {
        val given = File("/proc/sys/net/ipv4/ip_local_port_range")
        assumeTrue("this system does not say which ports it gives", given.exists())

        val lowest = given.readText().trim().split(Regex("\\s+")).first().toInt()

        assertTrue("$lowest is not above ${TestPorts.LAST}", TestPorts.LAST < lowest)
        assertTrue(TestPorts.free() <= TestPorts.LAST)
    }

    @Test
    fun `two in a row are two ports, and one that is taken is passed over`() {
        val first = TestPorts.free()
        val second = TestPorts.free()

        assertNotEquals(first, second)
        ServerSocket(TestPorts.free()).use { taken ->
            repeat(3) { assertNotEquals(taken.localPort, TestPorts.free()) }
        }
    }
}
