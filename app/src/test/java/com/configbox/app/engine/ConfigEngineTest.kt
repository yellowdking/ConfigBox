package com.configbox.app.engine

import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.DonorSelection
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.configbox.app.model.NodeSource
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.OutputSubscription
import com.configbox.app.model.RuleEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ConfigEngineTest {

    @Test
    fun splitConfigSeparatesAllModulesLosslessly() {
        val split = ConfigEngine.splitConfig(
            rawYaml = ConfigEngine.SAMPLE_CLASH_YAML,
            profileName = "测试配置"
        )

        assertEquals(4, split.proxies.size)
        assertEquals(3, split.proxyGroups.size)
        assertEquals(7, split.rules.size)
        assertEquals(1, split.meta.relayBoundCount)
        assertTrue(split.baseConfigYaml.contains("mixed-port: 7890"))

        val hkNode = split.proxies.first { it.name == "香港 IPLC 01" }
        assertTrue(hkNode.rawYaml.contains("xtls-rprx-vision"))
    }

    @Test
    fun splitConfigAcceptsBase64UriSubscriptionDirectly() {
        val rawUris = """
            vless://11111111-2222-3333-4444-555555555555@hk.example.com:443?security=tls&sni=hk.example.com#香港 VLESS
            trojan://pass123@jp.example.com:443?sni=jp.example.com#日本 Trojan
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString(rawUris.toByteArray(Charsets.UTF_8))

        val split = ConfigEngine.splitConfig(
            rawYaml = encoded,
            profileName = "Base64 订阅",
            subscriptionUrl = "https://sub.example.com/v2ray"
        )
        assertEquals(2, split.proxies.size)
        assertEquals(listOf("香港 VLESS", "日本 Trojan"), split.proxies.map { it.name })
        assertTrue(split.proxyGroups.any { it.name == "🚀 节点选择" && "香港 VLESS" in it.proxies })
        assertTrue(split.rules.any { it.type == "MATCH" })
    }

    @Test
    fun directDialerProxyBindingAndManualProxyGroupCompileCleanly() {
        val split = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "直绑测试")
        val exitNode = split.proxies.first { it.name == "美国住宅家宽落地" }

        // Rebind dialer-proxy directly onto exit node (no cloned nodes, no auto-created groups)
        val updatedProxies = ConfigEngine.applyDialerProxy(
            nodes = split.proxies,
            exitNodeIds = setOf(exitNode.id),
            entryProxy = "香港 IPLC 01"
        )

        // Self-reference guard: binding a node to itself must be ignored (cleared)
        val selfBound = ConfigEngine.applyDialerProxy(
            nodes = updatedProxies,
            exitNodeIds = setOf(exitNode.id),
            entryProxy = exitNode.name
        )
        assertNull(selfBound.first { it.id == exitNode.id }.dialerProxy)

        // Manually create a custom proxy group with Emoji
        val manualGroup = ConfigEngine.buildProxyGroup(
            name = "🤖 AI 专用",
            type = "select",
            proxies = listOf("美国住宅家宽落地")
        )

        val compiledYaml = ConfigEngine.compileConfig(
            split.copy(
                proxies = updatedProxies,
                proxyGroups = listOf(manualGroup) + split.proxyGroups
            )
        )
        val root = YamlCodec.parseMap(compiledYaml)

        @Suppress("UNCHECKED_CAST")
        val proxies = root["proxies"] as List<Map<String, Any?>>
        // Still exactly 4 nodes — zero hidden clones
        assertEquals(4, proxies.size)
        val compiledExit = proxies.first { it["name"] == "美国住宅家宽落地" }
        assertEquals("香港 IPLC 01", compiledExit["dialer-proxy"])

        // Clear dialer-proxy
        val clearedProxies = ConfigEngine.applyDialerProxy(updatedProxies, setOf(exitNode.id), null)
        val compiledCleared = YamlCodec.parseMap(ConfigEngine.compileConfig(split.copy(proxies = clearedProxies)))
        @Suppress("UNCHECKED_CAST")
        val clearedExit = (compiledCleared["proxies"] as List<Map<String, Any?>>).first { it["name"] == "美国住宅家宽落地" }
        assertNull(clearedExit["dialer-proxy"])
    }

    @Test
    fun refreshSubscriptionPreservesCustomNodesExtraNodeSubsGroupsRulesOrderAndDialerBindings() {
        val initial = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "订阅测试")
        val customNode = ProxyUriParser.parse("socks5://user:pass@203.0.113.9:1080#我的独享落地")
        val customGroup = ConfigEngine.buildProxyGroup(name = "🏠 独享家宽", type = "select", proxies = listOf("我的独享落地"))
        val customRule = RuleEntry(type = "DOMAIN-SUFFIX", payload = "my-custom.org", target = "🏠 独享家宽")

        // Also attach an extra node subscription
        val extraSub = NodeSubscription(
            id = "sub-extra",
            name = "备用落地",
            url = "https://backup.example.com/sub",
            namePrefix = "[备用] "
        )
        val extraSubPayload = "hy2://pass@tw.example.com:8443?sni=tw.example.com#台湾家宽"
        val (withExtraSub, _) = ConfigEngine.applyNodeSubscription(initial, extraSub, extraSubPayload)

        // User moves custom node to the very top
        val customized = withExtraSub.copy(
            proxies = listOf(customNode) + withExtraSub.proxies,
            proxyGroups = listOf(customGroup) + withExtraSub.proxyGroups,
            rules = listOf(customRule) + withExtraSub.rules
        )

        val refreshed = ConfigEngine.refreshSubscriptionNodes(customized, ConfigEngine.SAMPLE_CLASH_YAML)
        assertEquals("我的独享落地", refreshed.proxies.first().name)
        assertTrue(refreshed.proxies.any { it.name == "我的独享落地" && it.source == NodeSource.CUSTOM })
        assertTrue(refreshed.proxies.any { it.name == "[备用] 台湾家宽" && it.subscriptionId == "sub-extra" })
        assertTrue(refreshed.proxyGroups.any { it.name == "🏠 独享家宽" })
        assertTrue(refreshed.rules.any { it.payload == "my-custom.org" })
    }

    @Test
    fun nodeSubscriptionSupportsAddRefreshDiffDialerPreservationAndDeletion() {
        val initial = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "多订阅测试")
        val sub = NodeSubscription(
            id = "sub-1",
            name = "家宽订阅",
            url = "https://home.example.com/sub",
            namePrefix = "[家宽] ",
            autoAddToGroups = listOf("🚀 节点选择", "🏠 家宽落地")
        )

        // 1. Add via Base64 URI payload (including one unsupported protocol line that should be skipped gracefully)
        val v1Lines = """
            socks5://u1:p1@198.51.100.11:1080#美国西岸 01
            trojan://pass2@us2.example.com:443?sni=us2.example.com#美国东岸 02
            unsupported://foo@bar:123#忽略我
        """.trimIndent()
        val v1Base64 = Base64.getEncoder().encodeToString(v1Lines.toByteArray(Charsets.UTF_8))

        val (afterAdd, addSummary) = ConfigEngine.applyNodeSubscription(initial, sub, v1Base64)
        assertEquals(2, addSummary.totalNodes)
        assertEquals(2, addSummary.addedCount)
        assertEquals(0, addSummary.removedCount)
        assertEquals(1, addSummary.skippedCount)
        assertEquals(1, afterAdd.nodeSubscriptions.size)
        assertEquals(1, afterAdd.meta.subscriptionCount)

        val usWest = afterAdd.proxies.first { it.name == "[家宽] 美国西岸 01" }
        assertEquals("sub-1", usWest.subscriptionId)
        val homeGroupAfterAdd = afterAdd.proxyGroups.first { it.name == "🏠 家宽落地" }
        assertTrue("[家宽] 美国西岸 01" in homeGroupAfterAdd.proxies)
        assertTrue("[家宽] 美国东岸 02" in homeGroupAfterAdd.proxies)

        // Bind dialer-proxy on surviving node `[家宽] 美国西岸 01`
        val boundProfile = afterAdd.copy(
            proxies = ConfigEngine.applyDialerProxy(afterAdd.proxies, setOf(usWest.id), "♻️ 自动测速")
        )

        // 2. Refresh subscription via Clash YAML: keeps 美国西岸 01, removes 美国东岸 02, adds 英国伦敦 03
        val v2Yaml = """
            proxies:
              - name: "美国西岸 01"
                type: socks5
                server: 198.51.100.11
                port: 1080
                username: u1
                password: p1
                udp: true
              - name: "英国伦敦 03"
                type: hysteria2
                server: uk3.example.com
                port: 8443
                password: ukpwd
                sni: uk3.example.com
                udp: true
        """.trimIndent()
        val (afterRefresh, refreshSummary) = ConfigEngine.applyNodeSubscription(boundProfile, sub, v2Yaml)
        assertEquals(2, refreshSummary.totalNodes)
        assertEquals(1, refreshSummary.addedCount)
        assertEquals(1, refreshSummary.removedCount)

        // Surviving node kept its dialer-proxy binding!
        val surviving = afterRefresh.proxies.first { it.name == "[家宽] 美国西岸 01" }
        assertEquals("♻️ 自动测速", surviving.dialerProxy)
        // Removed node pruned from both proxies and proxyGroups; new node auto-added to target groups
        assertFalse(afterRefresh.proxies.any { it.name == "[家宽] 美国东岸 02" })
        assertTrue(afterRefresh.proxies.any { it.name == "[家宽] 英国伦敦 03" })
        val homeGroupAfterRefresh = afterRefresh.proxyGroups.first { it.name == "🏠 家宽落地" }
        assertFalse("[家宽] 美国东岸 02" in homeGroupAfterRefresh.proxies)
        assertTrue("[家宽] 英国伦敦 03" in homeGroupAfterRefresh.proxies)

        // 3a. Delete subscription with removeNodes = false -> keeps nodes as CUSTOM
        val keptNodesProfile = ConfigEngine.removeNodeSubscription(afterRefresh, "sub-1", removeNodes = false)
        assertTrue(keptNodesProfile.nodeSubscriptions.isEmpty())
        val converted = keptNodesProfile.proxies.first { it.name == "[家宽] 英国伦敦 03" }
        assertEquals(NodeSource.CUSTOM, converted.source)
        assertNull(converted.subscriptionId)

        // 3b. Delete subscription with removeNodes = true -> removes nodes & prunes proxyGroups
        val removedNodesProfile = ConfigEngine.removeNodeSubscription(afterRefresh, "sub-1", removeNodes = true)
        assertTrue(removedNodesProfile.nodeSubscriptions.isEmpty())
        assertFalse(removedNodesProfile.proxies.any { it.name == "[家宽] 英国伦敦 03" })
        val homeGroupAfterDelete = removedNodesProfile.proxyGroups.first { it.name == "🏠 家宽落地" }
        assertFalse("[家宽] 英国伦敦 03" in homeGroupAfterDelete.proxies)
    }

    @Test
    fun buildProxyGroupPreservesExtraMihomoFieldsAndBuiltinPolicies() {
        val richGroupYaml = """
            name: "⚡ 自动测速"
            type: url-test
            url: https://www.gstatic.com/generate_204
            interval: 300
            tolerance: 50
            lazy: true
            icon: https://example.com/icon.png
            use:
              - airport-provider
            proxies:
              - REJECT-DROP
              - PASS
        """.trimIndent()

        val updated = ConfigEngine.buildProxyGroup(
            name = "⚡ 自动测速",
            type = "url-test",
            proxies = listOf("REJECT-DROP", "PASS"),
            url = "https://www.gstatic.com/generate_204",
            interval = 300,
            existingRawYaml = richGroupYaml
        )
        val parsed = YamlCodec.parseMap(updated.rawYaml)
        assertEquals(50, parsed["tolerance"])
        assertEquals(true, parsed["lazy"])
        assertEquals("https://example.com/icon.png", parsed["icon"])
        assertEquals(listOf("airport-provider"), parsed["use"])

        val split = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "内置策略测试")
        val compiled = ConfigEngine.compileConfig(split.copy(proxyGroups = listOf(updated)))
        val root = YamlCodec.parseMap(compiled)
        @Suppress("UNCHECKED_CAST")
        val groupOut = (root["proxy-groups"] as List<Map<String, Any?>>).first()
        @Suppress("UNCHECKED_CAST")
        val members = groupOut["proxies"] as List<String>
        assertTrue("REJECT-DROP" in members)
        assertTrue("PASS" in members)
        assertFalse("DIRECT" in members)
    }

    @Test
    fun duplicateProxyNamesAreAutomaticallyDeduplicated() {
        val yaml = """
            proxies:
              - name: "HK 01"
                type: trojan
                server: a.example.com
                port: 443
                password: p1
              - name: "HK 01"
                type: trojan
                server: b.example.com
                port: 443
                password: p2
        """.trimIndent()
        val split = ConfigEngine.splitConfig(yaml, "去重测试")
        assertEquals(listOf("HK 01", "HK 01 (2)"), split.proxies.map { it.name })
    }

    @Test
    fun replaceNodeServerWithIpPreservesTlsSniAndWsHost() {
        val vlessWs = ProxyUriParser.parse(
            "vless://aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee@cdn.example.com:443?security=tls&type=ws&path=%2Fws#VLESS WS"
        )
        val convertedVless = ConfigEngine.replaceNodeServerWithIp(vlessWs, "203.0.113.42")
        assertEquals("203.0.113.42", convertedVless.server)
        val vlessMap = YamlCodec.parseMap(convertedVless.rawYaml)
        assertEquals("203.0.113.42", vlessMap["server"])
        assertEquals("cdn.example.com", vlessMap["servername"])
        @Suppress("UNCHECKED_CAST")
        val wsOpts = vlessMap["ws-opts"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val headers = wsOpts["headers"] as Map<String, Any?>
        assertEquals("cdn.example.com", headers["Host"])

        // Existing explicit SNI must NOT be overwritten
        val trojanWithSni = ProxyUriParser.parse(
            "trojan://secret@edge.example.com:443?sni=real-sni.example.com#Trojan Custom SNI"
        )
        val convertedTrojan = ConfigEngine.replaceNodeServerWithIp(trojanWithSni, "198.51.100.88")
        val trojanMap = YamlCodec.parseMap(convertedTrojan.rawYaml)
        assertEquals("198.51.100.88", trojanMap["server"])
        assertEquals("real-sni.example.com", trojanMap["sni"])
    }

    @Test
    fun copyNodeToProfileDeduplicatesAndAddsToSelectedGroups() {
        val source = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "来源配置")
        val target = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "目标配置")
        val hkNode = source.proxies.first { it.name == "香港 IPLC 01" }

        val (updatedTarget, copied) = ConfigEngine.copyNodeToProfile(
            targetProfile = target,
            node = hkNode,
            targetGroups = listOf("🚀 节点选择")
        )
        assertEquals("香港 IPLC 01 (2)", copied.name)
        assertEquals(NodeSource.CUSTOM, copied.source)
        assertNull(copied.subscriptionId)
        assertEquals(target.proxies.size + 1, updatedTarget.proxies.size)
        val selectGroup = updatedTarget.proxyGroups.first { it.name == "🚀 节点选择" }
        assertTrue("香港 IPLC 01 (2)" in selectGroup.proxies)
    }

    @Test
    fun composeCustomProfileMergesBaseDonorRuleSetProvidersAndPoolNodes() {
        val baseProfile = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "基底配置A")
        val donorYaml = """
            proxies:
              - name: "日本东京 B1"
                type: trojan
                server: jp1.donor.example
                port: 443
                password: jp-secret-password
                udp: true
              - name: "新加坡 B2"
                type: trojan
                server: sg2.donor.example
                port: 443
                password: sg-secret-password
                udp: true
            proxy-groups:
              - name: "🤖 AI 专用"
                type: select
                proxies:
                  - "日本东京 B1"
                  - DIRECT
            rule-providers:
              openai-set:
                type: http
                behavior: domain
                url: https://example.com/openai.yaml
                path: ./ruleset/openai.yaml
                interval: 86400
            rules:
              - RULE-SET,openai-set,🤖 AI 专用
              - DOMAIN-SUFFIX,claude.ai,🤖 AI 专用
              - MATCH,DIRECT
        """.trimIndent()
        val donorProfile = ConfigEngine.splitConfig(donorYaml, "规则配置B")

        val pool = ConfigEngine.buildGlobalNodePool(listOf(baseProfile, donorProfile))
        // 4 from SAMPLE_CLASH_YAML + 2 from donorProfile = 6 unique nodes in global pool
        assertEquals(6, pool.size)

        val pickedPoolNodes = pool.filter { it.node.name in setOf("香港 IPLC 01", "日本东京 B1") }
        val donorAiRules = donorProfile.rules
            .filterNot { it.type.equals("MATCH", ignoreCase = true) }
            .map { it.id }
            .toSet()

        val composed = ConfigEngine.composeCustomProfile(
            profileName = "我的定制主力",
            baseProfile = baseProfile,
            includeBaseGroups = true,
            includeBaseRules = true,
            donors = listOf(
                DonorSelection(
                    donorProfile = donorProfile,
                    selectedGroupNames = setOf("🤖 AI 专用"),
                    selectedRuleIds = donorAiRules
                )
            ),
            selectedPoolNodes = pickedPoolNodes,
            autoPopulateGroups = setOf("🚀 节点选择", "🤖 AI 专用")
        )

        assertTrue(composed.meta.isComposed)
        assertEquals("基底配置A", composed.meta.baseProfileName)
        assertEquals(listOf("香港 IPLC 01", "日本东京 B1"), composed.proxies.map { it.name })
        assertEquals("规则配置B", composed.proxies.first { it.name == "日本东京 B1" }.originProfileName)

        // Merged proxy groups include donor's AI group and auto-populated picked nodes
        val aiGroup = composed.proxyGroups.first { it.name == "🤖 AI 专用" }
        assertTrue("香港 IPLC 01" in aiGroup.proxies)
        assertTrue("日本东京 B1" in aiGroup.proxies)

        // Donor rules inserted strictly BEFORE MATCH and RULE-SET provider auto-merged!
        val matchIdx = composed.rules.indexOfFirst { it.type == "MATCH" }
        val ruleSetIdx = composed.rules.indexOfFirst { it.type == "RULE-SET" && it.payload == "openai-set" }
        val claudeIdx = composed.rules.indexOfFirst { it.payload == "claude.ai" }
        assertTrue(ruleSetIdx in 0 until matchIdx)
        assertTrue(claudeIdx in 0 until matchIdx)

        val compiledYaml = ConfigEngine.compileConfig(composed)
        val compiledMap = YamlCodec.parseMap(compiledYaml)
        @Suppress("UNCHECKED_CAST")
        val compiledProviders = compiledMap["rule-providers"] as Map<String, Any?>
        assertTrue("openai-set" in compiledProviders)

        // Global node pool deduplicates composed copies & preserves source profile ownership
        val poolAfterCompose = ConfigEngine.buildGlobalNodePool(listOf(composed, baseProfile, donorProfile))
        assertEquals(6, poolAfterCompose.size)
        assertEquals("规则配置B", poolAfterCompose.first { it.node.name == "日本东京 B1" }.originProfileName)
    }

    @Test
    fun mixinFromDonorAndSyncNodesFromPoolPreserveDialerProxy() {
        val base = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "基底配置")
        val donorYaml = """
            proxies:
              - name: "日本东京 B1"
                type: trojan
                server: old-jp.example.com
                port: 443
                password: old-password
                udp: true
            proxy-groups:
              - name: "🎬 流媒体"
                type: select
                proxies:
                  - DIRECT
            rule-providers:
              netflix-set:
                type: http
                behavior: classical
                url: https://example.com/netflix.yaml
                path: ./ruleset/netflix.yaml
                interval: 86400
            rules:
              - RULE-SET,netflix-set,🎬 流媒体
              - MATCH,DIRECT
        """.trimIndent()
        val donor = ConfigEngine.splitConfig(donorYaml, "机场B")

        // 1. Mixin group + RULE-SET rule into base
        val ruleId = donor.rules.first { it.type == "RULE-SET" }.id
        val (mixed, summary) = ConfigEngine.mixinFromDonor(
            target = base,
            donor = donor,
            selectedGroupNames = setOf("🎬 流媒体"),
            selectedRuleIds = setOf(ruleId),
            autoPopulateWithCurrentNodes = true
        )
        assertEquals(1, summary.addedGroups)
        assertEquals(1, summary.addedRules)
        assertEquals(1, summary.addedProviders)
        val mediaGroup = mixed.proxyGroups.first { it.name == "🎬 流媒体" }
        assertTrue("香港 IPLC 01" in mediaGroup.proxies)

        // 2. Compose with donor node, bind dialer-proxy, then update donor node & sync from pool
        val poolV1 = ConfigEngine.buildGlobalNodePool(listOf(base, donor))
        val jpEntry = poolV1.first { it.node.name == "日本东京 B1" }
        val hkEntry = poolV1.first { it.node.name == "香港 IPLC 01" }
        val composed = ConfigEngine.composeCustomProfile(
            profileName = "同步测试",
            baseProfile = base,
            selectedPoolNodes = listOf(hkEntry, jpEntry)
        )
        val jpId = composed.proxies.first { it.name == "日本东京 B1" }.id
        val boundComposed = composed.copy(
            proxies = ConfigEngine.applyDialerProxy(composed.proxies, setOf(jpId), "香港 IPLC 01")
        )

        // Update donor's server & port
        val updatedDonorNode = ConfigEngine.updateNodeBasicFields(
            donor.proxies.first(),
            newName = "日本东京 B1",
            newServer = "new-jp.example.com",
            newPort = 8443,
            newUdp = true,
            newDialerProxy = null
        )
        val updatedDonor = donor.copy(proxies = listOf(updatedDonorNode))
        val poolV2 = ConfigEngine.buildGlobalNodePool(listOf(boundComposed, base, updatedDonor))

        val (synced, changedCount) = ConfigEngine.syncNodesFromPool(boundComposed, poolV2)
        assertEquals(1, changedCount)
        val syncedJp = synced.proxies.first { it.name == "日本东京 B1" }
        assertEquals("new-jp.example.com", syncedJp.server)
        assertEquals(8443, syncedJp.port)
        // Custom dialer-proxy binding must be preserved!
        assertEquals("香港 IPLC 01", syncedJp.dialerProxy)

        // Re-syncing when nothing changed reports 0 changes
        val (_, secondChangedCount) = ConfigEngine.syncNodesFromPool(synced, poolV2)
        assertEquals(0, secondChangedCount)
    }

    @Test
    fun parseNodesFromYamlHandlesMisalignedIndentationNestedBlocksAndSpecialChars() {
        // Case 1: Unindented first line + indented remaining lines (previously folded into `name` scalar)
        val shiftedFirstLine = """
            name: 美国落地 01
                type: socks5
                server: 198.51.100.10
                port: 10808
                username: demo
                password: secret
                udp: true
        """.trimIndent()
        val node1 = ConfigEngine.parseNodeFromYaml(shiftedFirstLine)
        assertEquals("美国落地 01", node1.name)
        assertEquals("socks5", node1.type)
        assertEquals("198.51.100.10", node1.server)
        assertEquals(10808, node1.port)

        // Case 2: Ragged indentation + leading `- ` + unquoted special chars + nested ws-opts/headers + tabs + full-width colon
        val raggedYaml = buildString {
            appendLine("```yaml")
            appendLine("  - name：[HK] 香港 01: VIP")
            appendLine("\t\ttype: vless")
            appendLine("   server:hk.example.com")
            appendLine("     port:443")
            appendLine("    uuid: 11111111-2222-3333-4444-555555555555")
            appendLine("  tls: true")
            appendLine("    network: ws")
            appendLine("      ws-opts:")
            appendLine("        path: /ws")
            appendLine("        headers:")
            appendLine("          Host: hk.example.com")
            appendLine("  udp: true")
            appendLine("```")
        }
        val node2 = ConfigEngine.parseNodeFromYaml(raggedYaml)
        assertEquals("[HK] 香港 01: VIP", node2.name)
        assertEquals("vless", node2.type)
        assertEquals("hk.example.com", node2.server)
        assertEquals(443, node2.port)
        val node2Map = YamlCodec.parseMap(node2.rawYaml)
        @Suppress("UNCHECKED_CAST")
        val wsOpts = node2Map["ws-opts"] as Map<String, Any?>
        assertEquals("/ws", wsOpts["path"])
        @Suppress("UNCHECKED_CAST")
        val headers = wsOpts["headers"] as Map<String, Any?>
        assertEquals("hk.example.com", headers["Host"])

        // Case 3: Multi-node paste with misaligned `- name:` blocks & inline flow maps
        val multiYaml = """
            - name: 节点A
                type: trojan
                server: a.example.com
                port: 443
                password: p1
            - {name: 节点B, type: ss, server: b.example.com, port: 8388, cipher: aes-128-gcm, password: p2}
        """.trimIndent()
        val multiNodes = ConfigEngine.parseNodesFromYaml(multiYaml)
        assertEquals(2, multiNodes.size)
        assertEquals(listOf("节点A", "节点B"), multiNodes.map { it.name })
        assertEquals("b.example.com", multiNodes[1].server)
        assertEquals(8388, multiNodes[1].port)
    }

    @Test
    fun blankProfileAndZeroNodeRuleOnlyConfigWorkWithoutNodes() {
        // 1. Blank profile creation & compilation with 0 nodes
        val blank = ConfigEngine.createBlankProfile("自建配置", withStarterTemplate = true)
        assertEquals("自建配置", blank.meta.name)
        assertTrue(blank.proxies.isEmpty())
        assertEquals(1, blank.proxyGroups.size)
        assertEquals(3, blank.rules.size)
        val blankCompiled = YamlCodec.parseMap(ConfigEngine.compileConfig(blank))
        @Suppress("UNCHECKED_CAST")
        val blankProxies = blankCompiled["proxies"] as List<*>
        assertTrue(blankProxies.isEmpty())

        // 2. Pure rule/group config with NO `proxies:` section at all
        val ruleOnlyYaml = """
            mixed-port: 7890
            proxy-groups:
              - name: "🤖 AI"
                type: select
                proxies:
                  - DIRECT
            rules:
              - DOMAIN-SUFFIX,openai.com,🤖 AI
              - MATCH,DIRECT
        """.trimIndent()
        val splitRuleOnly = ConfigEngine.splitConfig(ruleOnlyYaml, "纯规则模板")
        assertTrue(splitRuleOnly.proxies.isEmpty())
        assertEquals(1, splitRuleOnly.proxyGroups.size)
        assertEquals(2, splitRuleOnly.rules.size)

        // 3. Standalone single-node YAML imported directly via splitConfig
        val singleNodeYaml = """
            name: 独立节点
            type: socks5
            server: 198.51.100.55
            port: 1080
        """.trimIndent()
        val splitSingleNode = ConfigEngine.splitConfig(singleNodeYaml, "单节点配置")
        assertEquals(1, splitSingleNode.proxies.size)
        assertEquals("独立节点", splitSingleNode.proxies.first().name)
        assertEquals("198.51.100.55", splitSingleNode.proxies.first().server)
    }

    @Test
    fun disabledProxyGroupsAreOmittedFromCompiledYamlAndRestoredWhenReEnabled() {
        val split = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "策略组开关测试")
        val targetGroupName = "🏠 家宽落地"

        // Disable `🏠 家宽落地`
        val disabledProfile = split.copy(
            proxyGroups = split.proxyGroups.map { g ->
                if (g.name == targetGroupName) g.copy(enabled = false) else g
            }
        )
        val compiledDisabled = YamlCodec.parseMap(ConfigEngine.compileConfig(disabledProfile))

        @Suppress("UNCHECKED_CAST")
        val compiledGroups = compiledDisabled["proxy-groups"] as List<Map<String, Any?>>
        val compiledGroupNames = compiledGroups.map { it["name"].toString() }
        assertFalse(targetGroupName in compiledGroupNames)
        // Other enabled groups must not retain broken references to disabled group
        val selectMembers = compiledGroups.first { it["name"] == "🚀 节点选择" }["proxies"] as List<*>
        assertFalse(targetGroupName in selectMembers)

        // Rules targeting the disabled group must be skipped so Clash/Mihomo won't fail to load
        @Suppress("UNCHECKED_CAST")
        val compiledRules = compiledDisabled["rules"] as List<String>
        assertFalse(compiledRules.any { it.endsWith(",$targetGroupName") })

        // Re-enabling the group restores it along with all references and rules losslessly!
        val reEnabledProfile = disabledProfile.copy(
            proxyGroups = disabledProfile.proxyGroups.map { g ->
                if (g.name == targetGroupName) g.copy(enabled = true) else g
            }
        )
        val compiledRestored = YamlCodec.parseMap(ConfigEngine.compileConfig(reEnabledProfile))
        @Suppress("UNCHECKED_CAST")
        val restoredGroupNames = (compiledRestored["proxy-groups"] as List<Map<String, Any?>>).map { it["name"].toString() }
        assertTrue(targetGroupName in restoredGroupNames)
        @Suppress("UNCHECKED_CAST")
        val restoredRules = compiledRestored["rules"] as List<String>
        assertTrue(restoredRules.any { it.endsWith(",$targetGroupName") })
    }

    @Test
    fun deterministicIdsAreStableAcrossParseGroupBuildAndCompose() {
        val id1 = ConfigEngine.deterministicNodeId("HK 01")
        val id2 = ConfigEngine.deterministicNodeId("  HK 01  ")
        assertTrue(id1.startsWith("n_") && id1.length == 18)
        assertEquals(id1, id2)

        val gid1 = ConfigEngine.deterministicGroupId("🚀 节点选择")
        val gid2 = ConfigEngine.deterministicGroupId("🚀 节点选择")
        assertTrue(gid1.startsWith("g_") && gid1.length == 18)
        assertEquals(gid1, gid2)

        val split1 = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "A")
        val split2 = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "B")
        assertEquals(split1.proxies.map { it.id }, split2.proxies.map { it.id })
        assertEquals(split1.proxyGroups.map { it.id }, split2.proxyGroups.map { it.id })
    }

    @Test
    fun reversibleDomainToIpHandlesAllProtocolsMultipleSwitchesAndRestore() {
        val tuicDisableSni = ConfigEngine.parseNodeFromYaml(
            "- {name: TUIC-NoSNI, type: tuic, server: tuic.example.com, port: 8443, uuid: u, password: p, disable-sni: true}"
        )
        val tuicIp = ConfigEngine.replaceNodeServerWithIp(tuicDisableSni, "203.0.113.10")
        assertEquals("tuic.example.com", tuicIp.originalDomain)
        assertNull(YamlCodec.parseMap(tuicIp.rawYaml)["sni"])

        // Switch IP a second time -> originalDomain must remain tuic.example.com
        val tuicIp2 = ConfigEngine.replaceNodeServerWithIp(tuicIp, "203.0.113.11")
        assertEquals("203.0.113.11", tuicIp2.server)
        assertEquals("tuic.example.com", tuicIp2.originalDomain)

        val restoredTuic = ConfigEngine.restoreNodeDomain(tuicIp2)!!
        assertEquals("tuic.example.com", restoredTuic.server)
        assertNull(restoredTuic.originalDomain)

        // HTTP TLS, SS obfs, H2, and XHTTP host preservation
        val ssObfs = ConfigEngine.parseNodeFromYaml(
            "- {name: SS-Obfs, type: ss, server: ss.example.com, port: 443, cipher: aes-128-gcm, password: p, plugin: obfs, plugin-opts: {mode: tls}}"
        )
        val ssIp = ConfigEngine.replaceNodeServerWithIp(ssObfs, "198.51.100.12")
        @Suppress("UNCHECKED_CAST")
        val pluginOpts = YamlCodec.parseMap(ssIp.rawYaml)["plugin-opts"] as Map<String, Any?>
        assertEquals("ss.example.com", pluginOpts["host"])

        val httpTls = ConfigEngine.parseNodeFromYaml(
            "- {name: HTTP-TLS, type: http, server: http.example.com, port: 443, tls: true}"
        )
        val httpIp = ConfigEngine.replaceNodeServerWithIp(httpTls, "198.51.100.13")
        assertEquals("http.example.com", YamlCodec.parseMap(httpIp.rawYaml)["sni"])

        val xhttpNode = ProxyUriParser.parse(
            "vless://11111111-2222-3333-4444-555555555555@xh.example.com:443?security=tls&type=xhttp&path=%2Fxh#XHTTP"
        )
        val xhttpIp = ConfigEngine.replaceNodeServerWithIp(xhttpNode, "198.51.100.14")
        @Suppress("UNCHECKED_CAST")
        val xhttpOpts = YamlCodec.parseMap(xhttpIp.rawYaml)["xhttp-opts"] as Map<String, Any?>
        assertEquals("xh.example.com", xhttpOpts["host"])

        // Batch restore
        val (restoredList, count) = ConfigEngine.restoreNodesDomain(listOf(tuicIp2, ssIp, xhttpIp))
        assertEquals(3, count)
        assertTrue(restoredList.all { it.originalDomain == null && !NodeNetworkTools.isIpAddress(it.server) })
    }

    @Test
    fun smartGroupIncludeAllProvidersProxyProviderMixinAndBrokenRulePruningWork() {
        val base = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "基底")
        val donorYaml = """
            proxy-providers:
              airport-a:
                type: http
                url: https://provider.example.com/a.yaml
                path: ./providers/a.yaml
                interval: 3600
              airport-b:
                type: http
                url: https://provider.example.com/b.yaml
                path: ./providers/b.yaml
                interval: 3600
            proxy-groups:
              - name: "🧠 智能节点"
                type: smart
                include-all-providers: true
                url: https://www.gstatic.com/generate_204
                interval: 180
              - name: "✈️ 机场A"
                type: url-test
                use:
                  - airport-a
            rules:
              - DOMAIN-SUFFIX,broken.example,不存在的策略组
              - DOMAIN-SUFFIX,valid.example,🧠 智能节点
              - MATCH,不存在的兜底组
        """.trimIndent()
        val donor = ConfigEngine.splitConfig(donorYaml, "Provider配置")

        // Mixin smart + include-all-providers group -> merges proxy-providers cleanly
        val (mixed, summary) = ConfigEngine.mixinFromDonor(
            target = base,
            donor = donor,
            selectedGroupNames = setOf("🧠 智能节点"),
            selectedRuleIds = donor.rules.map { it.id }.toSet()
        )
        assertEquals(1, summary.addedGroups)
        val baseMap = YamlCodec.parseMap(mixed.baseConfigYaml)
        @Suppress("UNCHECKED_CAST")
        val mergedProviders = baseMap["proxy-providers"] as Map<String, Any?>
        assertTrue("airport-a" in mergedProviders)
        assertTrue("airport-b" in mergedProviders)

        val compiled = YamlCodec.parseMap(ConfigEngine.compileConfig(mixed))
        @Suppress("UNCHECKED_CAST")
        val compiledGroups = compiled["proxy-groups"] as List<Map<String, Any?>>
        val smartGroup = compiledGroups.first { it["name"] == "🧠 智能节点" }
        assertEquals("smart", smartGroup["type"])
        assertEquals("https://www.gstatic.com/generate_204", smartGroup["url"])
        assertEquals(180, smartGroup["interval"])
        assertNull(smartGroup["proxies"]) // include-all-providers must not force DIRECT

        // Broken rule to nonexistent target is pruned; MATCH falls back cleanly
        @Suppress("UNCHECKED_CAST")
        val compiledRules = compiled["rules"] as List<String>
        assertFalse(compiledRules.any { it.contains("broken.example") })
        assertTrue(compiledRules.any { it == "DOMAIN-SUFFIX,valid.example,🧠 智能节点" })
        assertTrue(compiledRules.any { it == "MATCH,🚀 节点选择" })
    }

    @Test
    fun v2TemplatesTagFilteringBoardGroupRelayAndV1MigrationWorkCleanly() {
        var ws = ConfigEngine.defaultWorkspaceData()
        assertTrue(ws.templates.size >= 2)
        assertEquals(1, ws.outputs.size)

        val rawNodes = """
            ss://YWVzLTEyOC1nY206cGFzc3dvcmQ=@198.51.100.10:8388#香港专线01
            trojan://secret@203.0.113.20:443#日本家宽02
            vless://11111111-2222-3333-4444-555555555555@198.51.100.30:443?security=tls#美国落地03
        """.trimIndent()
        val parsed = ConfigEngine.parseSubscriptionNodes(rawNodes).nodes
        ws = ConfigEngine.addNodesToWorkspace(ws, parsed.take(2), listOf("机场A")).first
        ws = ConfigEngine.addNodesToWorkspace(ws, parsed.drop(2), listOf("家宽")).first
        assertEquals(3, ws.nodes.size)

        // 1. Tag filtering & template expansion
        val tpl = ws.templates[0]
        val tagOut = ws.outputs[0].copy(
            nodeSelectionMode = NodeSelectionMode.TAGS,
            selectedTags = listOf("机场A")
        )
        val compiledTag = ConfigEngine.compileOutputSubscription(tagOut, tpl, ws.nodes)
        assertTrue(compiledTag.contains("香港专线01"))
        assertTrue(compiledTag.contains("日本家宽02"))
        assertFalse(compiledTag.contains("美国落地03"))

        // 2. Board mode + group dialerProxyGroup injects dialer-proxy without mutating global node
        val boardGroup = ConfigEngine.buildProxyGroup(
            name = "🏠 链式出口",
            type = "select",
            proxies = listOf("美国落地03"),
            dialerProxyGroup = "🚀 节点选择"
        )
        val selectGroup = ConfigEngine.buildProxyGroup(
            name = "🚀 节点选择",
            type = "select",
            proxies = listOf("香港专线01", "🏠 链式出口")
        )
        val boardOut = tagOut.copy(
            nodeSelectionMode = NodeSelectionMode.ALL,
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(selectGroup, boardGroup)
        )
        val compiledBoard = ConfigEngine.compileOutputSubscription(boardOut, tpl, ws.nodes)
        assertTrue(compiledBoard.contains("dialer-proxy: 🚀 节点选择"))
        assertFalse(compiledBoard.contains("dialer-proxy-group"))
        assertNull(ws.nodes[2].dialerProxy)

        // 3. Auto region grouping & cascade rename
        val regionGroups = ConfigEngine.autoGroupNodesByRegion(ws.nodes)
        assertTrue(regionGroups.any { it.name == "🇭🇰 香港" })
        assertTrue(regionGroups.any { it.name == "🇯🇵 日本" })
        assertTrue(regionGroups.any { it.name == "🇺🇸 美国" })

        ws = ws.copy(outputs = listOf(boardOut))
        val targetId = ws.nodes[2].id
        val (renamedWs, renamedNode) = ConfigEngine.renameGlobalNodeCascade(ws, targetId, "美国住宅落地")
        assertEquals("美国住宅落地", renamedNode.name)
        assertTrue("美国住宅落地" in renamedWs.outputs[0].customGroups[1].proxies)

        val reorderedWs = ConfigEngine.reorderNodesByTagOrder(renamedWs, listOf("家宽", "机场A"))
        assertEquals("美国住宅落地", reorderedWs.nodes[0].name)

        // 4. v1 -> v2 migration
        val p1 = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "旧配置A", "https://example.com/sub.yaml")
        val (migrated, activeOutId) = ConfigEngine.migrateV1ProfilesToV2(listOf(p1), p1.meta.id)
        assertEquals(p1.proxies.size, migrated.nodes.size)
        assertEquals(1, migrated.templates.size)
        assertEquals(1, migrated.outputs.size)
        assertEquals(p1.meta.id, activeOutId)
        assertEquals(1, migrated.externalSubscriptions.size)
    }

    @Test
    fun v2CompileWithTemplatesDeduplicatesRulesOrdersMatchAndMergesRuleProviders() {
        val tplA = ConfigTemplate(
            id = "tpl_a",
            name = "模板A",
            baseConfigYaml = "mixed-port: 7890\n",
            proxyGroups = listOf(ConfigEngine.buildProxyGroup(name = "🚀 节点选择", type = "select", proxies = listOf("DIRECT"))),
            rules = listOf(
                RuleEntry(type = "DOMAIN-SUFFIX", payload = "openai.com", target = "🤖 AI"),
                RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择"),
                RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT")
            )
        )
        val tplB = ConfigTemplate(
            id = "tpl_b",
            name = "模板B",
            proxyGroups = listOf(ConfigEngine.buildProxyGroup(name = "🤖 AI", type = "select", proxies = listOf("DIRECT"))),
            ruleProvidersYaml = "custom_ai:\n  type: http\n  behavior: domain\n  url: https://example.com/ai.yaml\n  path: ./ruleset/ai.yaml\n  interval: 86400\n"
        )
        val out = OutputSubscription(
            id = "out_1",
            name = "组合订阅",
            templateId = "tpl_a",
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(tplA.proxyGroups[0], tplB.proxyGroups[0]),
            extraRules = listOf(
                RuleEntry(type = "DOMAIN-SUFFIX", payload = "openai.com", target = "🤖 AI"),
                RuleEntry(type = "RULE-SET", payload = "custom_ai", target = "🤖 AI"),
                RuleEntry(type = "MATCH", payload = "", target = "🤖 AI")
            )
        )
        val yaml = ConfigEngine.compileOutputSubscriptionWithTemplates(out, listOf(tplA, tplB), emptyList())
        assertEquals(1, Regex("DOMAIN-SUFFIX,openai\\.com,🤖 AI").findAll(yaml).count())
        assertEquals(1, Regex("MATCH,").findAll(yaml).count())
        assertTrue(yaml.contains("MATCH,🤖 AI"))
        assertTrue(yaml.contains("custom_ai:"))
        assertTrue(yaml.contains("RULE-SET,custom_ai,🤖 AI"))
        val cnIdx = yaml.indexOf("GEOIP,CN,DIRECT")
        val matchIdx = yaml.indexOf("MATCH,🤖 AI")
        assertTrue(cnIdx in 0 until matchIdx)
    }
}
