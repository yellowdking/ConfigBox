package com.configbox.app.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URL

class LocalSubServerTest {

    @Test
    fun servesGetHeadAnd404Cleanly() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = LocalSubServer(port = 0) { profileId ->
            if (profileId == "demo1") {
                "香港配置" to "mixed-port: 7890\n"
            } else {
                null
            }
        }
        try {
            val port = server.start(scope).getOrThrow()
            assertTrue(port > 0)

            // GET valid profile
            val getConn = (URL("http://127.0.0.1:$port/sub/demo1.yaml").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, getConn.responseCode)
            val body = getConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertEquals("mixed-port: 7890\n", body)
            val cd = getConn.getHeaderField("Content-Disposition")
            assertTrue(cd.contains("filename*=UTF-8''"))
            getConn.disconnect()

            // HEAD valid profile
            val headConn = (URL("http://127.0.0.1:$port/sub/demo1.yaml").openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, headConn.responseCode)
            assertEquals("mixed-port: 7890\n".toByteArray(Charsets.UTF_8).size, headConn.contentLength)
            headConn.disconnect()

            // GET unknown profile -> 404
            val notFoundConn = (URL("http://127.0.0.1:$port/sub/missing.yaml").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(404, notFoundConn.responseCode)
            notFoundConn.disconnect()

            // Alias / Unicode path support
            val unicodeServer = LocalSubServer(port = 0) { key ->
                if (key == "主力.main") "主力配置" to "mixed-port: 7890\n" else null
            }
            val uPort = unicodeServer.start(scope).getOrThrow()
            try {
                val uConn = (URL("http://127.0.0.1:$uPort/sub/%E4%B8%BB%E5%8A%9B.main.yaml").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3000
                    readTimeout = 3000
                }
                assertEquals(200, uConn.responseCode)
                assertEquals("mixed-port: 7890\n", uConn.inputStream.bufferedReader(Charsets.UTF_8).readText())
                uConn.disconnect()
            } finally {
                unicodeServer.stop()
            }
        } finally {
            server.stop()
            scope.cancel()
        }
    }

    @Test
    fun servesActiveSnapshotWithHeadersAndAutoFallbacksWhenPortOccupied() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val blocker = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 18080), 4)
        }
        val server = LocalSubServer(port = 18080)
        try {
            val bound = server.start(scope).getOrThrow()
            assertTrue("Expected fallback port > 18080, got $bound", bound in 18081..18095)
            assertEquals(bound, server.boundPort)
            assertTrue(server.isRunning)

            server.updateActiveSnapshot(
                profileId = "p1",
                profileName = "主力配置",
                yamlContent = "mixed-port: 7890\nproxies: []\n",
                subscriptionUserinfo = "upload=100; download=200; total=1000; expire=1900000000"
            )

            for (path in listOf("/sub/active", "/sub/active.yaml", "/sub/p1", "/sub/p1.yaml")) {
                val conn = (URL("http://127.0.0.1:$bound$path").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3000
                    readTimeout = 3000
                }
                assertEquals(200, conn.responseCode)
                assertEquals("mixed-port: 7890\nproxies: []\n", conn.inputStream.bufferedReader(Charsets.UTF_8).readText())
                assertTrue(!conn.getHeaderField("Profile-Title").isNullOrBlank())
                assertEquals(
                    "upload=100; download=200; total=1000; expire=1900000000",
                    conn.getHeaderField("Subscription-Userinfo")
                )
                conn.disconnect()
            }

            server.stop()
            assertFalse(server.isRunning)
        } finally {
            server.stop()
            runCatching { blocker.close() }
            scope.cancel()
        }
    }
}
