package com.configbox.app.engine

import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.configbox.app.model.OutputSubscription
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.WorkspaceData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigEngineRelayAndWorkbenchTest {

    @Test
    fun collectRelayCandidatesAggregatesAllOutputAndTemplateGroupsWithoutTruncationAndExcludesCycles() {
        val rawNodes = (1..18).joinToString("\n") { i ->
            "trojan://pass$i@n$i.example.com:443#节点-$i"
        }
        val parsed = ConfigEngine.parseSubscriptionNodes(rawNodes).nodes
        // Bind 节点-2 -> 节点-1 so selecting 节点-1 as exit must exclude both 节点-1 and 节点-2 (cycle prevention)
        val nodesWithChain = ConfigEngine.applyDialerProxy(parsed, setOf(parsed[1].id), parsed[0].name)

        val manyTemplateGroups = (1..15).map { idx ->
            ConfigEngine.buildProxyGroup(name = "模板组-$idx", type = "select", proxies = listOf("DIRECT"))
        }
        val tpl = ConfigTemplate(
            id = "tpl_many",
            name = "大模板",
            baseConfigYaml = ConfigEngine.defaultBaseYaml(),
            proxyGroups = manyTemplateGroups
        )
        val activeOut = OutputSubscription(
            id = "out_active",
            name = "主力配置",
            templateId = tpl.id,
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(
                ConfigEngine.buildProxyGroup(name = "🔗 自定义中转入口", type = "select", proxies = listOf("节点-3")),
                ConfigEngine.buildProxyGroup(name = "🇭🇰 自定义香港组", type = "url-test", proxies = listOf("节点-3"))
            )
        )
        val secondOut = OutputSubscription(
            id = "out_second",
            name = "备用配置",
            templateId = tpl.id,
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(
                ConfigEngine.buildProxyGroup(name = "🇸🇬 备用新加坡组", type = "select", proxies = listOf("节点-4"))
            )
        )
        val ws = WorkspaceData(
            nodes = nodesWithChain,
            templates = listOf(tpl),
            outputs = listOf(activeOut, secondOut)
        )

        val cands = ConfigEngine.collectRelayCandidates(
            workspace = ws,
            activeOutputId = activeOut.id,
            excludedNodeNames = setOf("节点-1")
        )

        // Active output custom groups come first, followed by other outputs & all 15 template groups (zero truncation!)
        assertEquals("🔗 自定义中转入口", cands.groups[0])
        assertEquals("🇭🇰 自定义香港组", cands.groups[1])
        assertTrue("🇸🇬 备用新加坡组" in cands.groups)
        assertTrue("模板组-15" in cands.groups)
        assertEquals(18, cands.groups.size)

        // Node candidates exclude self (节点-1) AND upstream cycle-creating 节点-2, while keeping all other 16 nodes
        assertFalse("节点-1" in cands.nodes)
        assertFalse("节点-2" in cands.nodes)
        assertTrue("节点-18" in cands.nodes)
        assertEquals(16, cands.nodes.size)
    }

    @Test
    fun manualAndTagsOutputModesAutoPullNodeDialerDependenciesWithoutDanglingRefs() {
        val rawNodes = """
            trojan://p1@hk.example.com:443#香港入口
            trojan://p2@sg.example.com:443#新加坡中跳
            socks5://u:p@198.51.100.8:1080#美国家宽落地
        """.trimIndent()
        var ws = ConfigEngine.defaultWorkspaceData()
        val parsed = ConfigEngine.parseSubscriptionNodes(rawNodes).nodes
        // Chain: 美国家宽落地 -> 新加坡中跳 -> 香港入口
        var nodes = ConfigEngine.applyDialerProxy(parsed, setOf(parsed[1].id), "香港入口")
        nodes = ConfigEngine.applyDialerProxy(nodes, setOf(parsed[2].id), "新加坡中跳")
        ws = ws.copy(
            nodes = listOf(
                nodes[0].copy(tags = listOf("机场")),
                nodes[1].copy(tags = listOf("机场")),
                nodes[2].copy(tags = listOf("家宽"))
            )
        )

        // User selects ONLY tag "家宽" (which contains only 美国家宽落地)
        val out = OutputSubscription(
            id = "out_home",
            name = "仅家宽",
            templateId = ws.templates[0].id,
            nodeSelectionMode = NodeSelectionMode.TAGS,
            selectedTags = listOf("家宽"),
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(
                ConfigEngine.buildProxyGroup(name = "🏠 家宽", type = "select", proxies = listOf("美国家宽落地"))
            )
        )

        val compiled = ConfigEngine.compileOutputSubscriptionWithTemplates(out, ws.templates, ws.nodes)
        val root = YamlCodec.parseMap(compiled)
        @Suppress("UNCHECKED_CAST")
        val proxies = root["proxies"] as List<Map<String, Any?>>
        val names = proxies.map { it["name"].toString() }.toSet()

        // Both transitive entry nodes MUST be present in proxies:
        assertTrue("美国家宽落地" in names)
        assertTrue("新加坡中跳" in names)
        assertTrue("香港入口" in names)

        val exitMap = proxies.first { it["name"] == "美国家宽落地" }
        val midMap = proxies.first { it["name"] == "新加坡中跳" }
        assertEquals("新加坡中跳", exitMap["dialer-proxy"])
        assertEquals("香港入口", midMap["dialer-proxy"])
    }

    @Test
    fun relayLoopBetweenExitNodeAndStrategyGroupIsPreventedAndTemplateRelayGroupAutoPulled() {
        val rawNodes = """
            trojan://p1@hk.example.com:443#香港专线
            trojan://p2@jp.example.com:443#日本高速
            socks5://u:p@198.51.100.9:1080#美国家宽
        """.trimIndent()
        val parsed = ConfigEngine.parseSubscriptionNodes(rawNodes).nodes
        // User sets 美国家宽 -> ♻️ 自动测速
        val nodes = ConfigEngine.applyDialerProxy(parsed, setOf(parsed[2].id), "♻️ 自动测速")
        val ws = ConfigEngine.defaultWorkspaceData().copy(nodes = nodes)
        val tpl = ws.templates[0] // 均衡分流 (♻️ 自动测速 has includeAllNodes = true)

        // Case 1: AUTO template expansion must NOT inject 美国家宽 into ♻️ 自动测速
        val expanded = ConfigEngine.expandTemplateGroups(tpl.proxyGroups, nodes)
        val autoSpeed = expanded.first { it.name == "♻️ 自动测速" }
        assertTrue("香港专线" in autoSpeed.proxies)
        assertTrue("日本高速" in autoSpeed.proxies)
        assertFalse("美国家宽" in autoSpeed.proxies)

        // Case 2: BOARD output omits ♻️ 自动测速, engine auto-pulls it from template without loop!
        val boardOut = OutputSubscription(
            id = "out_board",
            name = "自定义组",
            templateId = tpl.id,
            nodeSelectionMode = NodeSelectionMode.ALL,
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(
                ConfigEngine.buildProxyGroup(name = "🏠 落地", type = "select", proxies = listOf("美国家宽", "香港专线"))
            )
        )
        val compiled = ConfigEngine.compileOutputSubscriptionWithTemplates(boardOut, ws.templates, nodes)
        val root = YamlCodec.parseMap(compiled)
        @Suppress("UNCHECKED_CAST")
        val compiledProxies = root["proxies"] as List<Map<String, Any?>>
        @Suppress("UNCHECKED_CAST")
        val compiledGroups = root["proxy-groups"] as List<Map<String, Any?>>

        assertEquals("♻️ 自动测速", compiledProxies.first { it["name"] == "美国家宽" }["dialer-proxy"])
        val pulledAuto = compiledGroups.first { it["name"] == "♻️ 自动测速" }
        @Suppress("UNCHECKED_CAST")
        val pulledMembers = pulledAuto["proxies"] as List<String>
        assertTrue("香港专线" in pulledMembers)
        assertFalse("美国家宽" in pulledMembers)
    }

    @Test
    fun nodeToNodeCycleBreakingAndDanglingDialerStrippingKeepYamlValid() {
        val rawNodes = """
            trojan://p1@a.example.com:443#节点A
            trojan://p2@b.example.com:443#节点B
            trojan://p3@c.example.com:443#节点C
        """.trimIndent()
        var nodes = ConfigEngine.parseSubscriptionNodes(rawNodes).nodes
        // A -> B
        nodes = ConfigEngine.applyDialerProxy(nodes, setOf(nodes[0].id), "节点B")
        assertEquals("节点B", nodes[0].dialerProxy)
        // Now user flips direction: B -> A; A's reverse link must be cleared automatically
        nodes = ConfigEngine.applyDialerProxy(nodes, setOf(nodes[1].id), "节点A")
        assertEquals("节点A", nodes[1].dialerProxy)
        assertNull(nodes[0].dialerProxy)

        // Bind C to a nonexistent deleted group name -> compileConfig must strip dangling dialer-proxy
        nodes = ConfigEngine.applyDialerProxy(nodes, setOf(nodes[2].id), "已删除策略组")
        val out = OutputSubscription(
            id = "out_clean",
            name = "清理校验",
            nodeSelectionMode = NodeSelectionMode.ALL,
            groupMode = GroupOrchestrationMode.BOARD,
            customGroups = listOf(
                ConfigEngine.buildProxyGroup(name = "🚀 节点选择", type = "select", proxies = listOf("节点A", "节点B", "节点C"))
            ),
            extraRules = listOf(
                RuleEntry(type = "DOMAIN-SUFFIX", payload = "example.org", target = "🚀 节点选择"),
                RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
            )
        )
        val compiled = ConfigEngine.compileOutputSubscriptionWithTemplates(out, emptyList(), nodes)
        val root = YamlCodec.parseMap(compiled)
        @Suppress("UNCHECKED_CAST")
        val proxies = root["proxies"] as List<Map<String, Any?>>
        assertNull(proxies.first { it["name"] == "节点C" }["dialer-proxy"])
        assertEquals("节点A", proxies.first { it["name"] == "节点B" }["dialer-proxy"])
        assertNull(proxies.first { it["name"] == "节点A" }["dialer-proxy"])
    }
}
