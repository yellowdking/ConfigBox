package com.configbox.app.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class NodeNetworkToolsTest {

    @Test
    fun detectsIpv4Ipv6AndDomainAccurately() {
        assertTrue(NodeNetworkTools.isIpAddress("1.1.1.1"))
        assertTrue(NodeNetworkTools.isIpAddress("198.51.100.25"))
        assertTrue(NodeNetworkTools.isIpAddress("2001:db8::1"))
        assertTrue(NodeNetworkTools.isIpAddress("[2001:db8::1]"))
        assertTrue(NodeNetworkTools.isIpAddress("::1"))

        assertFalse(NodeNetworkTools.isIpAddress("hk01.example.com"))
        assertFalse(NodeNetworkTools.isIpAddress("999.1.1.1"))
        assertFalse(NodeNetworkTools.isIpAddress("foo:bar:baz"))
        assertFalse(NodeNetworkTools.isIpAddress(""))
    }

    @Test
    fun measuresTcpLatencyAgainstLocalSocketAndResolvesLoopback() = runBlocking {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        try {
            val port = server.localPort
            val res = NodeNetworkTools.testTcpLatency("127.0.0.1", port, timeoutMs = 2000)
            assertNotNull(res.latencyMs)
            assertTrue(res.latencyMs!! >= 1L)
            assertEquals("127.0.0.1", res.resolvedIp)
            assertNull(res.error)

            val ips = NodeNetworkTools.resolveDomainIps("127.0.0.1")
            assertEquals(listOf("127.0.0.1"), ips)
        } finally {
            server.close()
        }

        val bad = NodeNetworkTools.testTcpLatency("", 0)
        assertNull(bad.latencyMs)
        assertNotNull(bad.error)
    }

    @Test
    fun rejectsFakeIpLoopbackLinkLocalUnspecifiedAndIpv4MappedFakeIp() = runBlocking {
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("198.18.0.1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("198.19.255.254"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("127.0.0.1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("0.0.0.0"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("0.0.0.1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("169.254.10.20"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("224.0.0.1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("255.255.255.255"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("::1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("::"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("fc00::1234"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("fe80::1"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("::ffff:198.18.0.8"))
        assertTrue(NodeNetworkTools.isRejectedResolvedIp("not-an-ip"))

        assertFalse(NodeNetworkTools.isRejectedResolvedIp("1.1.1.1"))
        assertFalse(NodeNetworkTools.isRejectedResolvedIp("198.20.1.1"))
        assertFalse(NodeNetworkTools.isRejectedResolvedIp("2606:4700:4700::1111"))

        val fakeLatency = NodeNetworkTools.testTcpLatency("198.18.0.1", 443)
        assertNull(fakeLatency.latencyMs)
        assertNotNull(fakeLatency.error)

        val fakeResolve = runCatching { NodeNetworkTools.resolveDomainIps("198.18.0.1") }
        assertTrue(fakeResolve.isFailure)
    }
}
