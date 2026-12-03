package com.configbox.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProxyUriParserTest {

    @Test
    fun parsesVlessWithRealityAndSpacesInFragment() {
        val uri = "vless://11111111-2222-3333-4444-555555555555@hk.example.com:443" +
            "?security=reality&sni=www.cloudflare.com&fp=chrome&pbk=PUBKEY123&sid=abcd&flow=xtls-rprx-vision&type=tcp#香港 Reality 节点 01"
        val node = ProxyUriParser.parse(uri)
        assertEquals("香港 Reality 节点 01", node.name)
        assertEquals("vless", node.type)
        assertEquals("hk.example.com", node.server)
        assertEquals(443, node.port)

        val map = YamlCodec.parseMap(node.rawYaml)
        assertEquals(true, map["tls"])
        assertEquals("www.cloudflare.com", map["servername"])
        assertEquals("chrome", map["client-fingerprint"])
        @Suppress("UNCHECKED_CAST")
        val reality = map["reality-opts"] as Map<String, Any?>
        assertEquals("PUBKEY123", reality["public-key"])
        assertEquals("abcd", reality["short-id"])
    }

    @Test
    fun parsesVlessWebsocketTransportOptions() {
        val uri = "vless://aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee@ws.example.com:443" +
            "?security=tls&type=ws&path=%2Fws%3Fed%3D2048&host=cdn.example.com&alpn=h2,http/1.1#WS Node"
        val node = ProxyUriParser.parse(uri)
        val map = YamlCodec.parseMap(node.rawYaml)
        assertEquals("ws", map["network"])
        @Suppress("UNCHECKED_CAST")
        val wsOpts = map["ws-opts"] as Map<String, Any?>
        assertEquals("/ws?ed=2048", wsOpts["path"])
        @Suppress("UNCHECKED_CAST")
        val headers = wsOpts["headers"] as Map<String, Any?>
        assertEquals("cdn.example.com", headers["Host"])
        assertEquals(listOf("h2", "http/1.1"), map["alpn"])
    }

    @Test
    fun parsesVmessBase64JsonUri() {
        val payload = """
            {"v":"2","ps":"日本 VMess 01","add":"jp.example.com","port":"443","id":"12345678-1234-1234-1234-1234567890ab","aid":"0","scy":"auto","net":"ws","type":"none","host":"cdn.jp.example.com","path":"/vmess","tls":"tls","sni":"sni.jp.example.com"}
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString(payload.toByteArray(Charsets.UTF_8))
        val node = ProxyUriParser.parse("vmess://$encoded")
        assertEquals("日本 VMess 01", node.name)
        assertEquals("vmess", node.type)
        assertEquals("jp.example.com", node.server)
        assertEquals(443, node.port)
        val map = YamlCodec.parseMap(node.rawYaml)
        assertEquals(true, map["tls"])
        assertEquals("ws", map["network"])
        assertEquals("sni.jp.example.com", map["servername"])
    }

    @Test
    fun parsesHysteria2WithObfsAndShadowsocksIPv6() {
        val hy2 = ProxyUriParser.parse("hy2://secretPass@hy2.example.com:8443?sni=hy2.example.com&obfs=salamander&obfs-password=myobfs&insecure=1#HY2 节点")
        assertEquals("HY2 节点", hy2.name)
        val hy2Map = YamlCodec.parseMap(hy2.rawYaml)
        assertEquals("salamander", hy2Map["obfs"])
        assertEquals("myobfs", hy2Map["obfs-password"])
        assertEquals(true, hy2Map["skip-cert-verify"])

        val ssCred = Base64.getUrlEncoder().withoutPadding().encodeToString("aes-256-gcm:myPass".toByteArray())
        val ss = ProxyUriParser.parse("ss://$ssCred@[2001:db8::1]:8388#IPv6 SS 节点")
        assertEquals("IPv6 SS 节点", ss.name)
        assertEquals("2001:db8::1", ss.server)
        assertEquals(8388, ss.port)
        assertTrue(ss.rawYaml.contains("aes-256-gcm"))
    }

    @Test
    fun lenientBatchAndBase64SubscriptionDecodingWork() {
        val raw = """
            # comment line
            trojan://pwd@a.example.com:443#A
            unknownproto://unsupported@b.example.com:443#B
            socks5://u:p@198.51.100.5:1080#C
        """.trimIndent()
        val (nodes, skipped) = ProxyUriParser.parseBatchLenient(raw)
        assertEquals(2, nodes.size)
        assertEquals(1, skipped)
        assertTrue(ProxyUriParser.looksLikeUriList(raw))

        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))
        val decoded = ProxyUriParser.tryDecodeBase64Subscription(b64)
        assertNotNull(decoded)
        assertTrue(ProxyUriParser.looksLikeUriList(decoded!!))
    }

    @Test
    fun parsesModernProtocolsAndRoundTripsAllTwelveSchemes() {
        val vlessXhttp = "vless://11111111-2222-3333-4444-555555555555@xh.example.com:443?security=tls&type=xhttp&path=%2Fxh&host=cdn.xh.example.com&mode=auto&packet-encoding=xudp&encryption=none&allowInsecure=true#VLESS%20XHTTP"
        val vlessHttpUpgrade = "vless://11111111-2222-3333-4444-555555555555@hu.example.com:443?security=tls&type=httpupgrade&path=%2Fhu&host=hu.example.com#VLESS%20HU"
        val ssPlugin = "ss://${Base64.getUrlEncoder().withoutPadding().encodeToString("aes-128-gcm:pass".toByteArray())}@ss.example.com:443?plugin=obfs-local%3Bobfs%3Dtls%3Bobfs-host%3Dcdn.ss.example#SS%20Plugin"
        val ssrPayload = "ssr.example.com:8388:auth_aes128_md5:aes-128-ctr:tls1.2_ticket_auth:${Base64.getUrlEncoder().withoutPadding().encodeToString("ssrpass".toByteArray())}/?obfsparam=${Base64.getUrlEncoder().withoutPadding().encodeToString("cdn.ssr.example".toByteArray())}&remarks=${Base64.getUrlEncoder().withoutPadding().encodeToString("SSR 节点".toByteArray())}"
        val ssr = "ssr://${Base64.getUrlEncoder().withoutPadding().encodeToString(ssrPayload.toByteArray())}"
        val hy2Full = "hy2://hy2pass@hy2.example.com:443?sni=hy2.example.com&mport=20000-30000&upmbps=50&downmbps=200&pinSHA256=deadbeef&allowInsecure=true#HY2%20Full"
        val hy1 = "hysteria://hy1.example.com:443?protocol=udp&auth=hy1auth&peer=hy1.example.com&upmbps=50&downmbps=100&obfs=xplus&obfsParam=opwd&insecure=1#HY1"
        val tuic = "tuic://11111111-2222-3333-4444-555555555555:tuicpass@tuic.example.com:8443?congestion_control=bbr&udp_relay_mode=native&alpn=h3&sni=tuic.example.com&disable_sni=1&reduce_rtt=1&allow_insecure=1#TUIC"
        val anytls = "anytls://anypass@any.example.com:443?sni=any.example.com&fp=chrome&alpn=h2,http/1.1&insecure=true#AnyTLS"
        val wg = "wireguard://privKey123@wg.example.com:51820?publickey=pubKey456&presharedkey=psk789&address=10.0.0.2/32,fd00::2/128&mtu=1420&reserved=1,2,3#WG"
        val trojan = "trojan://tpass@t.example.com:443?sni=t.example.com&type=ws&path=%2Fws&host=t.example.com&allowInsecure=true#Trojan"
        val socks = "socks5://user:pass@198.51.100.10:1080#Socks5"
        val httpsProxy = "https://user:pass@http.example.com:443#HTTPS"
        val vmessJson = """{"v":"2","ps":"","add":"vm.example.com","port":"443","id":"11111111-2222-3333-4444-555555555555","aid":"0","scy":"auto","net":"ws","type":"none","host":"vm.example.com","path":"/vm","tls":"tls"}"""
        val vmessFrag = "vmess://${Base64.getEncoder().encodeToString(vmessJson.toByteArray())}#VMess%20Frag"

        val parsedXhttp = ProxyUriParser.parse(vlessXhttp)
        val xhttpMap = YamlCodec.parseMap(parsedXhttp.rawYaml)
        assertEquals("xhttp", xhttpMap["network"])
        assertEquals("xudp", xhttpMap["packet-encoding"])
        assertEquals(true, xhttpMap["skip-cert-verify"])

        val parsedHu = ProxyUriParser.parse(vlessHttpUpgrade)
        @Suppress("UNCHECKED_CAST")
        val huWsOpts = YamlCodec.parseMap(parsedHu.rawYaml)["ws-opts"] as Map<String, Any?>
        assertEquals(true, huWsOpts["v2ray-http-upgrade"])

        val parsedSs = ProxyUriParser.parse(ssPlugin)
        val ssMap = YamlCodec.parseMap(parsedSs.rawYaml)
        assertEquals("obfs", ssMap["plugin"])

        val parsedHy2 = ProxyUriParser.parse(hy2Full)
        val hy2Map = YamlCodec.parseMap(parsedHy2.rawYaml)
        assertEquals("20000-30000", hy2Map["ports"])
        assertEquals("50 Mbps", hy2Map["up"])
        assertEquals("200 Mbps", hy2Map["down"])
        assertEquals("deadbeef", hy2Map["fingerprint"])

        val parsedVmess = ProxyUriParser.parse(vmessFrag)
        assertEquals("VMess Frag", parsedVmess.name)

        val allUris = listOf(
            vlessXhttp, vlessHttpUpgrade, ssPlugin, ssr, hy2Full, hy1, tuic, anytls, wg, trojan, socks, httpsProxy, vmessFrag
        )
        val parsedNodes = allUris.map { ProxyUriParser.parse(it) }
        val exportedUris = ProxyUriParser.nodesToUriList(parsedNodes)
        assertEquals(parsedNodes.size, exportedUris.size)

        for (i in parsedNodes.indices) {
            val orig = parsedNodes[i]
            val reparsed = ProxyUriParser.parse(exportedUris[i])
            assertEquals("Roundtrip name mismatch for ${orig.type}", orig.name, reparsed.name)
            assertEquals("Roundtrip type mismatch for ${orig.type}", orig.type, reparsed.type)
            assertEquals("Roundtrip server mismatch for ${orig.type}", orig.server, reparsed.server)
            assertEquals("Roundtrip port mismatch for ${orig.type}", orig.port, reparsed.port)
        }
    }
}
