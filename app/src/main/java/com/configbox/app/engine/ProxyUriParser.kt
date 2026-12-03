package com.configbox.app.engine

import com.configbox.app.model.NodeSource
import com.configbox.app.model.ProxyNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * Parses and exports single-node proxy URIs across Clash/Mihomo protocols:
 * `socks5://`, `http(s)://`, `ss://`, `ssr://`, `trojan://`, `vless://`, `vmess://`,
 * `hysteria2://`/`hy2://`, `hysteria://`, `tuic://`, `anytls://`, `wireguard://`.
 */
object ProxyUriParser {

    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val SUPPORTED_SCHEMES = setOf(
        "socks5", "socks", "http", "https", "trojan", "vless", "vmess",
        "hysteria2", "hy2", "hysteria", "hy", "tuic", "anytls", "wireguard", "wg",
        "ss", "ssr"
    )
    private val BASE64_REGEX = Regex("^[A-Za-z0-9+/=_-]+$")

    private data class ParsedAuthorityUri(
        val server: String,
        val port: Int,
        val rawUserInfo: String?,
        val query: Map<String, String>,
        val fragment: String?
    )

    fun parse(rawUri: String): ProxyNode {
        val trimmed = rawUri.trim()
        if (!trimmed.contains("://")) {
            throw IllegalArgumentException("URI 格式错误，缺少协议头（如 vless://、trojan://、ss://、vmess://）")
        }
        val scheme = trimmed.substringBefore("://").lowercase()
        return when (scheme) {
            "socks5", "socks" -> parseSocksOrHttp(trimmed, "socks5")
            "http", "https" -> parseSocksOrHttp(trimmed, "http")
            "trojan" -> parseTrojan(trimmed)
            "vless" -> parseVless(trimmed)
            "vmess" -> parseVmess(trimmed)
            "hysteria2", "hy2" -> parseHysteria2(trimmed)
            "hysteria", "hy" -> parseHysteria1(trimmed)
            "tuic" -> parseTuic(trimmed)
            "anytls" -> parseAnyTls(trimmed)
            "wireguard", "wg" -> parseWireGuard(trimmed)
            "ss" -> parseShadowsocks(trimmed)
            "ssr" -> parseShadowsocksR(trimmed)
            else -> throw IllegalArgumentException("暂不支持该协议 URI：$scheme，请改用 YAML 手动导入")
        }
    }

    /**
     * Parses multiple newline-separated proxy URIs strictly, skipping blank lines.
     */
    fun parseBatch(rawText: String): List<ProxyNode> {
        return rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { parse(it) }
            .toList()
    }

    /**
     * Parses multiple newline-separated proxy URIs leniently (ideal for remote subscriptions),
     * returning `(parsedNodes, skippedLineCount)`.
     */
    fun parseBatchLenient(rawText: String): Pair<List<ProxyNode>, Int> {
        val nodes = mutableListOf<ProxyNode>()
        var skipped = 0
        for (rawLine in rawText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parsed = runCatching { parse(line) }.getOrNull()
            if (parsed != null) {
                nodes.add(parsed)
            } else {
                skipped++
            }
        }
        return nodes to skipped
    }

    /**
     * Checks whether [text] contains at least one line starting with a known proxy URI scheme.
     */
    fun looksLikeUriList(text: String): Boolean {
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .any { line ->
                val idx = line.indexOf("://")
                idx > 0 && line.substring(0, idx).lowercase() in SUPPORTED_SCHEMES
            }
    }

    /**
     * Attempts to Base64-decode a remote subscription payload (standard or URL-safe Base64,
     * with or without padding/line wraps). Returns `null` if the payload is not valid Base64.
     */
    fun tryDecodeBase64Subscription(rawText: String): String? {
        val compact = rawText.removePrefix("\uFEFF").replace(Regex("\\s+"), "")
        if (compact.length < 12) return null
        if (!BASE64_REGEX.matches(compact)) return null
        return runCatching {
            val decoded = decodeBase64(compact)
            if (decoded.isBlank()) null else decoded
        }.getOrNull()
    }

    /**
     * Exports a [ProxyNode] back to a shareable proxy URI string, or `null` if unsupported.
     */
    fun nodeToUri(node: ProxyNode): String? {
        val map = runCatching { YamlCodec.parseMap(node.rawYaml) }.getOrDefault(linkedMapOf())
        val name = (map["name"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: node.name).trim()
        val type = (map["type"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: node.type).lowercase()
        val server = (map["server"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: node.server).trim()
        val port = map["port"]?.toString()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: node.port
        if (server.isEmpty() || port !in 1..65535) return null

        val hostPort = formatHostPort(server, port)
        val frag = "#${urlEncode(name)}"

        return when (type) {
            "ss" -> exportShadowsocks(map, hostPort, frag)
            "ssr" -> exportShadowsocksR(map, name, server, port)
            "vmess" -> exportVmess(map, name, server, port)
            "vless" -> exportVless(map, hostPort, frag)
            "trojan" -> exportTrojan(map, hostPort, frag)
            "hysteria2", "hy2" -> exportHysteria2(map, hostPort, frag)
            "hysteria", "hy" -> exportHysteria1(map, hostPort, frag)
            "tuic" -> exportTuic(map, hostPort, frag)
            "anytls" -> exportAnyTls(map, hostPort, frag)
            "socks5", "socks" -> exportSocksOrHttp(map, "socks5", hostPort, frag)
            "http", "https" -> {
                val tls = map["tls"]?.toString()?.toBooleanStrictOrNull() == true
                exportSocksOrHttp(map, if (tls || type == "https") "https" else "http", hostPort, frag)
            }
            "wireguard", "wg" -> exportWireGuard(map, hostPort, frag)
            else -> null
        }
    }

    fun nodesToUriList(nodes: List<ProxyNode>): List<String> =
        nodes.mapNotNull { nodeToUri(it) }

    private fun parseAuthorityUri(raw: String, defaultPort: Int): ParsedAuthorityUri {
        val (mainPart, fragment) = splitFragment(raw)
        val schemeIdx = mainPart.indexOf("://")
        if (schemeIdx < 0) throw IllegalArgumentException("URI 缺少协议头")
        val rest = mainPart.substring(schemeIdx + 3)
        val qIdx = rest.indexOf('?')
        val beforeQuery = if (qIdx >= 0) rest.substring(0, qIdx) else rest
        val rawQuery = if (qIdx >= 0) rest.substring(qIdx + 1) else null
        val slashIdx = beforeQuery.indexOf('/')
        val authority = (if (slashIdx >= 0) beforeQuery.substring(0, slashIdx) else beforeQuery).trim()
        if (authority.isEmpty()) throw IllegalArgumentException("缺少服务器地址")

        val atIdx = authority.lastIndexOf('@')
        val rawUserInfo = if (atIdx >= 0) authority.substring(0, atIdx) else null
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        val (server, port) = splitHostPortStrict(hostPort, defaultPort)
        if (server.isBlank()) throw IllegalArgumentException("缺少服务器地址")

        return ParsedAuthorityUri(
            server = server,
            port = port,
            rawUserInfo = rawUserInfo,
            query = parseQuery(rawQuery),
            fragment = fragment
        )
    }

    private fun parseSocksOrHttp(raw: String, type: String): ProxyNode {
        val isHttps = raw.startsWith("https://", ignoreCase = true)
        val defaultPort = when {
            type == "socks5" -> 1080
            isHttps -> 443
            else -> 8080
        }
        val parsed = parseAuthorityUri(raw, defaultPort)
        val name = parsed.fragment ?: "$type-${parsed.server}:${parsed.port}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to type,
            "server" to parsed.server,
            "port" to parsed.port,
            "udp" to true
        )
        val userInfo = parsed.rawUserInfo
        if (!userInfo.isNullOrBlank()) {
            val parts = userInfo.split(":", limit = 2)
            map["username"] = urlDecode(parts[0])
            if (parts.size > 1) map["password"] = urlDecode(parts[1])
        }
        if (isHttps || isTruthyFlag(parsed.query["tls"])) {
            map["tls"] = true
        }
        parsed.query["sni"]?.takeIf { it.isNotBlank() }?.let { map["sni"] = it }
        if (isTruthyFlag(parsed.query["allowInsecure"]) || isTruthyFlag(parsed.query["insecure"])) {
            map["skip-cert-verify"] = true
        }
        return buildCustomNode(name, type, parsed.server, parsed.port, map)
    }

    private fun parseTrojan(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 443)
        val password = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "trojan-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "trojan",
            "server" to parsed.server,
            "port" to parsed.port,
            "password" to password,
            "udp" to true
        )
        query["sni"]?.takeIf { it.isNotBlank() }?.let { map["sni"] = it }
        query["fp"]?.takeIf { it.isNotBlank() }?.let { map["client-fingerprint"] = it }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        if (isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["insecure"]) || isTruthyFlag(query["allow_insecure"])) {
            map["skip-cert-verify"] = true
        }
        applyTransportOptions(map, query)
        return buildCustomNode(name, "trojan", parsed.server, parsed.port, map)
    }

    private fun parseVless(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 443)
        val uuid = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "vless-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "vless",
            "server" to parsed.server,
            "port" to parsed.port,
            "uuid" to uuid,
            "udp" to true
        )
        val security = query["security"].orEmpty().lowercase()
        if (security == "tls" || security == "reality") {
            map["tls"] = true
        }
        query["sni"]?.takeIf { it.isNotBlank() }?.let { map["servername"] = it }
        query["flow"]?.takeIf { it.isNotBlank() }?.let { map["flow"] = it }
        query["fp"]?.takeIf { it.isNotBlank() }?.let { map["client-fingerprint"] = it }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        if (isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["insecure"]) || isTruthyFlag(query["allow_insecure"])) {
            map["skip-cert-verify"] = true
        }
        val packetEncoding = (query["packet-encoding"] ?: query["packetEncoding"])?.takeIf { it.isNotBlank() }
        if (packetEncoding != null) {
            map["packet-encoding"] = packetEncoding
        }
        query["encryption"]?.takeIf { it.isNotBlank() }?.let { map["encryption"] = it }
        if (security == "reality") {
            val reality = linkedMapOf<String, Any?>()
            query["pbk"]?.takeIf { it.isNotBlank() }?.let { reality["public-key"] = it }
            query["sid"]?.let { reality["short-id"] = it }
            if (reality.isNotEmpty()) map["reality-opts"] = reality
        }
        applyTransportOptions(map, query)
        return buildCustomNode(name, "vless", parsed.server, parsed.port, map)
    }

    private fun parseVmess(raw: String): ProxyNode {
        val (mainPart, fragment) = splitFragment(raw)
        val encoded = mainPart.substringAfter("vmess://").trim()
        val jsonText = decodeBase64(encoded)
        val obj = lenientJson.parseToJsonElement(jsonText) as? JsonObject
            ?: throw IllegalArgumentException("VMess Base64 JSON 格式无效")

        fun str(key: String): String =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        val server = stripIPv6Brackets(str("add"))
            ?: throw IllegalArgumentException("VMess 缺少服务器地址 (add)")
        val port = (obj["port"] as? JsonPrimitive)?.intOrNull
            ?: str("port").toIntOrNull()?.takeIf { it > 0 }
            ?: 443
        val uuid = str("id")
        if (uuid.isBlank()) throw IllegalArgumentException("VMess 缺少 UUID (id)")
        val aid = (obj["aid"] as? JsonPrimitive)?.intOrNull ?: str("aid").toIntOrNull() ?: 0
        val cipher = str("scy").ifBlank { str("cipher") }.ifBlank { "auto" }
        val name = str("ps").ifBlank { fragment ?: "vmess-$server" }
        val tlsStr = str("tls")
        val tls = tlsStr.equals("tls", ignoreCase = true) || tlsStr.equals("true", ignoreCase = true)
        val host = str("host")
        val sni = str("sni").ifBlank { host }
        val net = str("net").lowercase()
        val path = str("path")
        val fp = str("fp")
        val alpn = str("alpn")

        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "vmess",
            "server" to server,
            "port" to port,
            "uuid" to uuid,
            "alterId" to aid,
            "cipher" to cipher,
            "udp" to true
        )
        if (tls) {
            map["tls"] = true
            if (sni.isNotBlank()) map["servername"] = sni
        }
        if (fp.isNotBlank()) map["client-fingerprint"] = fp
        parseAlpn(alpn)?.let { map["alpn"] = it }
        if (str("skip-cert-verify").equals("true", ignoreCase = true) || str("skip-cert-verify") == "1") {
            map["skip-cert-verify"] = true
        }
        val syntheticQuery = buildMap {
            if (net.isNotBlank()) put("type", net)
            if (path.isNotBlank()) put("path", path)
            if (host.isNotBlank()) put("host", host)
            if (net == "grpc" && path.isNotBlank()) put("serviceName", path)
        }
        applyTransportOptions(map, syntheticQuery)

        return buildCustomNode(name, "vmess", server, port, map)
    }

    private fun parseHysteria2(raw: String): ProxyNode {
        val normalized = if (raw.startsWith("hy2://", ignoreCase = true)) {
            "hysteria2://" + raw.substring(6)
        } else {
            raw
        }
        val parsed = parseAuthorityUri(normalized, 443)
        val password = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "hy2-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "hysteria2",
            "server" to parsed.server,
            "port" to parsed.port,
            "password" to password,
            "udp" to true
        )
        query["sni"]?.takeIf { it.isNotBlank() }?.let { map["sni"] = it }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        query["obfs"]?.takeIf { it.isNotBlank() && it != "none" }?.let { obfs ->
            map["obfs"] = obfs
            query["obfs-password"]?.takeIf { it.isNotBlank() }?.let { map["obfs-password"] = it }
        }
        query["mport"]?.takeIf { it.isNotBlank() }?.let { map["ports"] = it }
        query["upmbps"]?.takeIf { it.isNotBlank() }?.let { map["up"] = formatBandwidth(it) }
        query["downmbps"]?.takeIf { it.isNotBlank() }?.let { map["down"] = formatBandwidth(it) }
        val pinSha = query.entries.firstOrNull { it.key.equals("pinSHA256", ignoreCase = true) }?.value
        if (!pinSha.isNullOrBlank()) {
            map["fingerprint"] = pinSha
        }
        if (isTruthyFlag(query["insecure"]) || isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["allow_insecure"])) {
            map["skip-cert-verify"] = true
        }
        return buildCustomNode(name, "hysteria2", parsed.server, parsed.port, map)
    }

    private fun parseHysteria1(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 443)
        val query = parsed.query
        val name = parsed.fragment ?: "hysteria-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "hysteria",
            "server" to parsed.server,
            "port" to parsed.port,
            "udp" to true
        )
        query["protocol"]?.takeIf { it.isNotBlank() }?.let { map["protocol"] = it }
        val auth = (query["auth"] ?: query["auth-str"] ?: parsed.rawUserInfo?.let { urlDecode(it) })
            ?.takeIf { it.isNotBlank() }
        if (auth != null) map["auth-str"] = auth
        val sni = (query["peer"] ?: query["sni"])?.takeIf { it.isNotBlank() }
        if (sni != null) map["sni"] = sni
        (query["upmbps"] ?: query["up"])?.takeIf { it.isNotBlank() }?.let { map["up"] = formatBandwidth(it) }
        (query["downmbps"] ?: query["down"])?.takeIf { it.isNotBlank() }?.let { map["down"] = formatBandwidth(it) }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        query["obfs"]?.takeIf { it.isNotBlank() && it != "none" }?.let { map["obfs"] = it }
        (query["obfsParam"] ?: query["obfs-param"])?.takeIf { it.isNotBlank() }?.let { map["obfs-param"] = it }
        if (isTruthyFlag(query["insecure"]) || isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["allow_insecure"])) {
            map["skip-cert-verify"] = true
        }
        return buildCustomNode(name, "hysteria", parsed.server, parsed.port, map)
    }

    private fun parseTuic(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 443)
        val decodedAuth = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "tuic-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "tuic",
            "server" to parsed.server,
            "port" to parsed.port,
            "udp" to true
        )
        if (":" in decodedAuth) {
            val (uuid, password) = decodedAuth.split(":", limit = 2)
            map["uuid"] = uuid
            map["password"] = password
        } else if (!query["password"].isNullOrBlank()) {
            map["uuid"] = decodedAuth
            map["password"] = query["password"]!!
        } else if (decodedAuth.isNotBlank()) {
            map["token"] = decodedAuth
        }
        query["sni"]?.takeIf { it.isNotBlank() }?.let { map["sni"] = it }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        (query["congestion_control"] ?: query["congestion-controller"])
            ?.takeIf { it.isNotBlank() }
            ?.let { map["congestion-controller"] = it }
        (query["udp_relay_mode"] ?: query["udp-relay-mode"])
            ?.takeIf { it.isNotBlank() }
            ?.let { map["udp-relay-mode"] = it }
        if (isTruthyFlag(query["disable_sni"]) || isTruthyFlag(query["disable-sni"])) {
            map["disable-sni"] = true
        }
        if (isTruthyFlag(query["reduce_rtt"]) || isTruthyFlag(query["reduce-rtt"])) {
            map["reduce-rtt"] = true
        }
        if (isTruthyFlag(query["allow_insecure"]) || isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["insecure"])) {
            map["skip-cert-verify"] = true
        }
        return buildCustomNode(name, "tuic", parsed.server, parsed.port, map)
    }

    private fun parseAnyTls(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 443)
        val password = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "anytls-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "anytls",
            "server" to parsed.server,
            "port" to parsed.port,
            "password" to password,
            "udp" to true
        )
        query["sni"]?.takeIf { it.isNotBlank() }?.let { map["sni"] = it }
        query["fp"]?.takeIf { it.isNotBlank() }?.let { map["client-fingerprint"] = it }
        parseAlpn(query["alpn"])?.let { map["alpn"] = it }
        if (isTruthyFlag(query["insecure"]) || isTruthyFlag(query["allowInsecure"]) || isTruthyFlag(query["allow_insecure"])) {
            map["skip-cert-verify"] = true
        }
        query["idle-session-check-interval"]?.toIntOrNull()?.let { map["idle-session-check-interval"] = it }
        query["idle-session-timeout"]?.toIntOrNull()?.let { map["idle-session-timeout"] = it }
        query["min-idle-session"]?.toIntOrNull()?.let { map["min-idle-session"] = it }
        return buildCustomNode(name, "anytls", parsed.server, parsed.port, map)
    }

    private fun parseWireGuard(raw: String): ProxyNode {
        val parsed = parseAuthorityUri(raw, 51820)
        val privateKey = urlDecode(parsed.rawUserInfo ?: "")
        val query = parsed.query
        val name = parsed.fragment ?: "wireguard-${parsed.server}"
        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "wireguard",
            "server" to parsed.server,
            "port" to parsed.port,
            "private-key" to privateKey,
            "udp" to true
        )
        (query["publickey"] ?: query["public-key"])?.takeIf { it.isNotBlank() }?.let {
            map["public-key"] = it
        }
        (query["presharedkey"] ?: query["pre-shared-key"])?.takeIf { it.isNotBlank() }?.let {
            map["pre-shared-key"] = it
        }
        query["address"]?.takeIf { it.isNotBlank() }?.let { addrStr ->
            for (part in addrStr.split(",")) {
                val cleanIp = part.trim().substringBefore("/").removePrefix("[").removeSuffix("]")
                if (cleanIp.isNotEmpty()) {
                    if (":" in cleanIp) {
                        if (!map.containsKey("ipv6")) map["ipv6"] = cleanIp
                    } else {
                        if (!map.containsKey("ip")) map["ip"] = cleanIp
                    }
                }
            }
        }
        query["mtu"]?.toIntOrNull()?.takeIf { it > 0 }?.let { map["mtu"] = it }
        query["reserved"]?.takeIf { it.isNotBlank() }?.let { res ->
            val ints = res.split(",").mapNotNull { it.trim().toIntOrNull() }
            if (ints.isNotEmpty()) {
                map["reserved"] = ints
            }
        }
        return buildCustomNode(name, "wireguard", parsed.server, parsed.port, map)
    }

    private fun parseShadowsocks(raw: String): ProxyNode {
        val (mainWithScheme, fragment) = splitFragment(raw)
        val mainPart = mainWithScheme.substringAfter("ss://")
        val name = fragment ?: "ss-node"

        val qIdx = mainPart.indexOf('?')
        val beforeQuery = if (qIdx >= 0) mainPart.substring(0, qIdx) else mainPart
        val rawQuery = if (qIdx >= 0) mainPart.substring(qIdx + 1) else null
        val query = parseQuery(rawQuery)

        val (method, password, server, port) = if ("@" in beforeQuery) {
            val atIdx = beforeQuery.lastIndexOf('@')
            val credPart = beforeQuery.substring(0, atIdx)
            val hostPort = beforeQuery.substring(atIdx + 1).substringBefore("/")
            val decodedCred = if (":" in credPart) urlDecode(credPart) else decodeBase64(credPart)
            val m = decodedCred.substringBefore(":")
            val p = decodedCred.substringAfter(":", "")
            val (s, pt) = splitHostPortStrict(hostPort, 8388)
            Quad(m, p, s, pt)
        } else {
            val cleanB64 = beforeQuery.trimEnd('/')
            val decoded = decodeBase64(cleanB64)
            val atIdx = decoded.lastIndexOf('@')
            if (atIdx < 0) throw IllegalArgumentException("Shadowsocks URI 缺少服务器地址")
            val cred = decoded.substring(0, atIdx)
            val hostPort = decoded.substring(atIdx + 1)
            val (s, pt) = splitHostPortStrict(hostPort, 8388)
            Quad(cred.substringBefore(":"), cred.substringAfter(":", ""), s, pt)
        }

        if (server.isBlank()) throw IllegalArgumentException("Shadowsocks URI 缺少服务器地址")
        if (method.isBlank()) throw IllegalArgumentException("Shadowsocks URI 缺少加密方式")

        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "ss",
            "server" to server,
            "port" to port,
            "cipher" to method,
            "password" to password,
            "udp" to true
        )

        query["plugin"]?.takeIf { it.isNotBlank() }?.let { rawPlugin ->
            applySsPluginParam(map, rawPlugin)
        }

        return buildCustomNode(name, "ss", server, port, map)
    }

    private fun parseShadowsocksR(raw: String): ProxyNode {
        val (mainPart, fragment) = splitFragment(raw)
        val encoded = mainPart.substringAfter("ssr://").trim()
        val decoded = decodeBase64(encoded)
        val mainSection = decoded.substringBefore("/?")
        val querySection = if ("/?" in decoded) decoded.substringAfter("/?") else ""
        val query = parseQuery(querySection)

        val segments = mainSection.split(":")
        if (segments.size < 6) {
            throw IllegalArgumentException("SSR URI 格式无效")
        }
        val b64Pass = segments.last()
        val obfs = segments[segments.size - 2]
        val method = segments[segments.size - 3]
        val protocol = segments[segments.size - 4]
        val portStr = segments[segments.size - 5]
        val hostRaw = segments.subList(0, segments.size - 5).joinToString(":")
        val server = stripIPv6Brackets(hostRaw) ?: throw IllegalArgumentException("SSR URI 缺少服务器地址")
        val port = portStr.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: throw IllegalArgumentException("SSR URI 端口号无效")
        val password = runCatching { decodeBase64(b64Pass) }.getOrDefault(b64Pass)

        val remarks = query["remarks"]?.takeIf { it.isNotBlank() }?.let {
            runCatching { decodeBase64(it) }.getOrNull()
        }?.trim()?.takeIf { it.isNotEmpty() }
        val name = remarks ?: fragment ?: "ssr-$server"

        val map = linkedMapOf<String, Any?>(
            "name" to name,
            "type" to "ssr",
            "server" to server,
            "port" to port,
            "cipher" to method,
            "password" to password,
            "protocol" to protocol,
            "obfs" to obfs,
            "udp" to true
        )
        query["protoparam"]?.takeIf { it.isNotBlank() }?.let { p ->
            val dec = runCatching { decodeBase64(p) }.getOrDefault(p)
            if (dec.isNotBlank()) map["protocol-param"] = dec
        }
        query["obfsparam"]?.takeIf { it.isNotBlank() }?.let { p ->
            val dec = runCatching { decodeBase64(p) }.getOrDefault(p)
            if (dec.isNotBlank()) map["obfs-param"] = dec
        }

        return buildCustomNode(name, "ssr", server, port, map)
    }

    private fun applySsPluginParam(map: LinkedHashMap<String, Any?>, rawPlugin: String) {
        val parts = rawPlugin.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return
        val rawName = parts.first()
        val normalizedPlugin = when (rawName.lowercase()) {
            "obfs-local", "simple-obfs" -> "obfs"
            else -> rawName
        }
        map["plugin"] = normalizedPlugin
        val opts = linkedMapOf<String, Any?>()
        for (part in parts.drop(1)) {
            if ("=" in part) {
                val (k, v) = part.split("=", limit = 2)
                val key = k.trim()
                val value = v.trim()
                when (key) {
                    "obfs" -> opts["mode"] = value
                    "obfs-host" -> opts["host"] = value
                    "mux" -> opts["mux"] = value == "1" || value.equals("true", ignoreCase = true)
                    "tls" -> opts["tls"] = value == "1" || value.equals("true", ignoreCase = true)
                    else -> opts[key] = value
                }
            } else if (part.equals("tls", ignoreCase = true)) {
                opts["tls"] = true
            }
        }
        if (opts.isNotEmpty()) {
            map["plugin-opts"] = opts
        }
    }

    private fun applyTransportOptions(map: LinkedHashMap<String, Any?>, query: Map<String, String>) {
        val network = query["type"]?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "tcp" } ?: return
        when (network) {
            "ws" -> {
                map["network"] = "ws"
                val wsOpts = linkedMapOf<String, Any?>()
                query["path"]?.takeIf { it.isNotBlank() }?.let { wsOpts["path"] = it }
                query["host"]?.takeIf { it.isNotBlank() }?.let { host ->
                    wsOpts["headers"] = linkedMapOf("Host" to host)
                }
                if (wsOpts.isNotEmpty()) map["ws-opts"] = wsOpts
            }
            "httpupgrade" -> {
                map["network"] = "ws"
                val wsOpts = linkedMapOf<String, Any?>()
                query["path"]?.takeIf { it.isNotBlank() }?.let { wsOpts["path"] = it }
                query["host"]?.takeIf { it.isNotBlank() }?.let { host ->
                    wsOpts["headers"] = linkedMapOf("Host" to host)
                }
                wsOpts["v2ray-http-upgrade"] = true
                wsOpts["v2ray-http-upgrade-fast-open"] = true
                map["ws-opts"] = wsOpts
            }
            "grpc" -> {
                map["network"] = "grpc"
                val svcName = query["serviceName"]?.takeIf { it.isNotBlank() }
                    ?: query["path"]?.takeIf { it.isNotBlank() }
                if (svcName != null) {
                    map["grpc-opts"] = linkedMapOf("grpc-service-name" to svcName)
                }
            }
            "h2" -> {
                map["network"] = "h2"
                val h2Opts = linkedMapOf<String, Any?>()
                query["path"]?.takeIf { it.isNotBlank() }?.let { h2Opts["path"] = it }
                query["host"]?.takeIf { it.isNotBlank() }?.let { h2Opts["host"] = listOf(it) }
                if (h2Opts.isNotEmpty()) map["h2-opts"] = h2Opts
            }
            "http" -> {
                map["network"] = "http"
                val httpOpts = linkedMapOf<String, Any?>()
                query["path"]?.takeIf { it.isNotBlank() }?.let { httpOpts["path"] = listOf(it) }
                query["host"]?.takeIf { it.isNotBlank() }?.let { host ->
                    httpOpts["headers"] = linkedMapOf("Host" to listOf(host))
                }
                if (httpOpts.isNotEmpty()) map["http-opts"] = httpOpts
            }
            "xhttp", "splithttp" -> {
                map["network"] = network
                val optsKey = if (network == "splithttp") "splithttp-opts" else "xhttp-opts"
                val opts = linkedMapOf<String, Any?>()
                query["path"]?.takeIf { it.isNotBlank() }?.let { opts["path"] = it }
                query["host"]?.takeIf { it.isNotBlank() }?.let { opts["host"] = it }
                query["mode"]?.takeIf { it.isNotBlank() }?.let { opts["mode"] = it }
                if (opts.isNotEmpty()) map[optsKey] = opts
            }
            else -> {
                map["network"] = network
            }
        }
    }

    // --- Reverse Export Helpers ---

    private fun exportShadowsocks(map: Map<String, Any?>, hostPort: String, frag: String): String? {
        val cipher = map["cipher"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val password = map["password"]?.toString().orEmpty()
        val cred = encodeBase64UrlNoPad("$cipher:$password")
        val plugin = map["plugin"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val queryStr = if (plugin != null) {
            val pluginName = if (plugin.equals("obfs", ignoreCase = true)) "obfs-local" else plugin
            val parts = mutableListOf(pluginName)
            val opts = map["plugin-opts"] as? Map<*, *>
            opts?.forEach { (k, v) ->
                val key = k?.toString()?.trim() ?: return@forEach
                val value = v?.toString()?.trim().orEmpty()
                when (key) {
                    "mode" -> if (value.isNotEmpty()) parts.add("obfs=$value")
                    "host" -> if (value.isNotEmpty()) parts.add("obfs-host=$value")
                    "tls" -> if (value.equals("true", ignoreCase = true)) parts.add("tls")
                    else -> if (value.isNotEmpty()) parts.add("$key=$value")
                }
            }
            "?plugin=${urlEncode(parts.joinToString(";"))}"
        } else {
            ""
        }
        return "ss://$cred@$hostPort$queryStr$frag"
    }

    private fun exportShadowsocksR(
        map: Map<String, Any?>,
        name: String,
        server: String,
        port: Int
    ): String? {
        val cipher = map["cipher"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val password = map["password"]?.toString().orEmpty()
        val protocol = map["protocol"]?.toString()?.trim()?.ifEmpty { "origin" } ?: "origin"
        val obfs = map["obfs"]?.toString()?.trim()?.ifEmpty { "plain" } ?: "plain"
        val formattedHost = if (":" in server && !server.startsWith("[")) "[$server]" else server
        val base = "$formattedHost:$port:$protocol:$cipher:$obfs:${encodeBase64UrlNoPad(password)}"
        val params = mutableListOf<String>()
        map["obfs-param"]?.toString()?.takeIf { it.isNotBlank() }?.let {
            params.add("obfsparam=${encodeBase64UrlNoPad(it)}")
        }
        map["protocol-param"]?.toString()?.takeIf { it.isNotBlank() }?.let {
            params.add("protoparam=${encodeBase64UrlNoPad(it)}")
        }
        params.add("remarks=${encodeBase64UrlNoPad(name)}")
        val full = "$base/?${params.joinToString("&")}"
        return "ssr://${encodeBase64UrlNoPad(full)}"
    }

    private fun exportVmess(
        map: Map<String, Any?>,
        name: String,
        server: String,
        port: Int
    ): String? {
        val uuid = map["uuid"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val aid = map["alterId"]?.toString()?.toIntOrNull() ?: 0
        val cipher = map["cipher"]?.toString()?.trim()?.ifEmpty { "auto" } ?: "auto"
        val tls = if (map["tls"]?.toString()?.toBooleanStrictOrNull() == true) "tls" else ""
        val sni = map["servername"]?.toString()?.trim().orEmpty()
        val fp = map["client-fingerprint"]?.toString()?.trim().orEmpty()
        val alpn = (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.joinToString(",").orEmpty()
        val skipCert = map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true

        val (net, host, path) = extractTransportForExport(map)

        val jsonObj = buildJsonObject {
            put("v", "2")
            put("ps", name)
            put("add", server)
            put("port", port.toString())
            put("id", uuid)
            put("aid", aid.toString())
            put("scy", cipher)
            put("net", net.ifEmpty { "tcp" })
            put("type", "none")
            if (host.isNotEmpty()) put("host", host)
            if (path.isNotEmpty()) put("path", path)
            put("tls", tls)
            if (sni.isNotEmpty()) put("sni", sni)
            if (fp.isNotEmpty()) put("fp", fp)
            if (alpn.isNotEmpty()) put("alpn", alpn)
            if (skipCert) put("skip-cert-verify", "true")
        }
        val b64 = Base64.getEncoder().encodeToString(jsonObj.toString().toByteArray(Charsets.UTF_8))
        return "vmess://$b64"
    }

    private fun exportVless(map: Map<String, Any?>, hostPort: String, frag: String): String? {
        val uuid = map["uuid"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val params = mutableListOf<Pair<String, String>>()
        val reality = map["reality-opts"] as? Map<*, *>
        val tls = map["tls"]?.toString()?.toBooleanStrictOrNull() == true
        when {
            reality != null -> params.add("security" to "reality")
            tls -> params.add("security" to "tls")
            else -> params.add("security" to "none")
        }
        map["encryption"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("encryption" to it)
        }
        (map["servername"] ?: map["sni"])?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("sni" to it)
        }
        map["flow"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("flow" to it)
        }
        map["client-fingerprint"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("fp" to it)
        }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("allowInsecure" to "1")
        }
        map["packet-encoding"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("packet-encoding" to it)
        }
        if (reality != null) {
            reality["public-key"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                params.add("pbk" to it)
            }
            reality["short-id"]?.toString()?.let {
                params.add("sid" to it)
            }
        }
        appendTransportQueryParams(map, params)
        return "vless://${urlEncode(uuid)}@$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportTrojan(map: Map<String, Any?>, hostPort: String, frag: String): String {
        val password = map["password"]?.toString().orEmpty()
        val params = mutableListOf<Pair<String, String>>()
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("sni" to it)
        }
        map["client-fingerprint"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("fp" to it)
        }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("allowInsecure" to "1")
        }
        appendTransportQueryParams(map, params)
        return "trojan://${urlEncode(password)}@$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportHysteria2(map: Map<String, Any?>, hostPort: String, frag: String): String {
        val password = map["password"]?.toString().orEmpty()
        val params = mutableListOf<Pair<String, String>>()
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("sni" to it)
        }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        map["obfs"]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "none" }?.let { obfs ->
            params.add("obfs" to obfs)
            map["obfs-password"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                params.add("obfs-password" to it)
            }
        }
        (map["ports"] ?: map["mport"])?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("mport" to it)
        }
        map["up"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("upmbps" to stripBandwidthUnit(it))
        }
        map["down"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("downmbps" to stripBandwidthUnit(it))
        }
        map["fingerprint"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("pinSHA256" to it)
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("insecure" to "1")
        }
        return "hy2://${urlEncode(password)}@$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportHysteria1(map: Map<String, Any?>, hostPort: String, frag: String): String {
        val params = mutableListOf<Pair<String, String>>()
        map["protocol"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("protocol" to it)
        }
        (map["auth-str"] ?: map["auth_str"] ?: map["auth"])?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("auth" to it)
        }
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("peer" to it)
        }
        map["up"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("upmbps" to stripBandwidthUnit(it))
        }
        map["down"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("downmbps" to stripBandwidthUnit(it))
        }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        map["obfs"]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "none" }?.let {
            params.add("obfs" to it)
        }
        map["obfs-param"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("obfsParam" to it)
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("insecure" to "1")
        }
        return "hysteria://$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportTuic(map: Map<String, Any?>, hostPort: String, frag: String): String {
        val uuid = map["uuid"]?.toString()?.trim().orEmpty()
        val password = map["password"]?.toString().orEmpty()
        val token = map["token"]?.toString()?.trim().orEmpty()
        val auth = when {
            uuid.isNotEmpty() -> "${urlEncode(uuid)}:${urlEncode(password)}"
            token.isNotEmpty() -> urlEncode(token)
            else -> ""
        }
        val params = mutableListOf<Pair<String, String>>()
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { params.add("sni" to it) }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        map["congestion-controller"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("congestion_control" to it)
        }
        map["udp-relay-mode"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("udp_relay_mode" to it)
        }
        if (map["disable-sni"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("disable_sni" to "1")
        }
        if (map["reduce-rtt"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("reduce_rtt" to "1")
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("allow_insecure" to "1")
        }
        val userPart = if (auth.isNotEmpty()) "$auth@" else ""
        return "tuic://$userPart$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportAnyTls(map: Map<String, Any?>, hostPort: String, frag: String): String {
        val password = map["password"]?.toString().orEmpty()
        val params = mutableListOf<Pair<String, String>>()
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { params.add("sni" to it) }
        map["client-fingerprint"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { params.add("fp" to it) }
        (map["alpn"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("alpn" to it.joinToString(","))
        }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("insecure" to "1")
        }
        map["idle-session-check-interval"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("idle-session-check-interval" to it)
        }
        map["idle-session-timeout"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("idle-session-timeout" to it)
        }
        map["min-idle-session"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("min-idle-session" to it)
        }
        return "anytls://${urlEncode(password)}@$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportSocksOrHttp(
        map: Map<String, Any?>,
        scheme: String,
        hostPort: String,
        frag: String
    ): String {
        val user = map["username"]?.toString()?.trim().orEmpty()
        val pass = map["password"]?.toString().orEmpty()
        val auth = when {
            user.isNotEmpty() && pass.isNotEmpty() -> "${urlEncode(user)}:${urlEncode(pass)}@"
            user.isNotEmpty() -> "${urlEncode(user)}@"
            else -> ""
        }
        val params = mutableListOf<Pair<String, String>>()
        map["sni"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { params.add("sni" to it) }
        if (map["skip-cert-verify"]?.toString()?.toBooleanStrictOrNull() == true) {
            params.add("allowInsecure" to "1")
        }
        return "$scheme://$auth$hostPort${buildQueryString(params)}$frag"
    }

    private fun exportWireGuard(map: Map<String, Any?>, hostPort: String, frag: String): String? {
        val privateKey = map["private-key"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val params = mutableListOf<Pair<String, String>>()
        map["public-key"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("publickey" to it)
        }
        map["pre-shared-key"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("presharedkey" to it)
        }
        val addresses = listOfNotNull(
            map["ip"]?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            map["ipv6"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        )
        if (addresses.isNotEmpty()) {
            params.add("address" to addresses.joinToString(","))
        }
        map["mtu"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("mtu" to it)
        }
        (map["reserved"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.takeIf { it.isNotEmpty() }?.let {
            params.add("reserved" to it.joinToString(","))
        }
        return "wireguard://${urlEncode(privateKey)}@$hostPort${buildQueryString(params)}$frag"
    }

    private fun extractTransportForExport(map: Map<String, Any?>): Triple<String, String, String> {
        val net = map["network"]?.toString()?.trim()?.lowercase().orEmpty()
        return when (net) {
            "ws" -> {
                val wsOpts = map["ws-opts"] as? Map<*, *>
                val path = wsOpts?.get("path")?.toString().orEmpty()
                val headers = wsOpts?.get("headers") as? Map<*, *>
                val host = headers?.entries?.firstOrNull { it.key?.toString().equals("Host", ignoreCase = true) }
                    ?.value?.toString().orEmpty()
                val isHttpUpgrade = wsOpts?.get("v2ray-http-upgrade")?.toString()?.toBooleanStrictOrNull() == true
                Triple(if (isHttpUpgrade) "httpupgrade" else "ws", host, path)
            }
            "grpc" -> {
                val grpcOpts = map["grpc-opts"] as? Map<*, *>
                val svc = grpcOpts?.get("grpc-service-name")?.toString().orEmpty()
                Triple("grpc", "", svc)
            }
            "h2" -> {
                val h2Opts = map["h2-opts"] as? Map<*, *>
                val path = h2Opts?.get("path")?.toString().orEmpty()
                val host = when (val h = h2Opts?.get("host")) {
                    is List<*> -> h.firstOrNull()?.toString().orEmpty()
                    else -> h?.toString().orEmpty()
                }
                Triple("h2", host, path)
            }
            else -> Triple(net, "", "")
        }
    }

    private fun appendTransportQueryParams(
        map: Map<String, Any?>,
        params: MutableList<Pair<String, String>>
    ) {
        val network = map["network"]?.toString()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "tcp" }
            ?: return
        when (network) {
            "ws" -> {
                val wsOpts = map["ws-opts"] as? Map<*, *>
                val isHttpUpgrade = wsOpts?.get("v2ray-http-upgrade")?.toString()?.toBooleanStrictOrNull() == true
                params.add("type" to if (isHttpUpgrade) "httpupgrade" else "ws")
                wsOpts?.get("path")?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("path" to it) }
                val headers = wsOpts?.get("headers") as? Map<*, *>
                headers?.entries?.firstOrNull { it.key?.toString().equals("Host", ignoreCase = true) }
                    ?.value?.toString()?.takeIf { it.isNotBlank() }
                    ?.let { params.add("host" to it) }
            }
            "grpc" -> {
                params.add("type" to "grpc")
                val grpcOpts = map["grpc-opts"] as? Map<*, *>
                grpcOpts?.get("grpc-service-name")?.toString()?.takeIf { it.isNotBlank() }?.let {
                    params.add("serviceName" to it)
                }
            }
            "h2" -> {
                params.add("type" to "h2")
                val h2Opts = map["h2-opts"] as? Map<*, *>
                h2Opts?.get("path")?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("path" to it) }
                when (val h = h2Opts?.get("host")) {
                    is List<*> -> h.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("host" to it) }
                    else -> h?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("host" to it) }
                }
            }
            "http" -> {
                params.add("type" to "http")
                val httpOpts = map["http-opts"] as? Map<*, *>
                when (val p = httpOpts?.get("path")) {
                    is List<*> -> p.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("path" to it) }
                    else -> p?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("path" to it) }
                }
                val headers = httpOpts?.get("headers") as? Map<*, *>
                when (val h = headers?.entries?.firstOrNull { it.key?.toString().equals("Host", ignoreCase = true) }?.value) {
                    is List<*> -> h.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("host" to it) }
                    else -> h?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("host" to it) }
                }
            }
            "xhttp", "splithttp" -> {
                params.add("type" to network)
                val opts = (if (network == "splithttp") map["splithttp-opts"] else map["xhttp-opts"]) as? Map<*, *>
                    ?: map["xhttp-opts"] as? Map<*, *>
                    ?: map["splithttp-opts"] as? Map<*, *>
                opts?.get("path")?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("path" to it) }
                opts?.get("host")?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("host" to it) }
                opts?.get("mode")?.toString()?.takeIf { it.isNotBlank() }?.let { params.add("mode" to it) }
            }
            else -> params.add("type" to network)
        }
    }

    private fun buildCustomNode(
        name: String,
        type: String,
        server: String,
        port: Int,
        map: LinkedHashMap<String, Any?>
    ): ProxyNode = ProxyNode(
        id = ConfigEngine.deterministicNodeId(name),
        name = name,
        type = type,
        server = server,
        port = port,
        udp = true,
        source = NodeSource.CUSTOM,
        rawYaml = YamlCodec.dump(map)
    )

    private fun formatBandwidth(raw: String): String {
        val clean = raw.trim()
        return if (clean.all { it.isDigit() }) "$clean Mbps" else clean
    }

    private fun stripBandwidthUnit(raw: String): String =
        raw.trim().replace(Regex("\\s*Mbps$", RegexOption.IGNORE_CASE), "").trim()

    private fun formatHostPort(server: String, port: Int): String {
        val clean = server.trim().removePrefix("[").removeSuffix("]")
        return if (":" in clean) "[$clean]:$port" else "$clean:$port"
    }

    private fun buildQueryString(params: List<Pair<String, String>>): String {
        if (params.isEmpty()) return ""
        return "?" + params.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
    }

    private fun isTruthyFlag(value: String?): Boolean {
        val lower = value?.trim()?.lowercase() ?: return false
        return lower == "1" || lower == "true"
    }

    private fun parseAlpn(raw: String?): List<String>? {
        val list = raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
        return list?.takeIf { it.isNotEmpty() }
    }

    private fun splitFragment(raw: String): Pair<String, String?> {
        val hashIdx = raw.indexOf('#')
        if (hashIdx < 0) return raw to null
        val main = raw.substring(0, hashIdx)
        val frag = urlDecode(raw.substring(hashIdx + 1)).trim().ifBlank { null }
        return main to frag
    }

    private fun stripIPv6Brackets(host: String?): String? {
        if (host.isNullOrBlank()) return null
        return host.trim().removePrefix("[").removeSuffix("]").trim().ifBlank { null }
    }

    private fun splitHostPortStrict(hostPort: String, defaultPort: Int): Pair<String, Int> {
        val clean = hostPort.trim()
        if (clean.isEmpty()) throw IllegalArgumentException("缺少服务器地址")
        if (clean.startsWith("[")) {
            val endBracket = clean.indexOf(']')
            if (endBracket < 0) throw IllegalArgumentException("IPv6 地址缺少右括号")
            val host = clean.substring(1, endBracket).trim()
            val rest = clean.substring(endBracket + 1).trim()
            val port = when {
                rest.isEmpty() -> defaultPort
                rest.startsWith(":") -> {
                    val portStr = rest.substring(1).trim()
                    if (portStr.isEmpty()) defaultPort
                    else portStr.toIntOrNull()?.takeIf { it in 1..65535 }
                        ?: throw IllegalArgumentException("端口号无效")
                }
                else -> throw IllegalArgumentException("IPv6 主机端口格式错误")
            }
            return host to port
        }
        val lastColon = clean.lastIndexOf(':')
        if (lastColon > 0 && !clean.substring(0, lastColon).contains(':')) {
            val host = clean.substring(0, lastColon).trim()
            val portStr = clean.substring(lastColon + 1).trim()
            val port = if (portStr.isEmpty()) {
                defaultPort
            } else {
                portStr.toIntOrNull()?.takeIf { it in 1..65535 }
                    ?: throw IllegalArgumentException("端口号无效")
            }
            return host to port
        }
        return clean to defaultPort
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: Int)

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split("&")) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = urlDecode(pair.substring(0, idx)).trim()
                if (key.isNotEmpty()) {
                    out[key] = urlDecode(pair.substring(idx + 1))
                }
            } else if (pair.isNotBlank()) {
                val key = urlDecode(pair).trim()
                if (key.isNotEmpty() && key !in out) {
                    out[key] = "true"
                }
            }
        }
        return out
    }

    private fun urlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun urlEncode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8").replace("+", "%20") }.getOrDefault(value)

    private fun encodeBase64UrlNoPad(input: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(input.toByteArray(Charsets.UTF_8))

    private fun decodeBase64(input: String): String {
        val clean = input.replace(Regex("\\s+"), "").replace('-', '+').replace('_', '/').trimEnd('=')
        val padded = when (clean.length % 4) {
            0 -> clean
            2 -> "$clean=="
            3 -> "$clean="
            else -> throw IllegalArgumentException("Base64 长度无效")
        }
        return String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
    }
}
