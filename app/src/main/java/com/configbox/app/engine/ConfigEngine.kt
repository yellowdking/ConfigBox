package com.configbox.app.engine

import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.DonorSelection
import com.configbox.app.model.ExternalSubscription
import com.configbox.app.model.GlobalPoolNode
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.configbox.app.model.NodeSource
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.OutputSubscription
import com.configbox.app.model.ProfileMeta
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.SplitProfile
import com.configbox.app.model.WorkspaceData
import com.configbox.app.model.newShortId
import java.util.UUID

data class SubscriptionParseResult(
    val nodes: List<ProxyNode>,
    val skippedCount: Int = 0
)

data class SubscriptionSyncSummary(
    val totalNodes: Int,
    val addedCount: Int,
    val removedCount: Int,
    val skippedCount: Int
)

data class MixinSummary(
    val addedGroups: Int,
    val addedRules: Int,
    val addedProviders: Int
)

data class RelayCandidates(
    val groups: List<String>,
    val nodes: List<String>
)

/**
 * Core engine responsible for:
 * 1. Splitting an imported Clash/Mihomo YAML (or Base64/URI subscription) into independent modules.
 * 2. Managing primary and extra [NodeSubscription] sources without clobbering custom nodes,
 *    other subscriptions, custom proxy groups, rule edits, or node `dialer-proxy` bindings.
 * 3. Compiling all modules cleanly back into a valid Mihomo/Clash YAML without injecting hidden duplicate nodes or groups.
 */
object ConfigEngine {

    private val SPLIT_KEYS = setOf("proxies", "proxy-groups", "rules", "rule-providers")
    private val BUILTIN_POLICIES = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")
    private val PROBE_GROUP_TYPES = setOf("url-test", "fallback", "load-balance", "smart")

    private val NODE_ID_TAG = "configbox:node:".toByteArray(Charsets.UTF_8)
    private val GROUP_ID_TAG = "configbox:group:".toByteArray(Charsets.UTF_8)

    private fun fnv1aMix64(domainTag: ByteArray, text: String): ULong {
        var h: ULong = 0xcbf29ce484222325uL
        for (b in domainTag) {
            h = h xor b.toUByte().toULong()
            h *= 0x00000100000001b3uL
        }
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor b.toUByte().toULong()
            h *= 0x00000100000001b3uL
        }
        h = (h xor (h shr 30)) * 0xbf58476d1ce4e5b9uL
        h = (h xor (h shr 27)) * 0x94d049bb133111ebuL
        return h xor (h shr 31)
    }

    fun deterministicNodeId(name: String): String =
        String.format(java.util.Locale.ROOT, "n_%016x", fnv1aMix64(NODE_ID_TAG, name.trim()).toLong())

    fun deterministicGroupId(name: String): String =
        String.format(java.util.Locale.ROOT, "g_%016x", fnv1aMix64(GROUP_ID_TAG, name.trim()).toLong())

    private fun cleanNonIpDomain(domain: String?): String? =
        domain?.trim()?.takeIf { it.isNotEmpty() && !NodeNetworkTools.isIpAddress(it) }

    /**
     * Creates a clean blank [SplitProfile] with zero nodes so users can freely add nodes,
     * proxy groups, rules, or node subscriptions without first importing a config file.
     */
    fun createBlankProfile(
        profileName: String = "自建配置",
        withStarterTemplate: Boolean = true
    ): SplitProfile {
        val groups = if (withStarterTemplate) {
            listOf(
                buildProxyGroup(
                    name = "🚀 节点选择",
                    type = "select",
                    proxies = listOf("DIRECT")
                )
            )
        } else {
            emptyList()
        }
        val rules = if (withStarterTemplate) {
            listOf(
                RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true),
                RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"),
                RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
            )
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        val meta = ProfileMeta(
            name = profileName.trim().ifBlank { "自建配置" },
            subscriptionUrl = "",
            createdAt = now,
            updatedAt = now,
            nodeCount = 0,
            groupCount = groups.size,
            ruleCount = rules.size,
            relayBoundCount = 0,
            subscriptionCount = 0
        )
        return SplitProfile(
            meta = meta,
            baseConfigYaml = defaultBaseYaml(),
            proxies = emptyList(),
            proxyGroups = groups,
            rules = rules,
            ruleProvidersYaml = "",
            nodeSubscriptions = emptyList()
        )
    }

    fun splitConfig(
        rawYaml: String,
        profileName: String,
        subscriptionUrl: String = ""
    ): SplitProfile {
        val cleaned = rawYaml.removePrefix("\uFEFF").trim()
        if (cleaned.isBlank()) {
            return createBlankProfile(profileName.ifBlank { "空白配置" }, withStarterTemplate = false)
        }

        val parsedMap = runCatching { YamlCodec.parseMap(cleaned) }.getOrNull()

        // Detect a standalone single-node YAML map (has `type` & `server`, no top-level Clash sections)
        val looksLikeSingleProxyMap = parsedMap != null &&
            !parsedMap.containsKey("proxies") &&
            !parsedMap.containsKey("proxy-groups") &&
            !parsedMap.containsKey("rules") &&
            !parsedMap.containsKey("rule-providers") &&
            parsedMap.containsKey("type") &&
            parsedMap.containsKey("server")

        // If the imported text is a Clash/Mihomo YAML map (even with 0 proxies / pure rules / pure groups), split it losslessly.
        if (parsedMap != null && !looksLikeSingleProxyMap &&
            (parsedMap.containsKey("proxies") ||
                parsedMap.containsKey("proxy-groups") ||
                parsedMap.containsKey("rules") ||
                parsedMap.containsKey("rule-providers") ||
                !ProxyUriParser.looksLikeUriList(cleaned))
        ) {
            return splitClashMap(parsedMap, profileName, subscriptionUrl)
        }

        // Fallback: allow importing Base64 / plaintext URI subscription OR bare YAML node list / single node YAML.
        val parsed = runCatching {
            parseSubscriptionNodes(cleaned, subscriptionId = null, namePrefix = "")
        }.getOrElse {
            val yamlListNodes = parseNodesFromYaml(cleaned, source = NodeSource.CUSTOM, subscriptionId = null)
            SubscriptionParseResult(nodes = deduplicateNodes(yamlListNodes), skippedCount = 0)
        }
        val proxies = deduplicateNodes(parsed.nodes)
        val nodeNames = proxies.map { it.name }
        val autoGroup = buildProxyGroup(
            name = "♻️ 自动测速",
            type = "url-test",
            proxies = nodeNames
        )
        val selectGroup = buildProxyGroup(
            name = "🚀 节点选择",
            type = "select",
            proxies = listOf("♻️ 自动测速") + nodeNames + listOf("DIRECT")
        )
        val groups = listOf(selectGroup, autoGroup)
        val rules = listOf(
            RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true),
            RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"),
            RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
        )
        val now = System.currentTimeMillis()
        val meta = ProfileMeta(
            name = profileName.ifBlank { "订阅配置" },
            subscriptionUrl = subscriptionUrl.trim(),
            createdAt = now,
            updatedAt = now,
            nodeCount = proxies.size,
            groupCount = groups.size,
            ruleCount = rules.size,
            relayBoundCount = 0,
            subscriptionCount = 0
        )
        return SplitProfile(
            meta = meta,
            baseConfigYaml = defaultBaseYaml(),
            proxies = proxies,
            proxyGroups = groups,
            rules = rules,
            ruleProvidersYaml = "",
            nodeSubscriptions = emptyList()
        )
    }

    private fun splitClashMap(
        root: LinkedHashMap<String, Any?>,
        profileName: String,
        subscriptionUrl: String
    ): SplitProfile {
        val baseMap = LinkedHashMap<String, Any?>()
        for ((key, value) in root) {
            if (key !in SPLIT_KEYS) {
                baseMap[key] = value
            }
        }
        val baseYaml = if (baseMap.isEmpty()) defaultBaseYaml() else YamlCodec.dump(baseMap)

        val rawProxies = (root["proxies"] as? List<*>) ?: emptyList<Any?>()
        val parsedProxies = rawProxies.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            mapToProxyNode(map, NodeSource.SUBSCRIPTION, subscriptionId = null)
        }
        val proxies = deduplicateNodes(parsedProxies)

        val rawGroups = (root["proxy-groups"] as? List<*>) ?: emptyList<Any?>()
        val groups = rawGroups.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            mapToProxyGroup(map)
        }

        val rawRules = (root["rules"] as? List<*>) ?: emptyList<Any?>()
        val rules = rawRules.mapNotNull { item ->
            val line = item?.toString()?.trim()
            if (line.isNullOrBlank()) null else parseRuleLine(line)
        }

        val ruleProvidersMap = root["rule-providers"] as? Map<*, *>
        val ruleProvidersYaml = if (ruleProvidersMap != null && ruleProvidersMap.isNotEmpty()) {
            YamlCodec.dump(ruleProvidersMap)
        } else {
            ""
        }

        val now = System.currentTimeMillis()
        val meta = ProfileMeta(
            name = profileName.ifBlank { "未命名配置" },
            subscriptionUrl = subscriptionUrl.trim(),
            createdAt = now,
            updatedAt = now,
            nodeCount = proxies.size,
            groupCount = groups.size,
            ruleCount = rules.size,
            relayBoundCount = proxies.count { !it.dialerProxy.isNullOrBlank() },
            subscriptionCount = 0
        )

        return SplitProfile(
            meta = meta,
            baseConfigYaml = baseYaml,
            proxies = proxies,
            proxyGroups = groups,
            rules = rules,
            ruleProvidersYaml = ruleProvidersYaml,
            nodeSubscriptions = emptyList()
        )
    }

    /**
     * Parses nodes from a remote or pasted subscription payload.
     * Supports:
     * 1. Clash / Mihomo YAML (`proxies: [...]`)
     * 2. Plaintext newline-separated proxy URIs (`vless://`, `vmess://`, `trojan://`, `ss://`, `hy2://`, `socks5://`, `http://`)
     * 3. Base64-encoded proxy URI lists or Base64-encoded Clash YAML
     */
    fun parseSubscriptionNodes(
        rawContent: String,
        subscriptionId: String? = null,
        namePrefix: String = ""
    ): SubscriptionParseResult {
        val cleaned = rawContent.removePrefix("\uFEFF").trim()
        if (cleaned.isBlank()) {
            throw IllegalArgumentException("订阅内容为空")
        }

        // 1. Try Clash/Mihomo YAML with `proxies:`
        val yamlNodes = extractNodesFromClashYaml(cleaned, subscriptionId)
        if (yamlNodes != null) {
            if (yamlNodes.isEmpty()) {
                throw IllegalArgumentException("订阅 YAML 中未找到任何有效节点")
            }
            val prefixed = applyPrefixAndSubTag(yamlNodes, subscriptionId, namePrefix)
            return SubscriptionParseResult(nodes = deduplicateNodes(prefixed), skippedCount = 0)
        }

        // 2. Try plaintext URI lines
        if (ProxyUriParser.looksLikeUriList(cleaned)) {
            val (parsed, skipped) = ProxyUriParser.parseBatchLenient(cleaned)
            if (parsed.isNotEmpty()) {
                val tagged = applyPrefixAndSubTag(parsed, subscriptionId, namePrefix)
                return SubscriptionParseResult(nodes = deduplicateNodes(tagged), skippedCount = skipped)
            }
        }

        // 3. Try Base64-decoded payload (either URI list or Clash YAML)
        val decoded = ProxyUriParser.tryDecodeBase64Subscription(cleaned)
        if (!decoded.isNullOrBlank()) {
            val decodedYamlNodes = extractNodesFromClashYaml(decoded, subscriptionId)
            if (decodedYamlNodes != null && decodedYamlNodes.isNotEmpty()) {
                val prefixed = applyPrefixAndSubTag(decodedYamlNodes, subscriptionId, namePrefix)
                return SubscriptionParseResult(nodes = deduplicateNodes(prefixed), skippedCount = 0)
            }
            if (ProxyUriParser.looksLikeUriList(decoded)) {
                val (parsed, skipped) = ProxyUriParser.parseBatchLenient(decoded)
                if (parsed.isNotEmpty()) {
                    val tagged = applyPrefixAndSubTag(parsed, subscriptionId, namePrefix)
                    return SubscriptionParseResult(nodes = deduplicateNodes(tagged), skippedCount = skipped)
                }
            }
        }

        // 4. Try lenient YAML node list / single node YAML (handles bare `- name:` lists & misaligned snippets)
        val lenientRaw = runCatching {
            parseNodesFromYaml(cleaned, source = NodeSource.SUBSCRIPTION, subscriptionId = subscriptionId)
        }.getOrNull()
        if (!lenientRaw.isNullOrEmpty()) {
            val prefixed = applyPrefixAndSubTag(lenientRaw, subscriptionId, namePrefix)
            return SubscriptionParseResult(nodes = deduplicateNodes(prefixed), skippedCount = 0)
        }
        if (!decoded.isNullOrBlank()) {
            val lenientDecoded = runCatching {
                parseNodesFromYaml(decoded, source = NodeSource.SUBSCRIPTION, subscriptionId = subscriptionId)
            }.getOrNull()
            if (!lenientDecoded.isNullOrEmpty()) {
                val prefixed = applyPrefixAndSubTag(lenientDecoded, subscriptionId, namePrefix)
                return SubscriptionParseResult(nodes = deduplicateNodes(prefixed), skippedCount = 0)
            }
        }

        throw IllegalArgumentException("无法识别订阅格式（支持 Clash YAML、Base64 节点订阅及纯文本 URI 列表）")
    }

    private fun extractNodesFromClashYaml(text: String, subscriptionId: String?): List<ProxyNode>? {
        val map = runCatching { YamlCodec.parseMap(text) }.getOrNull() ?: return null
        val rawProxies = map["proxies"] as? List<*> ?: return null
        return rawProxies.mapNotNull { item ->
            val proxyMap = item as? Map<*, *> ?: return@mapNotNull null
            mapToProxyNode(proxyMap, NodeSource.SUBSCRIPTION, subscriptionId = subscriptionId)
        }
    }

    private fun applyPrefixAndSubTag(
        nodes: List<ProxyNode>,
        subscriptionId: String?,
        namePrefix: String
    ): List<ProxyNode> {
        val cleanPrefix = if (namePrefix.isBlank()) "" else namePrefix.trimStart()
        return nodes.map { node ->
            val targetName = if (cleanPrefix.isNotEmpty() && !node.name.startsWith(cleanPrefix)) {
                "$cleanPrefix${node.name}"
            } else {
                node.name
            }
            val tagged = node.copy(
                id = deterministicNodeId(node.name),
                source = NodeSource.SUBSCRIPTION,
                subscriptionId = subscriptionId
            )
            if (targetName != tagged.name) {
                updateNodeBasicFields(tagged, targetName, tagged.server, tagged.port, tagged.udp, tagged.dialerProxy)
            } else {
                tagged
            }
        }
    }

    /**
     * Refreshes ONLY primary-profile subscription nodes (`source == SUBSCRIPTION && subscriptionId == null`) while preserving:
     * - all user-added CUSTOM nodes
     * - all extra [NodeSubscription] nodes (`subscriptionId != null`)
     * - all existing `dialer-proxy` bindings by node name
     * - user-defined relative node order for surviving nodes
     * - all user-edited proxy-groups & rules
     */
    fun refreshSubscriptionNodes(
        existing: SplitProfile,
        freshRawYaml: String
    ): SplitProfile {
        val parsed = parseSubscriptionNodes(freshRawYaml, subscriptionId = null, namePrefix = "")
        val savedDialerByName = existing.proxies
            .filter { !it.dialerProxy.isNullOrBlank() }
            .associate { it.name to it.dialerProxy }

        val preservedOtherNodes = existing.proxies.filter {
            it.source == NodeSource.CUSTOM || it.subscriptionId != null
        }
        val reservedNames = preservedOtherNodes.map { it.name }.toMutableSet()

        val refreshedPrimaryNodes = parsed.nodes.map { candidate ->
            val unique = ensureUniqueNodeName(candidate, reservedNames)
            reservedNames.add(unique.name)
            val savedDialer = savedDialerByName[unique.name]
            if (!savedDialer.isNullOrBlank() && savedDialer != unique.name) {
                updateNodeBasicFields(unique, unique.name, unique.server, unique.port, unique.udp, savedDialer)
            } else {
                unique
            }
        }

        val combined = refreshedPrimaryNodes + preservedOtherNodes
        val existingOrder = existing.proxies.withIndex().associate { it.value.name to it.index }
        val mergedNodes = combined.sortedBy { existingOrder[it.name] ?: Int.MAX_VALUE }

        return existing.copy(
            proxies = mergedNodes,
            meta = existing.meta.copy(
                updatedAt = System.currentTimeMillis(),
                nodeCount = mergedNodes.size,
                groupCount = existing.proxyGroups.size,
                relayBoundCount = mergedNodes.count { !it.dialerProxy.isNullOrBlank() },
                subscriptionCount = existing.nodeSubscriptions.size
            )
        )
    }

    /**
     * Adds or refreshes an extra [NodeSubscription] on [existing]:
     * - Replaces ONLY nodes belonging to `subscription.id`
     * - Preserves primary subscription nodes, other node subscriptions, custom nodes, rules, and `dialer-proxy` bindings
     * - Automatically prunes removed nodes of this subscription from proxy groups
     * - Automatically appends fetched nodes to any proxy group listed in `subscription.autoAddToGroups`
     */
    fun applyNodeSubscription(
        existing: SplitProfile,
        subscription: NodeSubscription,
        rawContent: String
    ): Pair<SplitProfile, SubscriptionSyncSummary> {
        val parseResult = parseSubscriptionNodes(
            rawContent = rawContent,
            subscriptionId = subscription.id,
            namePrefix = subscription.namePrefix
        )

        val oldSubNodes = existing.proxies.filter { it.subscriptionId == subscription.id }
        val oldSubNames = oldSubNodes.map { it.name }.toSet()
        val savedDialerByName = oldSubNodes
            .filter { !it.dialerProxy.isNullOrBlank() }
            .associate { it.name to it.dialerProxy }

        val otherNodes = existing.proxies.filter { it.subscriptionId != subscription.id }
        val reservedNames = otherNodes.map { it.name }.toMutableSet()

        val syncedSubNodes = parseResult.nodes.map { candidate ->
            val unique = ensureUniqueNodeName(candidate, reservedNames)
            reservedNames.add(unique.name)
            val savedDialer = savedDialerByName[unique.name]
            if (!savedDialer.isNullOrBlank() && savedDialer != unique.name) {
                updateNodeBasicFields(unique, unique.name, unique.server, unique.port, unique.udp, savedDialer)
            } else {
                unique
            }
        }

        val newSubNames = syncedSubNodes.map { it.name }.toSet()
        val removedNames = oldSubNames - newSubNames
        val addedCount = (newSubNames - oldSubNames).size

        // Preserve relative order of surviving nodes; append newly discovered nodes cleanly
        val existingOrder = existing.proxies.withIndex().associate { it.value.name to it.index }
        val cleanedOtherNodes = if (removedNames.isEmpty()) {
            otherNodes
        } else {
            otherNodes.map { n ->
                if (n.dialerProxy in removedNames) {
                    updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null)
                } else {
                    n
                }
            }
        }
        val mergedNodes = (cleanedOtherNodes + syncedSubNodes)
            .sortedBy { existingOrder[it.name] ?: Int.MAX_VALUE }

        val targetGroups = subscription.autoAddToGroups.toSet()
        val syncedOrderedNames = syncedSubNodes.map { it.name }
        val updatedGroups = existing.proxyGroups.map { group ->
            var members = group.proxies
            var changed = false
            if (removedNames.isNotEmpty() && members.any { it in removedNames }) {
                members = members.filterNot { it in removedNames }
                changed = true
            }
            if (group.name in targetGroups) {
                val existingMemberSet = members.toSet()
                val toAppend = syncedOrderedNames.filter { it !in existingMemberSet }
                if (toAppend.isNotEmpty()) {
                    members = members + toAppend
                    changed = true
                }
            }
            if (changed) {
                buildProxyGroup(
                    id = group.id,
                    name = group.name,
                    type = group.type,
                    proxies = members,
                    url = group.url,
                    interval = group.interval,
                    existingRawYaml = group.rawYaml,
                    enabled = group.enabled
                )
            } else {
                group
            }
        }

        val now = System.currentTimeMillis()
        val updatedSub = subscription.copy(
            name = subscription.name.trim().ifBlank { "节点订阅" },
            url = subscription.url.trim(),
            namePrefix = if (subscription.namePrefix.isBlank()) "" else subscription.namePrefix.trimStart(),
            lastUpdatedAt = now,
            nodeCount = syncedSubNodes.size
        )
        val subExists = existing.nodeSubscriptions.any { it.id == updatedSub.id }
        val updatedSubs = if (subExists) {
            existing.nodeSubscriptions.map { if (it.id == updatedSub.id) updatedSub else it }
        } else {
            listOf(updatedSub) + existing.nodeSubscriptions
        }

        val updatedProfile = existing.copy(
            proxies = mergedNodes,
            proxyGroups = updatedGroups,
            nodeSubscriptions = updatedSubs,
            meta = existing.meta.copy(
                updatedAt = now,
                nodeCount = mergedNodes.size,
                groupCount = updatedGroups.size,
                relayBoundCount = mergedNodes.count { !it.dialerProxy.isNullOrBlank() },
                subscriptionCount = updatedSubs.size
            )
        )
        val summary = SubscriptionSyncSummary(
            totalNodes = syncedSubNodes.size,
            addedCount = addedCount,
            removedCount = removedNames.size,
            skippedCount = parseResult.skippedCount
        )
        return updatedProfile to summary
    }

    /**
     * Removes a [NodeSubscription] from [existing].
     * When [removeNodes] is true, its nodes are deleted and pruned from all proxy groups & dialer-proxy links.
     * When [removeNodes] is false, its nodes are kept and converted to [NodeSource.CUSTOM].
     */
    fun removeNodeSubscription(
        existing: SplitProfile,
        subscriptionId: String,
        removeNodes: Boolean
    ): SplitProfile {
        val remainingSubs = existing.nodeSubscriptions.filterNot { it.id == subscriptionId }
        val removedNames = if (removeNodes) {
            existing.proxies.filter { it.subscriptionId == subscriptionId }.map { it.name }.toSet()
        } else {
            emptySet()
        }

        val updatedNodes = if (removeNodes) {
            existing.proxies
                .filterNot { it.subscriptionId == subscriptionId }
                .map { n ->
                    if (n.dialerProxy in removedNames) {
                        updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null)
                    } else {
                        n
                    }
                }
        } else {
            existing.proxies.map { n ->
                if (n.subscriptionId == subscriptionId) {
                    n.copy(source = NodeSource.CUSTOM, subscriptionId = null)
                } else {
                    n
                }
            }
        }

        val updatedGroups = if (removedNames.isEmpty()) {
            existing.proxyGroups
        } else {
            existing.proxyGroups.map { group ->
                if (group.proxies.any { it in removedNames }) {
                    buildProxyGroup(
                        id = group.id,
                        name = group.name,
                        type = group.type,
                        proxies = group.proxies.filterNot { it in removedNames },
                        url = group.url,
                        interval = group.interval,
                        existingRawYaml = group.rawYaml,
                        enabled = group.enabled
                    )
                } else {
                    group
                }
            }
        }

        return existing.copy(
            proxies = updatedNodes,
            proxyGroups = updatedGroups,
            nodeSubscriptions = remainingSubs,
            meta = existing.meta.copy(
                updatedAt = System.currentTimeMillis(),
                nodeCount = updatedNodes.size,
                groupCount = updatedGroups.size,
                relayBoundCount = updatedNodes.count { !it.dialerProxy.isNullOrBlank() },
                subscriptionCount = remainingSubs.size
            )
        )
    }

    /**
     * Compiles all split modules cleanly into a ready-to-use Mihomo/Clash YAML.
     * `dialer-proxy` is emitted directly on each bound exit node; no extra hidden groups are added.
     */
    fun compileConfig(profile: SplitProfile): String {
        val output = LinkedHashMap<String, Any?>()

        val baseMap = YamlCodec.parseMap(profile.baseConfigYaml)
        output.putAll(baseMap)

        val enabledGroups = profile.proxyGroups.filter { it.enabled }
        val enabledGroupNames = enabledGroups.map { it.name }.toSet()
        val disabledGroupNames = profile.proxyGroups.filterNot { it.enabled }.map { it.name }.toSet()
        val proxyProviderNames = (baseMap["proxy-providers"] as? Map<*, *>)
            ?.keys
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.toSet()
            ?: emptySet()

        val compiledProxies = mutableListOf<LinkedHashMap<String, Any?>>()
        val validNodeNames = BUILTIN_POLICIES.toMutableSet()

        val uniqueNodes = sanitizeNodeDialerCycles(deduplicateNodes(profile.proxies))
        val allUniqueNodeNames = uniqueNodes.mapTo(HashSet()) { it.name }
        val validDialerTargets = allUniqueNodeNames + enabledGroupNames + proxyProviderNames
        val compiledDialerByNode = HashMap<String, String>()

        for (node in uniqueNodes) {
            val map = YamlCodec.parseMap(node.rawYaml)
            map["name"] = node.name
            map["type"] = node.type
            map["server"] = node.server
            map["port"] = node.port
            map["udp"] = node.udp
            val dialer = node.dialerProxy?.trim()?.takeIf {
                it.isNotBlank() &&
                    it != node.name &&
                    it !in disabledGroupNames &&
                    it in validDialerTargets
            }
            if (dialer != null) {
                map["dialer-proxy"] = dialer
                compiledDialerByNode[node.name] = dialer
            } else {
                map.remove("dialer-proxy")
            }
            map.remove("originalDomain")
            map.remove("original_domain")
            map.remove("original-domain")
            compiledProxies.add(map)
            validNodeNames.add(node.name)
        }
        output["proxies"] = compiledProxies

        val compiledGroups = mutableListOf<LinkedHashMap<String, Any?>>()
        for (group in enabledGroups) {
            val map = YamlCodec.parseMap(group.rawYaml)
            map["name"] = group.name
            map["type"] = group.type

            val hasDynamicProviders = hasDynamicGroupMembers(map)
            val filteredMembers = group.proxies
                .filter { member ->
                    (member in validNodeNames || (member in enabledGroupNames && member != group.name)) &&
                        compiledDialerByNode[member] != group.name
                }
                .distinct()

            if (filteredMembers.isNotEmpty()) {
                map["proxies"] = filteredMembers
            } else if (!hasDynamicProviders) {
                map["proxies"] = listOf("DIRECT")
            } else {
                map.remove("proxies")
            }

            if (group.type in PROBE_GROUP_TYPES) {
                map["url"] = group.url?.takeIf { it.isNotBlank() } ?: "https://www.gstatic.com/generate_204"
                map["interval"] = (group.interval ?: 300).coerceAtLeast(60)
            } else {
                map.remove("url")
                map.remove("interval")
            }
            compiledGroups.add(map)
        }
        output["proxy-groups"] = compiledGroups

        if (profile.ruleProvidersYaml.isNotBlank()) {
            val providersMap = YamlCodec.parseMap(profile.ruleProvidersYaml)
            if (providersMap.isNotEmpty()) {
                output["rule-providers"] = providersMap
            }
        }

        val validRuleTargets = enabledGroupNames + validNodeNames + proxyProviderNames + "GLOBAL"

        val fallbackTarget = enabledGroups.firstOrNull()?.name ?: "DIRECT"
        output["rules"] = profile.rules
            .filter { it.enabled }
            .mapNotNull { rule ->
                val target = rule.target.trim()
                val isDisabledTarget = target in disabledGroupNames
                val isBrokenTarget = !rule.type.equals("SUB-RULE", ignoreCase = true) &&
                    target.isNotEmpty() &&
                    target !in validRuleTargets
                if (isDisabledTarget || isBrokenTarget) {
                    if (rule.type.equals("MATCH", ignoreCase = true)) {
                        rule.copy(target = fallbackTarget).toClashRuleString()
                    } else {
                        null
                    }
                } else {
                    rule.toClashRuleString()
                }
            }

        return YamlCodec.dump(output)
    }

    /**
     * Builds or updates a [ProxyGroupEntry] with clean serialized YAML while losslessly
     * preserving extra Mihomo group fields (e.g. `icon`, `tolerance`, `filter`, `use`, `lazy`)
     * when [existingRawYaml] is provided.
     */
    fun buildProxyGroup(
        id: String = "",
        name: String,
        type: String,
        proxies: List<String>,
        url: String? = null,
        interval: Int? = null,
        existingRawYaml: String? = null,
        enabled: Boolean = true,
        includeAllNodes: Boolean = false,
        filterRegex: String = "",
        excludeRegex: String = "",
        dialerProxyGroup: String? = null
    ): ProxyGroupEntry {
        val cleanName = name.trim()
        val effectiveId = deterministicGroupId(cleanName)
        val cleanType = type.trim().ifBlank { "select" }
        val map = if (!existingRawYaml.isNullOrBlank()) {
            runCatching { YamlCodec.parseMap(existingRawYaml) }.getOrDefault(linkedMapOf())
        } else {
            linkedMapOf()
        }

        val hasDynamicProviders = hasDynamicGroupMembers(map)
        val distinctProxies = proxies.distinct()
        val cleanProxies = if (distinctProxies.isEmpty() && !hasDynamicProviders) {
            listOf("DIRECT")
        } else {
            distinctProxies
        }

        map["name"] = cleanName
        map["type"] = cleanType
        if (cleanProxies.isNotEmpty()) {
            map["proxies"] = cleanProxies
        } else {
            map.remove("proxies")
        }

        val effectiveUrl = if (cleanType in PROBE_GROUP_TYPES) {
            url?.trim()?.ifBlank { "https://www.gstatic.com/generate_204" }
                ?: "https://www.gstatic.com/generate_204"
        } else {
            null
        }
        val effectiveInterval = if (cleanType in PROBE_GROUP_TYPES) {
            (interval ?: 300).coerceAtLeast(60)
        } else {
            null
        }
        if (effectiveUrl != null) {
            map["url"] = effectiveUrl
        } else {
            map.remove("url")
        }
        if (effectiveInterval != null) {
            map["interval"] = effectiveInterval
        } else {
            map.remove("interval")
        }

        return ProxyGroupEntry(
            id = effectiveId,
            name = cleanName,
            type = cleanType,
            proxies = cleanProxies,
            url = effectiveUrl,
            interval = effectiveInterval,
            rawYaml = YamlCodec.dump(map),
            enabled = enabled,
            includeAllNodes = includeAllNodes,
            filterRegex = filterRegex.trim(),
            excludeRegex = excludeRegex.trim(),
            dialerProxyGroup = dialerProxyGroup?.trim()?.ifBlank { null }?.takeIf { it != cleanName }
        )
    }

    /**
     * Collects all available strategy group and node relay candidates across active/other outputs
     * and templates, deduplicating in priority order and filtering out self/cycle-creating nodes.
     */
    fun collectRelayCandidates(
        workspace: WorkspaceData,
        activeOutputId: String = "",
        excludedNodeNames: Set<String> = emptySet(),
        excludedGroupNames: Set<String> = emptySet()
    ): RelayCandidates {
        val disallowedGroups = BUILTIN_POLICIES + "GLOBAL" + excludedGroupNames
        val groupSet = LinkedHashSet<String>()

        fun addGroups(list: List<ProxyGroupEntry>) {
            list.filter { it.enabled }.forEach { g ->
                val clean = g.name.trim()
                if (clean.isNotEmpty() && clean !in disallowedGroups) groupSet.add(clean)
            }
            list.filterNot { it.enabled }.forEach { g ->
                val clean = g.name.trim()
                if (clean.isNotEmpty() && clean !in disallowedGroups) groupSet.add(clean)
            }
        }

        val activeOut = workspace.outputs.firstOrNull { it.id == activeOutputId }
            ?: workspace.outputs.firstOrNull()
        if (activeOut != null) {
            if (activeOut.groupMode == GroupOrchestrationMode.BOARD && activeOut.customGroups.isNotEmpty()) {
                addGroups(activeOut.customGroups)
            } else {
                val boundTpl = workspace.templates.firstOrNull { it.id == activeOut.templateId }
                    ?: workspace.templates.firstOrNull()
                if (boundTpl != null) addGroups(boundTpl.proxyGroups)
            }
        }

        for (out in workspace.outputs) {
            if (out.id != activeOut?.id && out.customGroups.isNotEmpty()) {
                addGroups(out.customGroups)
            }
        }
        for (tpl in workspace.templates) {
            addGroups(tpl.proxyGroups)
        }

        val dialerByName = workspace.nodes.associate { it.name to it.dialerProxy?.trim()?.ifBlank { null } }
        fun reachesExcluded(startName: String): Boolean {
            var cur: String? = dialerByName[startName]
            val visited = HashSet<String>()
            while (cur != null && visited.add(cur)) {
                if (cur in excludedNodeNames) return true
                cur = dialerByName[cur]
            }
            return false
        }

        val nodeSet = LinkedHashSet<String>()
        for (n in workspace.nodes) {
            val clean = n.name.trim()
            if (clean.isNotEmpty() && clean !in excludedNodeNames && !reachesExcluded(clean)) {
                nodeSet.add(clean)
            }
        }

        return RelayCandidates(
            groups = groupSet.toList(),
            nodes = nodeSet.toList()
        )
    }

    /**
     * Checks whether binding any node in [sourceNames] to [targetDialer] would form a node-to-node cycle.
     */
    fun wouldCreateNodeRelayCycle(
        nodes: List<ProxyNode>,
        sourceNames: Set<String>,
        targetDialer: String?
    ): Boolean {
        val cleanTarget = targetDialer?.trim()?.ifBlank { null } ?: return false
        if (cleanTarget in sourceNames) return true
        val dialerByName = nodes.associate { it.name to it.dialerProxy?.trim()?.ifBlank { null } }
        var cur: String? = cleanTarget
        val visited = HashSet<String>()
        while (cur != null && visited.add(cur)) {
            if (cur in sourceNames) return true
            cur = dialerByName[cur]
        }
        return false
    }

    /**
     * Detects and breaks any node-to-node `dialer-proxy` cycles deterministically.
     * Nodes in [protectedNames] keep their new binding when breaking a cycle with another node.
     */
    fun sanitizeNodeDialerCycles(
        nodes: List<ProxyNode>,
        protectedNames: Set<String> = emptySet()
    ): List<ProxyNode> {
        if (nodes.isEmpty()) return nodes
        val dialerByName = LinkedHashMap<String, String?>()
        for (n in nodes) {
            dialerByName[n.name] = n.dialerProxy?.trim()?.ifBlank { null }
        }
        val toClear = HashSet<String>()
        for (node in nodes) {
            val start = node.name
            var cur = dialerByName[start]
            val path = mutableListOf(start)
            val seen = hashSetOf(start)
            while (cur != null) {
                if (cur in seen) {
                    val cycleStart = path.indexOf(cur)
                    val cycleNodes = if (cycleStart >= 0) path.subList(cycleStart, path.size) else path
                    val victim = cycleNodes.firstOrNull { it !in protectedNames } ?: cycleNodes.last()
                    toClear.add(victim)
                    dialerByName[victim] = null
                    break
                }
                if (!dialerByName.containsKey(cur)) break
                seen.add(cur)
                path.add(cur)
                cur = dialerByName[cur]
            }
        }
        if (toClear.isEmpty()) return nodes
        return nodes.map { n ->
            if (n.name in toClear) updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null) else n
        }
    }

    /**
     * Directly binds (or clears) `dialer-proxy` on the specified exit node IDs.
     * Prevents self-referencing and multi-hop circular `dialer-proxy` loops.
     */
    fun applyDialerProxy(
        nodes: List<ProxyNode>,
        exitNodeIds: Set<String>,
        entryProxy: String?
    ): List<ProxyNode> {
        val cleanEntry = entryProxy?.trim()?.ifBlank { null }
        val exitNames = nodes.filter { it.id in exitNodeIds }.mapTo(HashSet()) { it.name }
        val updated = nodes.map { node ->
            if (node.id in exitNodeIds) {
                val safeEntry = cleanEntry?.takeIf { it != node.name }
                updateNodeBasicFields(node, node.name, node.server, node.port, node.udp, safeEntry)
            } else {
                node
            }
        }
        return if (cleanEntry != null) {
            sanitizeNodeDialerCycles(updated, protectedNames = exitNames)
        } else {
            updated
        }
    }

    /**
     * Ensures [candidate] has a name that does not collide with [existingNames].
     */
    fun ensureUniqueNodeName(candidate: ProxyNode, existingNames: Set<String>): ProxyNode {
        val baseName = candidate.name.trim()
        if (baseName.isNotEmpty() && baseName !in existingNames) {
            return candidate.copy(
                id = deterministicNodeId(baseName),
                name = baseName,
                originalDomain = if (NodeNetworkTools.isIpAddress(candidate.server)) {
                    cleanNonIpDomain(candidate.originalDomain)
                } else {
                    null
                }
            )
        }
        val stem = baseName.ifEmpty { "节点" }
        var idx = 2
        var unique = "$stem ($idx)"
        while (unique in existingNames) {
            idx++
            unique = "$stem ($idx)"
        }
        return updateNodeBasicFields(
            candidate,
            newName = unique,
            newServer = candidate.server,
            newPort = candidate.port,
            newUdp = candidate.udp,
            newDialerProxy = candidate.dialerProxy
        )
    }

    fun deduplicateNodes(nodes: List<ProxyNode>): List<ProxyNode> {
        val seen = mutableSetOf<String>()
        return nodes.map { node ->
            val unique = ensureUniqueNodeName(node, seen)
            seen.add(unique.name)
            unique
        }
    }

    fun normalizeProxyGroups(groups: List<ProxyGroupEntry>): List<ProxyGroupEntry> {
        val seen = mutableSetOf<String>()
        return groups.mapNotNull { g ->
            val cleanName = g.name.trim()
            if (cleanName.isEmpty() || !seen.add(cleanName)) {
                null
            } else {
                g.copy(id = deterministicGroupId(cleanName), name = cleanName)
            }
        }
    }

    private fun hasDynamicGroupMembers(map: Map<String, Any?>): Boolean {
        val useList = map["use"] as? List<*>
        val includeAll = map["include-all"]?.toString()?.toBooleanStrictOrNull() == true
        val includeAllProxies = map["include-all-proxies"]?.toString()?.toBooleanStrictOrNull() == true
        val includeAllProviders = map["include-all-providers"]?.toString()?.toBooleanStrictOrNull() == true
        return !useList.isNullOrEmpty() || includeAll || includeAllProxies || includeAllProviders
    }

    fun parseRuleLine(line: String): RuleEntry {
        val parts = line.split(",").map { it.trim() }.filterIndexed { idx, s -> idx < 3 || s.isNotEmpty() }
        return when {
            parts.size >= 4 -> RuleEntry(
                type = parts[0],
                payload = parts[1],
                target = parts[2],
                noResolve = parts.drop(3).any { it.equals("no-resolve", ignoreCase = true) }
            )
            parts.size == 3 -> RuleEntry(
                type = parts[0],
                payload = parts[1],
                target = parts[2],
                noResolve = false
            )
            parts.size == 2 -> RuleEntry(
                type = parts[0],
                payload = "",
                target = parts[1],
                noResolve = false
            )
            else -> RuleEntry(
                type = "MATCH",
                payload = "",
                target = parts.firstOrNull().orEmpty().ifBlank { "DIRECT" },
                noResolve = false
            )
        }
    }

    private data class YamlContainerFrame(
        val key: String,
        val sourceIndent: Int,
        val outLevel: Int
    )

    private val STRICT_TOP_LEVEL_PROXY_KEYS = setOf(
        "name", "type", "uuid", "alterid", "cipher", "password", "udp",
        "sni", "servername", "client-fingerprint", "network", "flow",
        "dialer-proxy", "username", "tfo", "mptcp", "ip-version",
        "interface-name", "routing-mark", "plugin", "plugin-opts",
        "ws-opts", "grpc-opts", "h2-opts", "http-opts", "xhttp-opts", "splithttp-opts",
        "reality-opts", "smux", "ech-opts", "ss-opts", "brutal-opts", "obfs-opts",
        "obfs", "obfs-password", "up", "down",
        "auth", "auth-str", "auth_str", "ports", "mport", "hop-interval",
        "congestion-controller", "udp-relay-mode", "reduce-rtt", "disable-sni",
        "alpn", "private-key", "peers", "ip", "ipv6", "mtu", "token",
        "protocol-param", "obfs-param", "encryption", "packet-encoding", "xudp"
    )

    private val KNOWN_FIX_COLON_KEYS = STRICT_TOP_LEVEL_PROXY_KEYS + setOf(
        "server", "port", "tls", "skip-cert-verify", "fingerprint",
        "path", "host", "public-key", "short-id", "grpc-service-name", "mode"
    )

    private val YAML_KEY_VALUE_REGEX = Regex("""^([A-Za-z0-9_.-]+)\s*:(.*)$""")
    private val YAML_FULLWIDTH_COLON_REGEX = Regex("""^(\s*(?:-\s+)?)([A-Za-z0-9_.-]+)：(.*)$""")
    private val YAML_TIGHT_COLON_REGEX = Regex("""^(\s*(?:-\s+)?)([A-Za-z0-9_.-]+):([^\s/].*)$""")
    private val YAML_LIST_KEY_OR_FLOW_REGEX = Regex("""^\s*-\s+(?:([A-Za-z0-9_.-]+)\s*:|\{)""")

    fun parseNodeFromYaml(
        yamlText: String,
        source: NodeSource = NodeSource.CUSTOM,
        subscriptionId: String? = null
    ): ProxyNode {
        return parseNodesFromYaml(yamlText, source, subscriptionId).first()
    }

    /**
     * Leniently parses one or more Clash/Mihomo proxy nodes from user-pasted YAML.
     * Supports:
     * - Standard single-node YAML maps
     * - Leading `- ` list items (single or multiple nodes) or `proxies:` wrappers
     * - Misaligned / ragged indentation, tabs, full-width colons, and Markdown code fences
     * - Inline flow maps (`- {name: ..., ...}` or `{name: ..., ...}`)
     * - Unquoted special characters in `name:` (e.g. `[HK] 01: VIP`)
     */
    fun parseNodesFromYaml(
        yamlText: String,
        source: NodeSource = NodeSource.CUSTOM,
        subscriptionId: String? = null
    ): List<ProxyNode> {
        val cleaned = sanitizeRawNodeYaml(yamlText)
        if (cleaned.isBlank()) {
            throw IllegalArgumentException("请输入节点 YAML 内容")
        }

        // Stage 1: Try lossless standard SnakeYAML parse across all documents
        val strictNodes = runCatching {
            val docs = YamlCodec.parseAll(cleaned)
            val extracted = mutableListOf<ProxyNode>()
            for (doc in docs) {
                extractNodesFromParsedObject(doc, source, subscriptionId, extracted)
            }
            extracted
        }.getOrNull()

        if (!strictNodes.isNullOrEmpty() && strictNodes.all { isValidParsedNode(it) }) {
            return strictNodes
        }

        // Stage 2: Split & repair misaligned / ragged / list-prefixed / inline-flow node blocks
        val chunks = splitIntoNodeChunks(cleaned.lines())
        val repaired = mutableListOf<ProxyNode>()
        for (chunk in chunks) {
            val parsed = parseSingleNodeChunk(chunk, source, subscriptionId)
            if (parsed != null && isValidParsedNode(parsed)) {
                repaired.add(parsed)
            }
        }

        if (repaired.isNotEmpty()) {
            return repaired
        }

        throw IllegalArgumentException("未能识别有效节点 YAML，请确认包含 name / type / server / port 字段")
    }

    private fun isValidParsedNode(node: ProxyNode): Boolean {
        if (node.name.isBlank() || node.server.isBlank()) return false
        if (node.type.equals("unknown", ignoreCase = true) || node.type.isBlank()) return false
        // Reject mangled YAML where misaligned lines were folded into `name` scalar
        if (node.name.contains('\n') || node.name.contains(" server:") || node.name.contains(" type:")) return false
        return true
    }

    private fun sanitizeRawNodeYaml(raw: String): String {
        var text = raw.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
        // Strip optional markdown code fences (```yaml ... ```)
        if (text.startsWith("```")) {
            val lines = text.lines().toMutableList()
            if (lines.isNotEmpty() && lines.first().trimStart().startsWith("```")) {
                lines.removeAt(0)
            }
            if (lines.isNotEmpty() && lines.last().trim() == "```") {
                lines.removeAt(lines.lastIndex)
            }
            text = lines.joinToString("\n")
        }
        return text.lines().joinToString("\n") { rawLine ->
            // Normalize leading non-breaking / ideographic spaces and tabs
            val sb = StringBuilder()
            var i = 0
            while (i < rawLine.length) {
                when (rawLine[i]) {
                    ' ' -> sb.append(' ')
                    '\t' -> sb.append("  ")
                    '\u00A0', '\u3000' -> sb.append(' ')
                    else -> break
                }
                i++
            }
            sb.append(rawLine.substring(i).trimEnd())
            var line = sb.toString()

            // Normalize full-width colon after an ASCII YAML key (e.g. `name：香港`)
            val fwMatch = YAML_FULLWIDTH_COLON_REGEX.matchEntire(line)
            if (fwMatch != null) {
                line = "${fwMatch.groupValues[1]}${fwMatch.groupValues[2]}: ${fwMatch.groupValues[3].trimStart()}"
            } else if (!line.trimStart().startsWith("{") && !line.trimStart().startsWith("- {")) {
                // Fix missing space after colon on known proxy keys (e.g. `server:1.2.3.4`, `port:443`)
                val tightMatch = YAML_TIGHT_COLON_REGEX.matchEntire(line)
                if (tightMatch != null && tightMatch.groupValues[2].lowercase() in KNOWN_FIX_COLON_KEYS) {
                    line = "${tightMatch.groupValues[1]}${tightMatch.groupValues[2]}: ${tightMatch.groupValues[3]}"
                }
            }
            line
        }
    }

    private fun extractNodesFromParsedObject(
        parsed: Any?,
        source: NodeSource,
        subscriptionId: String?,
        out: MutableList<ProxyNode>
    ) {
        when (parsed) {
            is Map<*, *> -> {
                val proxiesObj = parsed["proxies"]
                if (proxiesObj is List<*>) {
                    for (item in proxiesObj) {
                        if (item is Map<*, *>) {
                            mapToProxyNode(item, source, subscriptionId)?.let { out.add(it) }
                        }
                    }
                } else {
                    mapToProxyNode(parsed, source, subscriptionId)?.let { out.add(it) }
                }
            }
            is List<*> -> {
                for (item in parsed) {
                    if (item is Map<*, *>) {
                        mapToProxyNode(item, source, subscriptionId)?.let { out.add(it) }
                    }
                }
            }
        }
    }

    private fun splitIntoNodeChunks(rawLines: List<String>): List<List<String>> {
        val lines = rawLines.dropWhile { it.isBlank() || it.trimStart().startsWith("#") }.toMutableList()
        if (lines.isNotEmpty() && lines.first().trim().equals("proxies:", ignoreCase = true)) {
            lines.removeAt(0)
        }

        val chunks = mutableListOf<MutableList<String>>()
        var current = mutableListOf<String>()
        var currentHasName = false
        var currentHasCoreField = false

        fun flushCurrent() {
            if (current.any { it.isNotBlank() && !it.trimStart().startsWith("#") }) {
                chunks.add(current)
            }
            current = mutableListOf()
            currentHasName = false
            currentHasCoreField = false
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            if (trimmed == "---" || trimmed == "...") {
                flushCurrent()
                continue
            }

            // Standalone inline flow object (e.g. `- {name: ...}` or `{name: ...}`)
            val withoutDash = if (trimmed.startsWith("-")) trimmed.removePrefix("-").trimStart() else trimmed
            if (withoutDash.startsWith("{") && withoutDash.endsWith("}")) {
                flushCurrent()
                chunks.add(mutableListOf(withoutDash))
                continue
            }

            val listKeyMatch = YAML_LIST_KEY_OR_FLOW_REGEX.find(line)
            if (listKeyMatch != null) {
                val keyAfterDash = listKeyMatch.groupValues[1].lowercase()
                val startsNewNode = current.isNotEmpty() && (
                    keyAfterDash == "name" ||
                        keyAfterDash.isEmpty() ||
                        (currentHasName && currentHasCoreField && keyAfterDash in STRICT_TOP_LEVEL_PROXY_KEYS)
                    )
                if (startsNewNode) {
                    flushCurrent()
                }
                if (keyAfterDash == "name") currentHasName = true
                if (keyAfterDash == "server" || keyAfterDash == "type") currentHasCoreField = true
                current.add(line)
                continue
            }

            val kvMatch = YAML_KEY_VALUE_REGEX.matchEntire(trimmed)
            val key = kvMatch?.groupValues?.get(1)?.lowercase()
            if (key == "name" && currentHasName && currentHasCoreField) {
                flushCurrent()
            }
            if (key == "name") currentHasName = true
            if (key == "server" || key == "type") currentHasCoreField = true
            current.add(line)
        }
        flushCurrent()
        return chunks
    }

    private fun parseSingleNodeChunk(
        chunkLines: List<String>,
        source: NodeSource,
        subscriptionId: String?
    ): ProxyNode? {
        if (chunkLines.isEmpty()) return null

        // Sub-try 2a: Inline flow map `{name: ..., type: ..., ...}`
        if (chunkLines.size == 1) {
            val one = chunkLines.first().trim().removePrefix("-").trimStart()
            if (one.startsWith("{") && one.endsWith("}")) {
                val parsed = runCatching { YamlCodec.parseAny(one) as? Map<*, *> }.getOrNull()
                val node = parsed?.let { mapToProxyNode(it, source, subscriptionId) }
                if (node != null && isValidParsedNode(node)) return node
            }
        }

        // Sub-try 2b: First-line-shifted dedent (handles `- name: ...` or unindented first line + indented rest)
        run {
            val firstStripped = stripLeadingDash(chunkLines.first()).trimStart()
            val tailLines = chunkLines.drop(1)
            val minTailIndent = tailLines
                .filter { it.isNotBlank() }
                .minOfOrNull { leadingSpaces(it) } ?: 0
            val candidateLines = buildList {
                add(quoteUnsafeScalarIfNeeded(firstStripped))
                tailLines.forEach { t ->
                    val dedented = if (t.length >= minTailIndent) t.substring(minTailIndent) else t.trimStart()
                    add(quoteUnsafeScalarIfNeeded(dedented))
                }
            }
            val parsed = runCatching { YamlCodec.parseAny(candidateLines.joinToString("\n")) as? Map<*, *> }.getOrNull()
            val node = parsed?.let { mapToProxyNode(it, source, subscriptionId) }
            if (node != null && isValidParsedNode(node)) return node
        }

        // Sub-try 2c: Full structural re-indenter for arbitrarily ragged / misaligned lines
        val rebuilt = rebuildRaggedNodeYaml(chunkLines)
        val parsedRebuilt = runCatching { YamlCodec.parseAny(rebuilt) as? Map<*, *> }.getOrNull()
        val rebuiltNode = parsedRebuilt?.let { mapToProxyNode(it, source, subscriptionId) }
        if (rebuiltNode != null && isValidParsedNode(rebuiltNode)) return rebuiltNode

        return null
    }

    private fun rebuildRaggedNodeYaml(chunkLines: List<String>): String {
        val out = mutableListOf<String>()
        val stack = ArrayDeque<YamlContainerFrame>()

        chunkLines.forEachIndexed { idx, rawLine ->
            val effectiveLine = if (idx == 0) stripLeadingDash(rawLine) else rawLine
            val rawIndent = leadingSpaces(effectiveLine)
            val trimmed = effectiveLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed

            if (trimmed.startsWith("- ") || trimmed == "-") {
                val level = stack.lastOrNull()?.outLevel ?: 0
                if (level > 0) {
                    out.add("  ".repeat(level) + trimmed)
                } else {
                    val stripped = trimmed.removePrefix("-").trimStart()
                    if (stripped.isNotEmpty()) {
                        out.add(quoteUnsafeScalarIfNeeded(stripped))
                    }
                }
                return@forEachIndexed
            }

            val kvMatch = YAML_KEY_VALUE_REGEX.matchEntire(trimmed)
            if (kvMatch != null) {
                val key = kvMatch.groupValues[1]
                val keyLower = key.lowercase()
                val rawVal = kvMatch.groupValues[2]

                val isDefiniteTopLevel = keyLower in STRICT_TOP_LEVEL_PROXY_KEYS ||
                    ((keyLower == "server" || keyLower == "port") && stack.none { it.key == "peers" }) ||
                    ((keyLower == "tls" || keyLower == "skip-cert-verify" || keyLower == "fingerprint") &&
                        stack.none { it.key == "plugin-opts" })

                if (isDefiniteTopLevel) {
                    stack.clear()
                } else {
                    while (stack.isNotEmpty() && rawIndent <= stack.last().sourceIndent) {
                        stack.removeLast()
                    }
                }

                val outLevel = stack.lastOrNull()?.outLevel ?: 0
                out.add("  ".repeat(outLevel) + formatKeyValueLine(key, rawVal))

                if (rawVal.trim().isEmpty()) {
                    stack.addLast(YamlContainerFrame(keyLower, rawIndent, outLevel + 1))
                }
            } else {
                val outLevel = stack.lastOrNull()?.outLevel ?: 0
                out.add("  ".repeat(outLevel) + trimmed)
            }
        }
        return out.joinToString("\n")
    }

    private fun stripLeadingDash(line: String): String {
        val indent = leadingSpaces(line)
        val trimmed = line.substring(indent)
        return if (trimmed.startsWith("- ")) {
            " ".repeat(indent + 2) + trimmed.removePrefix("- ")
        } else {
            line
        }
    }

    private fun leadingSpaces(line: String): Int {
        var count = 0
        while (count < line.length && line[count] == ' ') count++
        return count
    }

    private fun quoteUnsafeScalarIfNeeded(line: String): String {
        val indent = leadingSpaces(line)
        val trimmed = line.substring(indent)
        if (trimmed.startsWith("- ") || trimmed.startsWith("#")) return line
        val kvMatch = YAML_KEY_VALUE_REGEX.matchEntire(trimmed) ?: return line
        return " ".repeat(indent) + formatKeyValueLine(kvMatch.groupValues[1], kvMatch.groupValues[2])
    }

    private fun formatKeyValueLine(key: String, rawVal: String): String {
        val trimmedVal = rawVal.trim()
        if (trimmedVal.isEmpty()) return "$key:"
        val isDoubleQuoted = trimmedVal.length >= 2 && trimmedVal.startsWith("\"") && trimmedVal.endsWith("\"")
        val isSingleQuoted = trimmedVal.length >= 2 && trimmedVal.startsWith("'") && trimmedVal.endsWith("'")
        if (isDoubleQuoted || isSingleQuoted) return "$key: $trimmedVal"

        val keyLower = key.lowercase()
        val isFlowMap = trimmedVal.startsWith("{") && trimmedVal.endsWith("}")
        val isFlowList = trimmedVal.startsWith("[") && trimmedVal.endsWith("]")

        val needsQuote = if (keyLower == "name") {
            val first = trimmedVal.first()
            first in setOf('[', '{', '@', '`', '*', '&', '!', '%', '|', '>', '?', '-', ':', '#', ',') ||
                trimmedVal.contains(": ") ||
                trimmedVal.contains(" #")
        } else {
            if (isFlowMap || isFlowList) {
                false
            } else {
                val first = trimmedVal.first()
                first in setOf('@', '`', '*', '&', '%', '[', '{') ||
                    trimmedVal.contains(": ")
            }
        }

        return if (needsQuote) {
            val escaped = trimmedVal.replace("\\", "\\\\").replace("\"", "\\\"")
            "$key: \"$escaped\""
        } else {
            "$key: $trimmedVal"
        }
    }

    fun updateNodeBasicFields(
        node: ProxyNode,
        newName: String,
        newServer: String,
        newPort: Int,
        newUdp: Boolean,
        newDialerProxy: String?
    ): ProxyNode {
        val cleanName = newName.trim()
        val cleanServer = newServer.trim()
        val safeDialer = newDialerProxy?.trim()?.ifBlank { null }?.takeIf { it != cleanName }
        val map = YamlCodec.parseMap(node.rawYaml)
        map["name"] = cleanName
        if (node.type.isNotBlank() && !map.containsKey("type")) {
            map["type"] = node.type
        }
        map["server"] = cleanServer
        map["port"] = newPort
        map["udp"] = newUdp
        if (safeDialer != null) {
            map["dialer-proxy"] = safeDialer
        } else {
            map.remove("dialer-proxy")
        }
        val preservedOriginal = if (NodeNetworkTools.isIpAddress(cleanServer)) {
            cleanNonIpDomain(node.originalDomain)
        } else {
            null
        }
        return node.copy(
            id = deterministicNodeId(cleanName),
            name = cleanName,
            server = cleanServer,
            port = newPort,
            udp = newUdp,
            dialerProxy = safeDialer,
            originalDomain = preservedOriginal,
            rawYaml = YamlCodec.dump(map)
        )
    }

    fun isRestorableIpNode(node: ProxyNode): Boolean =
        NodeNetworkTools.isIpAddress(node.server) && cleanNonIpDomain(node.originalDomain) != null

    /**
     * Replaces a node's domain [ProxyNode.server] with [resolvedIp] while preserving
     * [ProxyNode.originalDomain] (even across multiple IP switches) and injecting TLS SNI / Host
     * headers if unset, so TLS/CDN handshakes continue working seamlessly after Domain -> IP.
     */
    fun replaceNodeServerWithIp(node: ProxyNode, resolvedIp: String): ProxyNode {
        val cleanIp = resolvedIp.trim().removePrefix("[").removeSuffix("]").trim()
        require(cleanIp.isNotEmpty()) { "目标 IP 不能为空" }
        val oldServer = node.server.trim()
        val wasDomain = oldServer.isNotEmpty() && !NodeNetworkTools.isIpAddress(oldServer)
        val preservedDomain = if (wasDomain) oldServer else cleanNonIpDomain(node.originalDomain)

        val map = YamlCodec.parseMap(node.rawYaml)
        if (node.name.isNotBlank() && !map.containsKey("name")) map["name"] = node.name.trim()
        if (node.type.isNotBlank() && !map.containsKey("type")) map["type"] = node.type.trim()
        map["server"] = cleanIp
        if (!map.containsKey("port")) map["port"] = node.port
        if (!map.containsKey("udp")) map["udp"] = node.udp
        node.dialerProxy?.trim()?.takeIf { it.isNotEmpty() }?.let { dp ->
            if (!map.containsKey("dialer-proxy")) map["dialer-proxy"] = dp
        }

        if (preservedDomain != null) {
            val typeLower = node.type.lowercase()
            val tlsEnabled = map["tls"]?.toString()?.toBooleanStrictOrNull() == true || map["reality-opts"] != null
            when (typeLower) {
                "trojan", "hysteria2", "hysteria", "tuic", "anytls" -> {
                    val disableSni = typeLower == "tuic" &&
                        (map["disable-sni"]?.toString()?.toBooleanStrictOrNull() == true)
                    val existingSni = map["sni"]?.toString()?.trim()
                    if (!disableSni && existingSni.isNullOrEmpty()) {
                        map["sni"] = preservedDomain
                    }
                }
                "vless", "vmess" -> {
                    if (tlsEnabled) {
                        val existingServerName = map["servername"]?.toString()?.trim()
                        val existingSni = map["sni"]?.toString()?.trim()
                        if (existingServerName.isNullOrEmpty() && existingSni.isNullOrEmpty()) {
                            map["servername"] = preservedDomain
                        }
                    }
                }
                "http", "socks5" -> {
                    if (tlsEnabled) {
                        val existingSni = map["sni"]?.toString()?.trim()
                        if (existingSni.isNullOrEmpty()) {
                            map["sni"] = preservedDomain
                        }
                    }
                }
                "ss" -> {
                    val pluginLower = map["plugin"]?.toString()?.trim()?.lowercase().orEmpty()
                    if (pluginLower in setOf("obfs", "simple-obfs", "v2ray-plugin", "shadow-tls")) {
                        @Suppress("UNCHECKED_CAST")
                        val pluginOpts = (map["plugin-opts"] as? MutableMap<String, Any?>)
                            ?: linkedMapOf<String, Any?>().also { map["plugin-opts"] = it }
                        val hasHost = pluginOpts.entries.any { (k, v) ->
                            k.equals("host", ignoreCase = true) && !v?.toString()?.trim().isNullOrEmpty()
                        }
                        if (!hasHost) {
                            pluginOpts["host"] = preservedDomain
                        }
                    }
                }
            }

            when (map["network"]?.toString()?.trim()?.lowercase()) {
                "ws" -> {
                    @Suppress("UNCHECKED_CAST")
                    val wsOpts = (map["ws-opts"] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { map["ws-opts"] = it }
                    @Suppress("UNCHECKED_CAST")
                    val headers = (wsOpts["headers"] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { wsOpts["headers"] = it }
                    val hasHost = headers.entries.any { (k, v) ->
                        k.equals("Host", ignoreCase = true) && !v?.toString()?.trim().isNullOrEmpty()
                    }
                    if (!hasHost) {
                        headers["Host"] = preservedDomain
                    }
                }
                "h2" -> {
                    @Suppress("UNCHECKED_CAST")
                    val h2Opts = (map["h2-opts"] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { map["h2-opts"] = it }
                    val hasHost = when (val existing = h2Opts["host"]) {
                        is List<*> -> existing.any { !it?.toString()?.trim().isNullOrEmpty() }
                        else -> !existing?.toString()?.trim().isNullOrEmpty()
                    }
                    if (!hasHost) {
                        h2Opts["host"] = listOf(preservedDomain)
                    }
                }
                "http" -> {
                    @Suppress("UNCHECKED_CAST")
                    val httpOpts = (map["http-opts"] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { map["http-opts"] = it }
                    @Suppress("UNCHECKED_CAST")
                    val headers = (httpOpts["headers"] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { httpOpts["headers"] = it }
                    val hasHost = headers.entries.any { (k, v) ->
                        if (!k.equals("Host", ignoreCase = true)) false
                        else when (v) {
                            is List<*> -> v.any { !it?.toString()?.trim().isNullOrEmpty() }
                            else -> !v?.toString()?.trim().isNullOrEmpty()
                        }
                    }
                    if (!hasHost) {
                        headers["Host"] = listOf(preservedDomain)
                    }
                }
                "xhttp", "splithttp" -> {
                    val optsKey = if (map.containsKey("splithttp-opts") && !map.containsKey("xhttp-opts")) {
                        "splithttp-opts"
                    } else {
                        "xhttp-opts"
                    }
                    @Suppress("UNCHECKED_CAST")
                    val opts = (map[optsKey] as? MutableMap<String, Any?>)
                        ?: linkedMapOf<String, Any?>().also { map[optsKey] = it }
                    val existingHost = opts["host"]?.toString()?.trim()
                    if (existingHost.isNullOrEmpty()) {
                        opts["host"] = preservedDomain
                    }
                }
            }
        }

        return node.copy(
            id = deterministicNodeId(node.name),
            server = cleanIp,
            originalDomain = preservedDomain,
            rawYaml = YamlCodec.dump(map)
        )
    }

    /**
     * Restores a converted IP node back to its [ProxyNode.originalDomain], clearing `originalDomain`.
     * Returns `null` if the node has no recorded non-IP `originalDomain`.
     */
    fun restoreNodeDomain(node: ProxyNode): ProxyNode? {
        val orig = cleanNonIpDomain(node.originalDomain) ?: return null
        val map = YamlCodec.parseMap(node.rawYaml)
        if (node.name.isNotBlank() && !map.containsKey("name")) map["name"] = node.name.trim()
        if (node.type.isNotBlank() && !map.containsKey("type")) map["type"] = node.type.trim()
        map["server"] = orig
        if (!map.containsKey("port")) map["port"] = node.port
        if (!map.containsKey("udp")) map["udp"] = node.udp
        node.dialerProxy?.trim()?.takeIf { it.isNotEmpty() }?.let { dp ->
            if (!map.containsKey("dialer-proxy")) map["dialer-proxy"] = dp
        }
        return node.copy(
            id = deterministicNodeId(node.name),
            server = orig,
            originalDomain = null,
            rawYaml = YamlCodec.dump(map)
        )
    }

    fun restoreNodesDomain(
        nodes: List<ProxyNode>,
        nodeIds: Set<String>? = null
    ): Pair<List<ProxyNode>, Int> {
        var restoredCount = 0
        val updated = nodes.map { node ->
            val match = nodeIds == null || node.id in nodeIds || node.name in nodeIds
            if (match) {
                val restored = restoreNodeDomain(node)
                if (restored != null) {
                    restoredCount++
                    restored
                } else {
                    node
                }
            } else {
                node
            }
        }
        return updated to restoredCount
    }

    fun replaceNodesServerWithIp(
        nodes: List<ProxyNode>,
        ipByNodeId: Map<String, String>
    ): Pair<List<ProxyNode>, Int> {
        var convertedCount = 0
        val updated = nodes.map { node ->
            val targetIp = ipByNodeId[node.id]?.trim()?.takeIf { it.isNotEmpty() }
            if (targetIp != null) {
                convertedCount++
                replaceNodeServerWithIp(node, targetIp)
            } else {
                node
            }
        }
        return updated to convertedCount
    }

    /**
     * Copies [node] into [targetProfile] as a standalone [NodeSource.CUSTOM] node with
     * automatic name deduplication and optional insertion into [targetGroups].
     */
    fun copyNodeToProfile(
        targetProfile: SplitProfile,
        node: ProxyNode,
        targetGroups: List<String> = emptyList()
    ): Pair<SplitProfile, ProxyNode> {
        val validTargetEntries = targetProfile.proxyGroups.map { it.name }.toSet() +
            targetProfile.proxies.map { it.name }.toSet()
        val preservedDialer = node.dialerProxy?.takeIf { it in validTargetEntries && it != node.name }
        val baseCopy = updateNodeBasicFields(
            node = node.copy(
                id = deterministicNodeId(node.name),
                source = NodeSource.CUSTOM,
                subscriptionId = null
            ),
            newName = node.name,
            newServer = node.server,
            newPort = node.port,
            newUdp = node.udp,
            newDialerProxy = preservedDialer
        )
        val existingNames = targetProfile.proxies.map { it.name }.toSet()
        val uniqueNode = ensureUniqueNodeName(baseCopy, existingNames)
        val newProxies = listOf(uniqueNode) + targetProfile.proxies

        val groupSet = targetGroups.toSet()
        val updatedGroups = if (groupSet.isEmpty()) {
            targetProfile.proxyGroups
        } else {
            targetProfile.proxyGroups.map { group ->
                if (group.name in groupSet && uniqueNode.name !in group.proxies) {
                    buildProxyGroup(
                        id = group.id,
                        name = group.name,
                        type = group.type,
                        proxies = group.proxies + uniqueNode.name,
                        url = group.url,
                        interval = group.interval,
                        existingRawYaml = group.rawYaml,
                        enabled = group.enabled
                    )
                } else {
                    group
                }
            }
        }

        val updatedTarget = targetProfile.copy(
            proxies = newProxies,
            proxyGroups = updatedGroups,
            meta = targetProfile.meta.copy(
                updatedAt = System.currentTimeMillis(),
                nodeCount = newProxies.size,
                groupCount = updatedGroups.size,
                relayBoundCount = newProxies.count { !it.dialerProxy.isNullOrBlank() },
                subscriptionCount = targetProfile.nodeSubscriptions.size
            )
        )
        return updatedTarget to uniqueNode
    }

    /**
     * Aggregates all nodes across every imported profile into a unified Global Node Pool.
     * Source (non-composed) profiles take canonical ownership first; duplicate copies already
     * pulled into composed profiles are deduplicated by (name, type, server, port).
     */
    fun buildGlobalNodePool(allProfiles: List<SplitProfile>): List<GlobalPoolNode> {
        val ordered = allProfiles.sortedBy { if (it.meta.isComposed) 1 else 0 }
        val seenFingerprints = mutableSetOf<String>()
        val seenOriginAndName = mutableSetOf<String>()
        val result = mutableListOf<GlobalPoolNode>()
        for (profile in ordered) {
            for (node in profile.proxies) {
                val originId = node.originProfileId?.takeIf { it.isNotBlank() } ?: profile.meta.id
                val originName = node.originProfileName?.takeIf { it.isNotBlank() } ?: profile.meta.name
                val originKey = "$originId::${node.name.trim()}"
                // If a source (non-composed) profile already provides this origin node,
                // skip stale copies carried inside composed profiles even after server/port updates.
                if (profile.meta.isComposed && originKey in seenOriginAndName) continue
                val fp = "${node.name.trim()}|${node.type.lowercase()}|${node.server.lowercase()}|${node.port}"
                if (!seenFingerprints.add(fp)) continue
                seenOriginAndName.add(originKey)
                val key = "${profile.meta.id}::${node.id}"
                result.add(
                    GlobalPoolNode(
                        key = key,
                        node = node.copy(originProfileId = originId, originProfileName = originName),
                        originProfileId = originId,
                        originProfileName = originName
                    )
                )
            }
        }
        return result
    }

    /**
     * Composes a brand-new custom [SplitProfile] from:
     * 1. A chosen [baseProfile] in the Config Pool (providing `baseConfigYaml`, `ruleProvidersYaml`, and optional base groups/rules)
     * 2. Cherry-picked proxy groups & rules from any number of [donors] in the Config Pool (automatically merging referenced `RULE-SET` providers & inserting rules before `MATCH`)
     * 3. Chosen nodes from the Global Node Pool ([selectedPoolNodes]), optionally auto-populating [autoPopulateGroups].
     */
    fun composeCustomProfile(
        profileName: String,
        baseProfile: SplitProfile,
        includeBaseGroups: Boolean = true,
        includeBaseRules: Boolean = true,
        donors: List<DonorSelection> = emptyList(),
        selectedPoolNodes: List<GlobalPoolNode>,
        autoPopulateGroups: Set<String> = emptySet()
    ): SplitProfile {
        val seenNames = mutableSetOf<String>()
        val pickedNodes = selectedPoolNodes.map { poolNode ->
            val rawCopy = poolNode.node.copy(
                id = deterministicNodeId(poolNode.node.name),
                source = NodeSource.CUSTOM,
                subscriptionId = null,
                originProfileId = poolNode.originProfileId,
                originProfileName = poolNode.originProfileName
            )
            val unique = ensureUniqueNodeName(rawCopy, seenNames)
            seenNames.add(unique.name)
            unique
        }
        val pickedNodeNames = pickedNodes.map { it.name }

        // Build merged proxy groups (losslessly preserving Mihomo extra YAML fields)
        val mergedGroups = mutableListOf<ProxyGroupEntry>()
        val existingGroupNames = mutableSetOf<String>()
        var mergedBaseConfigYaml = baseProfile.baseConfigYaml

        if (includeBaseGroups) {
            for (g in baseProfile.proxyGroups) {
                if (existingGroupNames.add(g.name)) {
                    mergedGroups.add(g.copy(id = deterministicGroupId(g.name)))
                }
            }
        }
        for (donor in donors) {
            val donorAddedGroups = mutableListOf<ProxyGroupEntry>()
            for (g in donor.donorProfile.proxyGroups) {
                if (g.name in donor.selectedGroupNames && existingGroupNames.add(g.name)) {
                    val copyGroup = g.copy(id = deterministicGroupId(g.name))
                    mergedGroups.add(copyGroup)
                    donorAddedGroups.add(copyGroup)
                }
            }
            if (donorAddedGroups.isNotEmpty()) {
                mergedBaseConfigYaml = mergeReferencedProxyProviders(
                    targetBaseYaml = mergedBaseConfigYaml,
                    importedGroups = donorAddedGroups,
                    donorBaseYaml = donor.donorProfile.baseConfigYaml
                )
            }
        }

        // If user opted not to include any groups at all, create a sensible default select group
        if (mergedGroups.isEmpty() && pickedNodeNames.isNotEmpty()) {
            val defaultGroup = buildProxyGroup(
                name = "🚀 节点选择",
                type = "select",
                proxies = pickedNodeNames + listOf("DIRECT")
            )
            mergedGroups.add(defaultGroup)
            existingGroupNames.add(defaultGroup.name)
        }

        // Auto-populate selected groups with the picked nodes (and clean stale node names from base/donor)
        val validNamesForGroups = BUILTIN_POLICIES + existingGroupNames + pickedNodeNames.toSet()
        val finalGroups = mergedGroups.map { group ->
            val surviving = group.proxies.filter { it in validNamesForGroups }
            val members = if (group.name in autoPopulateGroups) {
                (surviving + pickedNodeNames).distinct()
            } else {
                surviving.distinct()
            }
            buildProxyGroup(
                id = group.id,
                name = group.name,
                type = group.type,
                proxies = members,
                url = group.url,
                interval = group.interval,
                existingRawYaml = group.rawYaml,
                enabled = group.enabled
            )
        }

        // Sanitize dialer-proxy on picked nodes so only valid target names in the new profile are kept
        val validDialerTargets = existingGroupNames + pickedNodeNames.toSet()
        val finalNodes = pickedNodes.map { node ->
            if (!node.dialerProxy.isNullOrBlank() && node.dialerProxy !in validDialerTargets) {
                updateNodeBasicFields(node, node.name, node.server, node.port, node.udp, null)
            } else {
                node
            }
        }

        // Build merged rules (cherry-picked donor rules inserted strictly BEFORE MATCH)
        var finalRules = if (includeBaseRules) {
            baseProfile.rules.map { it.copy(id = UUID.randomUUID().toString().take(8)) }
        } else {
            emptyList()
        }

        val providersMap = if (baseProfile.ruleProvidersYaml.isNotBlank()) {
            runCatching { YamlCodec.parseMap(baseProfile.ruleProvidersYaml) }.getOrDefault(linkedMapOf())
        } else {
            linkedMapOf()
        }

        for (donor in donors) {
            val chosenRules = donor.donorProfile.rules
                .filter { it.id in donor.selectedRuleIds }
                .map { it.copy(id = UUID.randomUUID().toString().take(8)) }
            if (chosenRules.isNotEmpty()) {
                finalRules = insertRulesBeforeMatch(finalRules, chosenRules)
                mergeReferencedRuleProviders(providersMap, chosenRules, donor.donorProfile.ruleProvidersYaml)
            }
        }

        if (finalRules.isEmpty() && finalGroups.isNotEmpty()) {
            finalRules = listOf(
                RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true),
                RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"),
                RuleEntry(type = "MATCH", payload = "", target = finalGroups.first().name)
            )
        }

        val mergedProvidersYaml = if (providersMap.isNotEmpty()) YamlCodec.dump(providersMap) else ""
        val now = System.currentTimeMillis()
        val meta = ProfileMeta(
            name = profileName.trim().ifBlank { "${baseProfile.meta.name} · 定制" },
            subscriptionUrl = "",
            createdAt = now,
            updatedAt = now,
            nodeCount = finalNodes.size,
            groupCount = finalGroups.size,
            ruleCount = finalRules.size,
            relayBoundCount = finalNodes.count { !it.dialerProxy.isNullOrBlank() },
            subscriptionCount = 0,
            isComposed = true,
            baseProfileName = baseProfile.meta.name
        )

        return SplitProfile(
            meta = meta,
            baseConfigYaml = mergedBaseConfigYaml,
            proxies = finalNodes,
            proxyGroups = finalGroups,
            rules = finalRules,
            ruleProvidersYaml = mergedProvidersYaml,
            nodeSubscriptions = emptyList()
        )
    }

    /**
     * Mixes cherry-picked proxy groups and rules (plus referenced `RULE-SET` providers)
     * from [donor] into an existing [target] profile without clobbering existing edits.
     */
    fun mixinFromDonor(
        target: SplitProfile,
        donor: SplitProfile,
        selectedGroupNames: Set<String>,
        selectedRuleIds: Set<String>,
        autoPopulateWithCurrentNodes: Boolean = false
    ): Pair<SplitProfile, MixinSummary> {
        val currentNodeNames = target.proxies.map { it.name }
        val existingGroupNames = target.proxyGroups.map { it.name }.toMutableSet()
        val addedGroups = mutableListOf<ProxyGroupEntry>()

        for (g in donor.proxyGroups) {
            if (g.name in selectedGroupNames && existingGroupNames.add(g.name)) {
                val members = if (autoPopulateWithCurrentNodes && currentNodeNames.isNotEmpty()) {
                    (g.proxies.filter { it in BUILTIN_POLICIES || it in existingGroupNames } + currentNodeNames).distinct()
                } else {
                    g.proxies
                }
                addedGroups.add(
                    buildProxyGroup(
                        name = g.name,
                        type = g.type,
                        proxies = members,
                        url = g.url,
                        interval = g.interval,
                        existingRawYaml = g.rawYaml
                    )
                )
            }
        }
        val mergedGroups = target.proxyGroups + addedGroups

        val chosenRules = donor.rules
            .filter { it.id in selectedRuleIds }
            .map { it.copy(id = UUID.randomUUID().toString().take(8)) }
        val beforeRuleCount = target.rules.size
        val mergedRules = if (chosenRules.isNotEmpty()) {
            insertRulesBeforeMatch(target.rules, chosenRules)
        } else {
            target.rules
        }
        val addedRuleCount = mergedRules.size - beforeRuleCount

        val providersMap = if (target.ruleProvidersYaml.isNotBlank()) {
            runCatching { YamlCodec.parseMap(target.ruleProvidersYaml) }.getOrDefault(linkedMapOf())
        } else {
            linkedMapOf()
        }
        val beforeProviderCount = providersMap.size
        if (chosenRules.isNotEmpty()) {
            mergeReferencedRuleProviders(providersMap, chosenRules, donor.ruleProvidersYaml)
        }
        val addedProviders = providersMap.size - beforeProviderCount
        val mergedProvidersYaml = if (providersMap.isNotEmpty()) YamlCodec.dump(providersMap) else ""
        val mergedBaseConfigYaml = if (addedGroups.isNotEmpty()) {
            mergeReferencedProxyProviders(
                targetBaseYaml = target.baseConfigYaml,
                importedGroups = addedGroups,
                donorBaseYaml = donor.baseConfigYaml
            )
        } else {
            target.baseConfigYaml
        }

        val updated = target.copy(
            baseConfigYaml = mergedBaseConfigYaml,
            proxyGroups = mergedGroups,
            rules = mergedRules,
            ruleProvidersYaml = mergedProvidersYaml,
            meta = target.meta.copy(
                updatedAt = System.currentTimeMillis(),
                groupCount = mergedGroups.size,
                ruleCount = mergedRules.size
            )
        )
        return updated to MixinSummary(
            addedGroups = addedGroups.size,
            addedRules = addedRuleCount,
            addedProviders = addedProviders
        )
    }

    /**
     * Refreshes matching nodes in [target] from the latest definitions in [globalPool]
     * while preserving each node's custom `dialer-proxy` binding, order, groups, and rules.
     */
    fun syncNodesFromPool(
        target: SplitProfile,
        globalPool: List<GlobalPoolNode>
    ): Pair<SplitProfile, Int> {
        val externalPool = globalPool.filterNot { it.key.startsWith("${target.meta.id}::") }
        val byOriginAndName = LinkedHashMap<String, GlobalPoolNode>()
        val byName = LinkedHashMap<String, GlobalPoolNode>()
        for (entry in externalPool) {
            byOriginAndName.putIfAbsent("${entry.originProfileId}::${entry.node.name}", entry)
            byName.putIfAbsent(entry.node.name, entry)
        }
        var syncedCount = 0

        val refreshedNodes = target.proxies.map { node ->
            val match = node.originProfileId?.let { byOriginAndName["$it::${node.name}"] }
                ?: byName[node.name]
            if (match != null && match.originProfileId != target.meta.id) {
                val fresh = match.node
                val merged = updateNodeBasicFields(
                    node = fresh.copy(
                        id = node.id,
                        source = node.source,
                        subscriptionId = node.subscriptionId,
                        originProfileId = match.originProfileId,
                        originProfileName = match.originProfileName
                    ),
                    newName = node.name,
                    newServer = fresh.server,
                    newPort = fresh.port,
                    newUdp = fresh.udp,
                    newDialerProxy = node.dialerProxy
                )
                if (merged.rawYaml != node.rawYaml ||
                    merged.server != node.server ||
                    merged.port != node.port ||
                    merged.originalDomain != node.originalDomain
                ) {
                    syncedCount++
                }
                merged
            } else {
                node
            }
        }

        val updated = target.copy(
            proxies = refreshedNodes,
            meta = target.meta.copy(
                updatedAt = System.currentTimeMillis(),
                nodeCount = refreshedNodes.size,
                relayBoundCount = refreshedNodes.count { !it.dialerProxy.isNullOrBlank() }
            )
        )
        return updated to syncedCount
    }

    private fun insertRulesBeforeMatch(existing: List<RuleEntry>, incoming: List<RuleEntry>): List<RuleEntry> {
        val seenKeys = existing.map { it.toClashRuleString().lowercase() }.toMutableSet()
        val uniqueIncoming = incoming.filter { rule ->
            seenKeys.add(rule.toClashRuleString().lowercase())
        }
        if (uniqueIncoming.isEmpty()) return existing
        val matchIdx = existing.indexOfFirst { it.type.equals("MATCH", ignoreCase = true) }
        return if (matchIdx >= 0) {
            existing.subList(0, matchIdx) + uniqueIncoming + existing.subList(matchIdx, existing.size)
        } else {
            existing + uniqueIncoming
        }
    }

    private fun mergeReferencedRuleProviders(
        targetProviders: LinkedHashMap<String, Any?>,
        rules: List<RuleEntry>,
        donorProvidersYaml: String
    ) {
        if (donorProvidersYaml.isBlank()) return
        val neededProviders = rules
            .filter { it.type.equals("RULE-SET", ignoreCase = true) && it.payload.isNotBlank() }
            .map { it.payload.trim() }
            .toSet()
        if (neededProviders.isEmpty()) return
        val donorMap = runCatching { YamlCodec.parseMap(donorProvidersYaml) }.getOrNull() ?: return
        for (providerName in neededProviders) {
            if (providerName !in targetProviders && providerName in donorMap) {
                targetProviders[providerName] = YamlCodec.deepCopy(donorMap[providerName])
            }
        }
    }

    private fun mergeReferencedProxyProviders(
        targetBaseYaml: String,
        importedGroups: List<ProxyGroupEntry>,
        donorBaseYaml: String
    ): String {
        if (importedGroups.isEmpty() || donorBaseYaml.isBlank()) return targetBaseYaml
        val donorBaseMap = runCatching { YamlCodec.parseMap(donorBaseYaml) }.getOrNull() ?: return targetBaseYaml
        val donorProviders = donorBaseMap["proxy-providers"] as? Map<*, *> ?: return targetBaseYaml
        if (donorProviders.isEmpty()) return targetBaseYaml

        var includeAllProviders = false
        val neededProviders = linkedSetOf<String>()
        for (group in importedGroups) {
            val gMap = runCatching { YamlCodec.parseMap(group.rawYaml) }.getOrNull() ?: continue
            val incAll = gMap["include-all"]?.toString()?.toBooleanStrictOrNull() == true
            val incAllProviders = gMap["include-all-providers"]?.toString()?.toBooleanStrictOrNull() == true
            if (incAll || incAllProviders) {
                includeAllProviders = true
                break
            }
            val useList = gMap["use"] as? List<*>
            useList?.forEach { item ->
                val pName = item?.toString()?.trim()
                if (!pName.isNullOrEmpty()) neededProviders.add(pName)
            }
        }

        if (!includeAllProviders && neededProviders.isEmpty()) return targetBaseYaml

        val targetBaseMap = runCatching { YamlCodec.parseMap(targetBaseYaml) }.getOrDefault(linkedMapOf())
        val existingProviders = LinkedHashMap<String, Any?>()
        (targetBaseMap["proxy-providers"] as? Map<*, *>)?.forEach { (k, v) ->
            if (k != null) existingProviders[k.toString()] = YamlCodec.deepCopy(v)
        }

        var changed = false
        if (includeAllProviders) {
            for ((k, v) in donorProviders) {
                val pName = k?.toString()?.trim() ?: continue
                if (pName.isNotEmpty() && pName !in existingProviders) {
                    existingProviders[pName] = YamlCodec.deepCopy(v)
                    changed = true
                }
            }
        } else {
            for (pName in neededProviders) {
                if (pName !in existingProviders && donorProviders.containsKey(pName)) {
                    existingProviders[pName] = YamlCodec.deepCopy(donorProviders[pName])
                    changed = true
                }
            }
        }

        if (!changed) return targetBaseYaml
        targetBaseMap["proxy-providers"] = existingProviders
        return YamlCodec.dump(targetBaseMap)
    }

    private fun mapToProxyNode(
        map: Map<*, *>,
        source: NodeSource,
        subscriptionId: String? = null
    ): ProxyNode? {
        val normalized = LinkedHashMap<String, Any?>()
        for ((k, v) in map) {
            if (k != null) normalized[k.toString()] = YamlCodec.deepCopy(v)
        }
        val name = normalized["name"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val type = normalized["type"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown"
        val server = normalized["server"]?.toString()?.trim() ?: ""
        val port = normalized["port"]?.toString()?.toIntOrNull() ?: 443
        val udp = normalized["udp"]?.toString()?.toBooleanStrictOrNull() ?: true
        val dialerProxy = normalized["dialer-proxy"]?.toString()?.trim()?.ifBlank { null }?.takeIf { it != name }

        return ProxyNode(
            id = deterministicNodeId(name),
            name = name,
            type = type,
            server = server,
            port = port,
            udp = udp,
            dialerProxy = dialerProxy,
            source = source,
            subscriptionId = subscriptionId,
            rawYaml = YamlCodec.dump(normalized)
        )
    }

    private fun mapToProxyGroup(map: Map<*, *>): ProxyGroupEntry? {
        val normalized = LinkedHashMap<String, Any?>()
        for ((k, v) in map) {
            if (k != null) normalized[k.toString()] = YamlCodec.deepCopy(v)
        }
        val name = normalized["name"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val type = normalized["type"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "select"
        val proxies = (normalized["proxies"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
        val url = normalized["url"]?.toString()
        val interval = normalized["interval"]?.toString()?.toIntOrNull()
        val includeAll = normalized["include-all"]?.toString()?.toBooleanStrictOrNull() == true ||
            normalized["include-all-proxies"]?.toString()?.toBooleanStrictOrNull() == true
        val filterRegex = normalized["filter"]?.toString()?.trim().orEmpty()
        val excludeRegex = normalized["exclude-filter"]?.toString()?.trim().orEmpty()
        val dialerGroup = normalized["dialer-proxy-group"]?.toString()?.trim()?.ifBlank { null }?.takeIf { it != name }
        return ProxyGroupEntry(
            id = deterministicGroupId(name),
            name = name,
            type = type,
            proxies = proxies,
            url = url,
            interval = interval,
            rawYaml = YamlCodec.dump(normalized),
            includeAllNodes = includeAll,
            filterRegex = filterRegex,
            excludeRegex = excludeRegex,
            dialerProxyGroup = dialerGroup
        )
    }

    fun defaultBaseYaml(): String = """
        mixed-port: 7890
        allow-lan: false
        mode: rule
        log-level: info
        ipv6: true
        dns:
          enable: true
          enhanced-mode: fake-ip
          nameserver:
            - 223.5.5.5
            - 119.29.29.29
    """.trimIndent() + "\n"

    // ========================================================================
    // ConfigBox v2 Engine (Global Node Pool × Templates -> Output Subscriptions)
    // ========================================================================

    fun normalizeTags(tags: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<String>()
        for (raw in tags) {
            val clean = raw.trim()
            if (clean.isNotEmpty() && seen.add(clean)) {
                out.add(clean)
            }
        }
        return out
    }

    private fun makeTemplateGroup(
        name: String,
        type: String,
        staticProxies: List<String>,
        includeAllNodes: Boolean,
        filterRegex: String = ""
    ): ProxyGroupEntry = buildProxyGroup(
        name = name,
        type = type,
        proxies = staticProxies,
        enabled = true,
        includeAllNodes = includeAllNodes,
        filterRegex = filterRegex
    )

    fun defaultStarterTemplates(): List<ConfigTemplate> {
        val now = System.currentTimeMillis()
        val balancedGroups = listOf(
            makeTemplateGroup(
                name = "🚀 节点选择",
                type = "select",
                staticProxies = listOf("♻️ 自动测速", "🏠 家宽落地", "DIRECT"),
                includeAllNodes = true
            ),
            makeTemplateGroup("♻️ 自动测速", "url-test", emptyList(), includeAllNodes = true),
            makeTemplateGroup("🤖 AI 专用", "select", listOf("🚀 节点选择", "🏠 家宽落地"), includeAllNodes = true),
            makeTemplateGroup("📺 流媒体", "select", listOf("🚀 节点选择"), includeAllNodes = true),
            makeTemplateGroup("🏠 家宽落地", "select", listOf("DIRECT"), includeAllNodes = true),
            makeTemplateGroup("🎯 全球直连", "select", listOf("DIRECT"), includeAllNodes = false)
        )
        val balancedRules = listOf(
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "openai.com", target = "🤖 AI 专用"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "chatgpt.com", target = "🤖 AI 专用"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "claude.ai", target = "🤖 AI 专用"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "anthropic.com", target = "🤖 AI 专用"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "gemini.google.com", target = "🤖 AI 专用"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "youtube.com", target = "📺 流媒体"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "netflix.com", target = "📺 流媒体"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "github.com", target = "🚀 节点选择"),
            RuleEntry(type = "DOMAIN-SUFFIX", payload = "google.com", target = "🚀 节点选择"),
            RuleEntry(type = "GEOIP", payload = "LAN", target = "🎯 全球直连", noResolve = true),
            RuleEntry(type = "GEOIP", payload = "CN", target = "🎯 全球直连"),
            RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
        )
        val balanced = ConfigTemplate(
            id = "tpl_balanced",
            name = "均衡分流",
            baseConfigYaml = defaultBaseYaml(),
            proxyGroups = balancedGroups,
            rules = balancedRules,
            ruleProvidersYaml = "",
            createdAt = now,
            updatedAt = now
        )

        val minimalGroups = listOf(
            makeTemplateGroup("🚀 节点选择", "select", listOf("♻️ 自动测速", "DIRECT"), includeAllNodes = true),
            makeTemplateGroup("♻️ 自动测速", "url-test", emptyList(), includeAllNodes = true)
        )
        val minimalRules = listOf(
            RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true),
            RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"),
            RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
        )
        val minimal = ConfigTemplate(
            id = "tpl_minimal",
            name = "极简分流",
            baseConfigYaml = defaultBaseYaml(),
            proxyGroups = minimalGroups,
            rules = minimalRules,
            ruleProvidersYaml = "",
            createdAt = now,
            updatedAt = now
        )
        return listOf(balanced, minimal)
    }

    fun defaultWorkspaceData(): WorkspaceData {
        val now = System.currentTimeMillis()
        val templates = defaultStarterTemplates()
        val defaultTplId = templates.firstOrNull()?.id.orEmpty()
        val defaultOutput = OutputSubscription(
            id = newShortId(),
            name = "主力订阅",
            alias = "main",
            templateId = defaultTplId,
            nodeSelectionMode = NodeSelectionMode.ALL,
            groupMode = GroupOrchestrationMode.AUTO,
            createdAt = now,
            updatedAt = now
        )
        return WorkspaceData(
            schemaVersion = 2,
            nodes = emptyList(),
            externalSubscriptions = emptyList(),
            templates = templates,
            outputs = listOf(defaultOutput)
        )
    }

    private fun matchRegexOrSubstr(pattern: String, text: String): Boolean {
        val clean = pattern.trim()
        if (clean.isEmpty()) return true
        return runCatching {
            Regex(clean, RegexOption.IGNORE_CASE).containsMatchIn(text)
        }.getOrElse {
            text.contains(clean, ignoreCase = true)
        }
    }

    fun resolveOutputNodes(output: OutputSubscription, globalNodes: List<ProxyNode>): List<ProxyNode> {
        val picked = when (output.nodeSelectionMode) {
            NodeSelectionMode.ALL -> globalNodes.toMutableList()
            NodeSelectionMode.TAGS -> {
                val tagSet = output.selectedTags.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                if (tagSet.isEmpty()) mutableListOf()
                else globalNodes.filter { n -> n.tags.any { it.trim() in tagSet } }.toMutableList()
            }
            NodeSelectionMode.MANUAL -> {
                val idSet = output.selectedNodeIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                globalNodes.filter { n -> n.id in idSet || n.name in idSet }.toMutableList()
            }
        }

        val presentNames = picked.mapTo(HashSet()) { it.name }
        val byName = globalNodes.associateBy { it.name }

        if (output.groupMode == GroupOrchestrationMode.BOARD && output.customGroups.isNotEmpty()) {
            val groupNames = output.customGroups.mapTo(HashSet()) { it.name }
            for (g in output.customGroups) {
                for (m in g.proxies) {
                    val mTrim = m.trim()
                    if (mTrim.isNotEmpty() && mTrim !in groupNames && mTrim !in BUILTIN_POLICIES && mTrim !in presentNames) {
                        val node = byName[mTrim]
                        if (node != null) {
                            presentNames.add(node.name)
                            picked.add(node)
                        }
                    }
                }
                val dpGroup = g.dialerProxyGroup?.trim().orEmpty()
                if (dpGroup.isNotEmpty() && dpGroup !in groupNames && dpGroup !in BUILTIN_POLICIES && dpGroup !in presentNames) {
                    val node = byName[dpGroup]
                    if (node != null) {
                        presentNames.add(node.name)
                        picked.add(node)
                    }
                }
            }
        }

        // Transitively pull any global entry node referenced by `dialerProxy` on picked nodes
        var idx = 0
        while (idx < picked.size) {
            val dp = picked[idx].dialerProxy?.trim().orEmpty()
            if (dp.isNotEmpty() && dp !in presentNames) {
                val relayNode = byName[dp]
                if (relayNode != null) {
                    presentNames.add(relayNode.name)
                    picked.add(relayNode)
                }
            }
            idx++
        }
        return picked
    }

    private fun sanitizeGroupRawYamlForCompile(rawYaml: String): String {
        if (rawYaml.isBlank()) return ""
        val map = runCatching { YamlCodec.parseMap(rawYaml) }.getOrNull() ?: return rawYaml
        map.remove("include-all")
        map.remove("include-all-proxies")
        map.remove("filter")
        map.remove("exclude-filter")
        map.remove("dialer-proxy-group")
        return YamlCodec.dump(map)
    }

    fun expandGroupWithNodes(
        group: ProxyGroupEntry,
        eligibleNodes: List<ProxyNode>,
        knownGroupNames: Set<String>
    ): ProxyGroupEntry {
        val eligibleByName = eligibleNodes.associateBy { it.name }
        val members = mutableListOf<String>()
        val seen = HashSet<String>()

        for (m in group.proxies) {
            val clean = m.trim()
            if (clean.isEmpty() || clean == group.name) continue
            val node = eligibleByName[clean]
            val isLoopingNode = node != null && node.dialerProxy?.trim() == group.name
            val isValidStatic = clean in BUILTIN_POLICIES || clean in knownGroupNames || (node != null && !isLoopingNode)
            if (isValidStatic && seen.add(clean)) {
                members.add(clean)
            }
        }

        val hasFilter = group.filterRegex.isNotBlank()
        var addedDynamic = false
        if (group.includeAllNodes || hasFilter) {
            for (node in eligibleNodes) {
                if (node.dialerProxy?.trim() == group.name) continue
                if (hasFilter && !matchRegexOrSubstr(group.filterRegex, node.name)) continue
                if (group.excludeRegex.isNotBlank() && matchRegexOrSubstr(group.excludeRegex, node.name)) continue
                if (seen.add(node.name)) {
                    members.add(node.name)
                    addedDynamic = true
                }
            }
        }

        // Remove placeholder DIRECT on probe groups once real members are present
        if (addedDynamic && group.type in PROBE_GROUP_TYPES && members.size > 1 && members.first() == "DIRECT") {
            members.removeAt(0)
        }

        val cleanRaw = sanitizeGroupRawYamlForCompile(group.rawYaml)
        return buildProxyGroup(
            id = group.id,
            name = group.name,
            type = group.type,
            proxies = members,
            url = group.url,
            interval = group.interval,
            existingRawYaml = cleanRaw,
            enabled = group.enabled,
            includeAllNodes = group.includeAllNodes,
            filterRegex = group.filterRegex,
            excludeRegex = group.excludeRegex,
            dialerProxyGroup = group.dialerProxyGroup
        )
    }

    fun expandTemplateGroups(
        templateGroups: List<ProxyGroupEntry>,
        eligibleNodes: List<ProxyNode>
    ): List<ProxyGroupEntry> {
        val groupNames = templateGroups.mapTo(HashSet()) { it.name }
        return templateGroups.map { g -> expandGroupWithNodes(g, eligibleNodes, groupNames) }
    }

    fun resolveOutputGroups(
        output: OutputSubscription,
        template: ConfigTemplate?,
        eligibleNodes: List<ProxyNode>
    ): List<ProxyGroupEntry> {
        return when {
            output.groupMode == GroupOrchestrationMode.BOARD -> output.customGroups.map { g ->
                val cleanRaw = sanitizeGroupRawYamlForCompile(g.rawYaml)
                buildProxyGroup(
                    id = g.id,
                    name = g.name,
                    type = g.type,
                    proxies = g.proxies,
                    url = g.url,
                    interval = g.interval,
                    existingRawYaml = cleanRaw,
                    enabled = g.enabled,
                    includeAllNodes = g.includeAllNodes,
                    filterRegex = g.filterRegex,
                    excludeRegex = g.excludeRegex,
                    dialerProxyGroup = g.dialerProxyGroup
                )
            }
            template != null -> expandTemplateGroups(template.proxyGroups, eligibleNodes)
            else -> {
                val nodeNames = eligibleNodes.map { it.name }
                val sel = listOf("♻️ 自动测速") + nodeNames + listOf("DIRECT")
                listOf(
                    buildProxyGroup(name = "🚀 节点选择", type = "select", proxies = sel),
                    buildProxyGroup(name = "♻️ 自动测速", type = "url-test", proxies = nodeNames)
                )
            }
        }
    }

    fun compileOutputSubscriptionWithTemplates(
        output: OutputSubscription,
        templates: List<ConfigTemplate>,
        globalNodes: List<ProxyNode>
    ): String {
        val primary = templates.firstOrNull { it.id == output.templateId } ?: templates.firstOrNull()
        return compileOutputSubscriptionInner(output, primary, templates, globalNodes)
    }

    fun compileOutputSubscription(
        output: OutputSubscription,
        template: ConfigTemplate?,
        globalNodes: List<ProxyNode>
    ): String {
        val list = if (template != null) listOf(template) else emptyList()
        return compileOutputSubscriptionInner(output, template, list, globalNodes)
    }

    private fun compileOutputSubscriptionInner(
        output: OutputSubscription,
        template: ConfigTemplate?,
        allTemplates: List<ConfigTemplate>,
        globalNodes: List<ProxyNode>
    ): String {
        var eligibleNodes = resolveOutputNodes(output, globalNodes)
        val effectiveGroupsMutable = resolveOutputGroups(output, template, eligibleNodes).toMutableList()

        // Apply group-level dialerProxyGroup at compile time without mutating global nodes.
        val enabledGroupNames = effectiveGroupsMutable.filter { it.enabled }.mapTo(HashSet()) { it.name }
        val groupRelayForNode = LinkedHashMap<String, String>()
        for (g in effectiveGroupsMutable) {
            if (!g.enabled) continue
            val dpClean = g.dialerProxyGroup?.trim()?.takeIf { it.isNotEmpty() && it != g.name } ?: continue
            for (member in g.proxies) {
                val mClean = member.trim()
                if (mClean.isNotEmpty() && mClean != dpClean && mClean !in enabledGroupNames && mClean !in BUILTIN_POLICIES) {
                    groupRelayForNode.putIfAbsent(mClean, dpClean)
                }
            }
        }
        if (groupRelayForNode.isNotEmpty()) {
            eligibleNodes = eligibleNodes.map { node ->
                if (node.dialerProxy.isNullOrBlank()) {
                    val dp = groupRelayForNode[node.name]
                    if (dp != null) updateNodeBasicFields(node, node.name, node.server, node.port, node.udp, dp) else node
                } else {
                    node
                }
            }
        }

        // Auto-append any template relay group referenced by a node or group's dialer-proxy if omitted from BOARD
        val nodeNameSet = eligibleNodes.mapTo(HashSet()) { it.name }
        val disabledGroupNamesInOut = effectiveGroupsMutable.filterNot { it.enabled }.mapTo(HashSet()) { it.name }
        val templateGroupsByName = LinkedHashMap<String, ProxyGroupEntry>()
        template?.proxyGroups?.filter { it.enabled }?.forEach { g ->
            templateGroupsByName.putIfAbsent(g.name, g)
        }
        for (other in allTemplates) {
            other.proxyGroups.filter { it.enabled }.forEach { g ->
                templateGroupsByName.putIfAbsent(g.name, g)
            }
        }
        val relayQueue = ArrayDeque<String>()
        eligibleNodes.mapNotNull { it.dialerProxy?.trim()?.takeIf(String::isNotEmpty) }.forEach { relayQueue.add(it) }
        effectiveGroupsMutable.filter { it.enabled }
            .mapNotNull { it.dialerProxyGroup?.trim()?.takeIf(String::isNotEmpty) }
            .forEach { relayQueue.add(it) }
        val inspectedRelays = HashSet<String>()
        while (relayQueue.isNotEmpty()) {
            val dp = relayQueue.removeFirst()
            if (!inspectedRelays.add(dp)) continue
            if (dp in enabledGroupNames || dp in disabledGroupNamesInOut || dp in nodeNameSet || dp in BUILTIN_POLICIES) continue
            val tplGroup = templateGroupsByName[dp] ?: continue
            val expanded = expandGroupWithNodes(
                group = tplGroup,
                eligibleNodes = eligibleNodes,
                knownGroupNames = enabledGroupNames + dp
            )
            effectiveGroupsMutable.add(expanded)
            enabledGroupNames.add(dp)
            expanded.dialerProxyGroup?.trim()?.takeIf(String::isNotEmpty)?.let { relayQueue.add(it) }
        }
        val effectiveGroups = effectiveGroupsMutable.toList()

        val baseRaw = template?.baseConfigYaml?.takeIf { it.isNotBlank() } ?: defaultBaseYaml()
        val mergedBaseYaml = if (output.overrideBaseYaml.isBlank()) {
            baseRaw
        } else {
            val baseMap = YamlCodec.parseMap(baseRaw)
            val ovMap = runCatching { YamlCodec.parseMap(output.overrideBaseYaml) }.getOrNull()
            if (ovMap != null) {
                for ((k, v) in ovMap) {
                    if (k !in SPLIT_KEYS) {
                        baseMap[k] = v
                    }
                }
            }
            YamlCodec.dump(baseMap)
        }

        val nonMatchRules = mutableListOf<RuleEntry>()
        val seenRuleKeys = HashSet<String>()
        var extraMatch: RuleEntry? = null
        var tplMatch: RuleEntry? = null

        for (r in output.extraRules) {
            if (r.type.trim().equals("MATCH", ignoreCase = true)) {
                if (r.enabled && extraMatch == null) extraMatch = r
                continue
            }
            val key = r.toClashRuleString()
            if (seenRuleKeys.add(key)) nonMatchRules.add(r)
        }
        if (template != null) {
            for (r in template.rules) {
                if (r.type.trim().equals("MATCH", ignoreCase = true)) {
                    if (r.enabled && tplMatch == null) tplMatch = r
                    continue
                }
                val key = r.toClashRuleString()
                if (seenRuleKeys.add(key)) nonMatchRules.add(r)
            }
        } else if (nonMatchRules.isEmpty() && extraMatch == null) {
            nonMatchRules.add(RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true))
            nonMatchRules.add(RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"))
        }

        val matchRule = extraMatch ?: tplMatch ?: RuleEntry(
            type = "MATCH",
            payload = "",
            target = effectiveGroups.firstOrNull { it.enabled }?.name ?: "DIRECT"
        )
        val combinedRules = nonMatchRules + matchRule

        val providersMap = if (template != null && template.ruleProvidersYaml.isNotBlank()) {
            runCatching { YamlCodec.parseMap(template.ruleProvidersYaml) }.getOrDefault(linkedMapOf())
        } else {
            linkedMapOf()
        }
        val neededProviders = combinedRules
            .filter { it.enabled && it.type.trim().equals("RULE-SET", ignoreCase = true) }
            .mapNotNull { it.payload.trim().takeIf(String::isNotEmpty) }
            .toSet()

        if (neededProviders.isNotEmpty()) {
            for (other in allTemplates) {
                if (other.ruleProvidersYaml.isBlank()) continue
                val otherMap = runCatching { YamlCodec.parseMap(other.ruleProvidersYaml) }.getOrNull() ?: continue
                for ((k, v) in otherMap) {
                    if (k in neededProviders && !providersMap.containsKey(k)) {
                        providersMap[k] = v
                    }
                }
            }
        }

        val ruleProvidersYaml = if (providersMap.isEmpty()) "" else YamlCodec.dump(providersMap)
        val tempProfile = SplitProfile(
            meta = ProfileMeta(id = output.id, name = output.name),
            baseConfigYaml = mergedBaseYaml,
            proxies = eligibleNodes,
            proxyGroups = effectiveGroups,
            rules = combinedRules,
            ruleProvidersYaml = ruleProvidersYaml
        )
        return compileConfig(tempProfile)
    }

    fun autoGroupNodesByRegion(nodes: List<ProxyNode>): List<ProxyGroupEntry> {
        val regions = listOf(
            "🇭🇰 香港" to listOf("香港", "hk", "hong kong", "hongkong", "hkg"),
            "🇯🇵 日本" to listOf("日本", "jp", "japan", "tokyo", "osaka", "tyo"),
            "🇸🇬 新加坡" to listOf("新加坡", "sg", "singapore", "sgp", "狮城"),
            "🇺🇸 美国" to listOf("美国", "us", "usa", "united states", "america", "los angeles", "san jose", "seattle", "new york", "chicago"),
            "🇹🇼 台湾" to listOf("台湾", "tw", "taiwan", "taipei"),
            "🇰🇷 韩国" to listOf("韩国", "kr", "korea", "seoul"),
            "🇪🇺 欧洲" to listOf("英国", "uk", "london", "德国", "de", "frankfurt", "法国", "fr", "paris", "荷兰", "nl", "amsterdam", "欧洲", "eu")
        )
        val groups = mutableListOf<ProxyGroupEntry>()
        for ((groupName, keywords) in regions) {
            val matched = nodes
                .filter { n ->
                    val lower = n.name.lowercase()
                    keywords.any { kw -> lower.contains(kw) }
                }
                .map { it.name }
            if (matched.isNotEmpty()) {
                groups.add(buildProxyGroup(name = groupName, type = "url-test", proxies = matched))
            }
        }
        return groups
    }

    fun addNodesToWorkspace(
        workspace: WorkspaceData,
        newNodes: List<ProxyNode>,
        tags: List<String> = emptyList()
    ): Pair<WorkspaceData, List<ProxyNode>> {
        val cleanTags = normalizeTags(tags)
        val existingNames = workspace.nodes.mapTo(HashSet()) { it.name }
        val nextNodes = workspace.nodes.toMutableList()
        val added = mutableListOf<ProxyNode>()
        for (candidate in newNodes) {
            val unique = ensureUniqueNodeName(candidate, existingNames)
            existingNames.add(unique.name)
            val tagged = unique.copy(tags = normalizeTags(unique.tags + cleanTags))
            nextNodes.add(tagged)
            added.add(tagged)
        }
        return workspace.copy(nodes = nextNodes) to added
    }

    private fun ProxyGroupEntry.withRemappedMembers(nextProxies: List<String>): ProxyGroupEntry =
        buildProxyGroup(
            id = id,
            name = name,
            type = type,
            proxies = nextProxies,
            url = url,
            interval = interval,
            existingRawYaml = rawYaml,
            enabled = enabled,
            includeAllNodes = includeAllNodes,
            filterRegex = filterRegex,
            excludeRegex = excludeRegex,
            dialerProxyGroup = dialerProxyGroup
        )

    fun renameGlobalNodeCascade(
        workspace: WorkspaceData,
        nodeId: String,
        newName: String
    ): Pair<WorkspaceData, ProxyNode> {
        val cleanNew = newName.trim()
        require(cleanNew.isNotEmpty()) { "节点名称不能为空" }
        val idx = workspace.nodes.indexOfFirst { it.id == nodeId }
        require(idx >= 0) { "目标节点不存在" }
        val target = workspace.nodes[idx]
        val oldName = target.name
        if (oldName == cleanNew) return workspace to target
        require(workspace.nodes.none { it.id != nodeId && it.name == cleanNew }) { "节点名称「$cleanNew」已存在" }

        val updatedNode = updateNodeBasicFields(target, cleanNew, target.server, target.port, target.udp, target.dialerProxy)
        val newId = updatedNode.id

        val nextNodes = workspace.nodes.mapIndexed { i, n ->
            val current = if (i == idx) updatedNode else n
            if (current.dialerProxy == oldName) {
                updateNodeBasicFields(current, current.name, current.server, current.port, current.udp, cleanNew)
            } else {
                current
            }
        }

        val nextTemplates = workspace.templates.map { tpl ->
            tpl.copy(proxyGroups = tpl.proxyGroups.map { g ->
                if (oldName in g.proxies) {
                    g.withRemappedMembers(g.proxies.map { if (it == oldName) cleanNew else it })
                } else g
            })
        }

        val nextOutputs = workspace.outputs.map { out ->
            out.copy(
                selectedNodeIds = out.selectedNodeIds.map { if (it == nodeId) newId else it },
                customGroups = out.customGroups.map { g ->
                    if (oldName in g.proxies) {
                        g.withRemappedMembers(g.proxies.map { if (it == oldName) cleanNew else it })
                    } else g
                }
            )
        }

        return workspace.copy(nodes = nextNodes, templates = nextTemplates, outputs = nextOutputs) to updatedNode
    }

    fun deleteGlobalNodesCascade(
        workspace: WorkspaceData,
        nodeIds: Collection<String>
    ): Pair<WorkspaceData, Int> {
        val targetIds = nodeIds.toSet()
        if (targetIds.isEmpty()) return workspace to 0
        val removedNames = workspace.nodes
            .filter { it.id in targetIds || it.name in targetIds }
            .mapTo(HashSet()) { it.name }
        if (removedNames.isEmpty()) return workspace to 0

        val remainingNodes = workspace.nodes
            .filterNot { it.id in targetIds || it.name in removedNames }
            .map { n ->
                if (n.dialerProxy != null && n.dialerProxy in removedNames) {
                    updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null)
                } else n
            }
        val removedCount = workspace.nodes.size - remainingNodes.size

        val nextTemplates = workspace.templates.map { tpl ->
            tpl.copy(proxyGroups = tpl.proxyGroups.map { g ->
                if (g.proxies.any { it in removedNames }) {
                    g.withRemappedMembers(g.proxies.filterNot { it in removedNames })
                } else g
            })
        }

        val nextOutputs = workspace.outputs.map { out ->
            out.copy(
                selectedNodeIds = out.selectedNodeIds.filterNot { it in targetIds },
                customGroups = out.customGroups.map { g ->
                    if (g.proxies.any { it in removedNames }) {
                        g.withRemappedMembers(g.proxies.filterNot { it in removedNames })
                    } else g
                }
            )
        }

        val nextSubs = workspace.externalSubscriptions.map { sub ->
            sub.copy(nodeCount = remainingNodes.count { it.subscriptionId == sub.id })
        }

        return workspace.copy(
            nodes = remainingNodes,
            externalSubscriptions = nextSubs,
            templates = nextTemplates,
            outputs = nextOutputs
        ) to removedCount
    }

    fun reorderNodesByTagOrder(workspace: WorkspaceData, tagOrder: List<String>): WorkspaceData {
        if (tagOrder.isEmpty() || workspace.nodes.isEmpty()) return workspace
        val rank = tagOrder.withIndex().associate { it.value.trim() to it.index }
        val sorted = workspace.nodes.withIndex().sortedWith(
            compareBy(
                { (_, node) -> node.tags.mapNotNull { rank[it.trim()] }.minOrNull() ?: Int.MAX_VALUE },
                { (origIdx, _) -> origIdx }
            )
        ).map { it.value }
        return workspace.copy(nodes = sorted)
    }

    fun applyExternalSubscription(
        workspace: WorkspaceData,
        sub: ExternalSubscription,
        rawContent: String
    ): Pair<WorkspaceData, SubscriptionSyncSummary> {
        val subId = sub.id.trim().ifEmpty { newShortId() }
        val effectiveTag = sub.tag.trim().ifEmpty { sub.name.trim() }.ifEmpty { "外部订阅" }
        val parsed = parseSubscriptionNodes(rawContent, subscriptionId = subId, namePrefix = sub.namePrefix)

        val oldSubNodes = workspace.nodes.filter { it.subscriptionId == subId }
        val oldNames = oldSubNodes.mapTo(HashSet()) { it.name }
        val savedDialerByName = oldSubNodes
            .mapNotNull { n -> n.dialerProxy?.trim()?.takeIf { it.isNotEmpty() }?.let { n.name to it } }
            .toMap()

        val preservedOther = workspace.nodes.filter { it.subscriptionId != subId }
        val reservedNames = preservedOther.mapTo(HashSet()) { it.name }

        val freshNodes = parsed.nodes.map { candidate ->
            var unique = ensureUniqueNodeName(candidate, reservedNames)
            reservedNames.add(unique.name)
            unique = unique.copy(
                subscriptionId = subId,
                source = NodeSource.SUBSCRIPTION,
                tags = listOf(effectiveTag)
            )
            val savedDp = savedDialerByName[unique.name]
            if (!savedDp.isNullOrBlank() && savedDp != unique.name) {
                unique = updateNodeBasicFields(unique, unique.name, unique.server, unique.port, unique.udp, savedDp)
            }
            unique
        }

        val freshNames = freshNodes.mapTo(HashSet()) { it.name }
        val addedCount = freshNames.count { it !in oldNames }
        val removedIds = oldSubNodes.filter { it.name !in freshNames }.mapTo(HashSet()) { it.id }
        val removedNames = oldNames.filter { it !in freshNames }.toSet()

        val existingOrder = workspace.nodes.withIndex().associate { it.value.name to it.index }
        val mergedNodes = (preservedOther + freshNodes).sortedBy { existingOrder[it.name] ?: Int.MAX_VALUE }

        var nextTemplates = workspace.templates
        var nextOutputs = workspace.outputs
        if (removedIds.isNotEmpty()) {
            nextTemplates = nextTemplates.map { tpl ->
                tpl.copy(proxyGroups = tpl.proxyGroups.map { g ->
                    if (g.proxies.any { it in removedNames }) {
                        g.withRemappedMembers(g.proxies.filterNot { it in removedNames })
                    } else g
                })
            }
            nextOutputs = nextOutputs.map { out ->
                out.copy(
                    selectedNodeIds = out.selectedNodeIds.filterNot { it in removedIds },
                    customGroups = out.customGroups.map { g ->
                        if (g.proxies.any { it in removedNames }) {
                            g.withRemappedMembers(g.proxies.filterNot { it in removedNames })
                        } else g
                    }
                )
            }
        }

        val savedSub = sub.copy(
            id = subId,
            tag = effectiveTag,
            lastUpdatedAt = System.currentTimeMillis(),
            nodeCount = freshNames.size
        )
        val nextSubs = if (workspace.externalSubscriptions.any { it.id == subId }) {
            workspace.externalSubscriptions.map { if (it.id == subId) savedSub else it }
        } else {
            workspace.externalSubscriptions + savedSub
        }

        val nextWorkspace = workspace.copy(
            nodes = mergedNodes,
            externalSubscriptions = nextSubs,
            templates = nextTemplates,
            outputs = nextOutputs
        )
        val summary = SubscriptionSyncSummary(
            totalNodes = freshNames.size,
            addedCount = addedCount,
            removedCount = removedIds.size,
            skippedCount = parsed.skippedCount
        )
        return nextWorkspace to summary
    }

    fun removeExternalSubscription(
        workspace: WorkspaceData,
        subId: String,
        removeNodes: Boolean
    ): WorkspaceData {
        val nextSubs = workspace.externalSubscriptions.filterNot { it.id == subId }
        return if (removeNodes) {
            val targetIds = workspace.nodes.filter { it.subscriptionId == subId }.map { it.id }
            deleteGlobalNodesCascade(workspace.copy(externalSubscriptions = nextSubs), targetIds).first
        } else {
            val detached = workspace.nodes.map { n ->
                if (n.subscriptionId == subId) n.copy(source = NodeSource.CUSTOM, subscriptionId = null) else n
            }
            workspace.copy(nodes = detached, externalSubscriptions = nextSubs)
        }
    }

    fun parseYamlAsTemplate(name: String, rawYaml: String): Pair<ConfigTemplate, List<ProxyNode>> {
        val split = splitConfig(rawYaml, name)
        val now = System.currentTimeMillis()
        val tpl = ConfigTemplate(
            id = newShortId(),
            name = split.meta.name,
            baseConfigYaml = split.baseConfigYaml,
            proxyGroups = split.proxyGroups,
            rules = split.rules,
            ruleProvidersYaml = split.ruleProvidersYaml,
            createdAt = now,
            updatedAt = now
        )
        return tpl to split.proxies
    }

    fun migrateV1ProfilesToV2(
        profiles: List<SplitProfile>,
        activeProfileId: String
    ): Pair<WorkspaceData, String> {
        if (profiles.isEmpty()) {
            val ws = defaultWorkspaceData()
            return ws to ws.outputs.firstOrNull()?.id.orEmpty()
        }

        val nodes = mutableListOf<ProxyNode>()
        val extSubs = mutableListOf<ExternalSubscription>()
        val templates = mutableListOf<ConfigTemplate>()
        val outputs = mutableListOf<OutputSubscription>()

        val seenSubUrls = HashMap<String, String>()
        val seenNodeNames = HashSet<String>()
        var activeOutputId = ""

        for (prof in profiles) {
            val profName = prof.meta.name.trim().ifEmpty { "迁移配置" }
            val localSubRemap = HashMap<String, Pair<String, String>>()

            for (nsub in prof.nodeSubscriptions) {
                val urlKey = nsub.url.trim()
                val subTag = nsub.name.trim().ifEmpty { profName }
                val existingId = if (urlKey.isNotEmpty()) seenSubUrls[urlKey] else null
                if (existingId != null) {
                    localSubRemap[nsub.id] = existingId to subTag
                    continue
                }
                val newSubId = nsub.id.trim().ifEmpty { newShortId() }
                if (urlKey.isNotEmpty()) seenSubUrls[urlKey] = newSubId
                extSubs.add(
                    ExternalSubscription(
                        id = newSubId,
                        name = subTag,
                        url = urlKey,
                        namePrefix = nsub.namePrefix,
                        tag = subTag,
                        lastUpdatedAt = nsub.lastUpdatedAt,
                        nodeCount = 0,
                        userinfo = nsub.userinfo
                    )
                )
                localSubRemap[nsub.id] = newSubId to subTag
            }

            var profileLevelSubId: String? = null
            val profSubUrl = prof.meta.subscriptionUrl.trim()
            if (profSubUrl.isNotEmpty()) {
                val existingId = seenSubUrls[profSubUrl]
                if (existingId != null) {
                    profileLevelSubId = existingId
                } else {
                    val sid = newShortId()
                    seenSubUrls[profSubUrl] = sid
                    extSubs.add(
                        ExternalSubscription(
                            id = sid,
                            name = profName,
                            url = profSubUrl,
                            tag = profName,
                            lastUpdatedAt = prof.meta.updatedAt,
                            userinfo = prof.meta.subscriptionUserinfo
                        )
                    )
                    profileLevelSubId = sid
                }
            }

            val oldNameToNewName = HashMap<String, String>()
            val selectedNodeIds = mutableListOf<String>()

            for (node in prof.proxies) {
                val existingIdx = nodes.indexOfFirst { g ->
                    g.name == node.name &&
                        g.type.equals(node.type, ignoreCase = true) &&
                        g.server.equals(node.server, ignoreCase = true) &&
                        g.port == node.port
                }
                if (existingIdx >= 0) {
                    val existing = nodes[existingIdx]
                    val nextTags = existing.tags.toMutableList()
                    val subTag = node.subscriptionId?.let { localSubRemap[it]?.second }
                    if (subTag != null) nextTags.add(subTag) else if (profName.isNotEmpty()) nextTags.add(profName)
                    nodes[existingIdx] = existing.copy(tags = normalizeTags(nextTags))
                    oldNameToNewName[node.name] = existing.name
                    selectedNodeIds.add(existing.id)
                    continue
                }

                var candidate = node
                val nodeTags = candidate.tags.toMutableList()
                val oldSid = node.subscriptionId
                if (oldSid != null) {
                    localSubRemap[oldSid]?.let { (mappedSid, subTag) ->
                        candidate = candidate.copy(subscriptionId = mappedSid)
                        nodeTags.add(subTag)
                    }
                } else if (candidate.source == NodeSource.SUBSCRIPTION) {
                    if (profileLevelSubId != null) candidate = candidate.copy(subscriptionId = profileLevelSubId)
                    nodeTags.add(profName)
                } else {
                    nodeTags.add(profName.ifEmpty { "手动输入" })
                }

                val unique = ensureUniqueNodeName(candidate, seenNodeNames)
                seenNodeNames.add(unique.name)
                val tagged = unique.copy(tags = normalizeTags(nodeTags))
                oldNameToNewName[node.name] = tagged.name
                selectedNodeIds.add(tagged.id)
                nodes.add(tagged)
            }

            val remappedGroups = prof.proxyGroups.map { g ->
                val members = g.proxies.map { m -> oldNameToNewName[m] ?: m }
                buildProxyGroup(
                    id = g.id,
                    name = g.name,
                    type = g.type,
                    proxies = members,
                    url = g.url,
                    interval = g.interval,
                    existingRawYaml = g.rawYaml,
                    enabled = g.enabled,
                    includeAllNodes = g.includeAllNodes,
                    filterRegex = g.filterRegex,
                    excludeRegex = g.excludeRegex,
                    dialerProxyGroup = g.dialerProxyGroup
                )
            }

            val tplId = "tpl_${prof.meta.id}"
            templates.add(
                ConfigTemplate(
                    id = tplId,
                    name = "$profName · 模板",
                    baseConfigYaml = prof.baseConfigYaml,
                    proxyGroups = remappedGroups,
                    rules = prof.rules,
                    ruleProvidersYaml = prof.ruleProvidersYaml,
                    createdAt = prof.meta.createdAt,
                    updatedAt = prof.meta.updatedAt
                )
            )

            val outId = prof.meta.id
            if (outId == activeProfileId || activeOutputId.isEmpty()) {
                activeOutputId = outId
            }
            outputs.add(
                OutputSubscription(
                    id = outId,
                    name = profName,
                    alias = prof.meta.alias,
                    templateId = tplId,
                    nodeSelectionMode = NodeSelectionMode.MANUAL,
                    selectedNodeIds = selectedNodeIds,
                    groupMode = GroupOrchestrationMode.BOARD,
                    customGroups = remappedGroups,
                    createdAt = prof.meta.createdAt,
                    updatedAt = prof.meta.updatedAt
                )
            )
        }

        val updatedSubs = extSubs.map { sub ->
            sub.copy(nodeCount = nodes.count { it.subscriptionId == sub.id })
        }
        return WorkspaceData(
            schemaVersion = 2,
            nodes = nodes,
            externalSubscriptions = updatedSubs,
            templates = templates,
            outputs = outputs
        ) to activeOutputId
    }

    val SAMPLE_CLASH_YAML: String = """
        mixed-port: 7890
        allow-lan: false
        mode: rule
        log-level: info
        ipv6: true
        dns:
          enable: true
          enhanced-mode: fake-ip
          fake-ip-range: 198.18.0.1/16
          nameserver:
            - https://doh.pub/dns-query
            - https://dns.alidns.com/dns-query

        proxies:
          - name: "香港 IPLC 01"
            type: vless
            server: hk01.example.com
            port: 443
            uuid: 11111111-2222-3333-4444-555555555555
            tls: true
            udp: true
            flow: xtls-rprx-vision
            servername: www.cloudflare.com
            client-fingerprint: chrome
          - name: "新加坡高速 02"
            type: trojan
            server: sg02.example.com
            port: 443
            password: demo-trojan-password
            sni: sg02.example.com
            udp: true
          - name: "日本东京 03"
            type: hysteria2
            server: jp03.example.com
            port: 8443
            password: demo-hy2-password
            sni: jp03.example.com
            udp: true
          - name: "美国住宅家宽落地"
            type: socks5
            server: 198.51.100.25
            port: 10808
            username: homeuser
            password: homepassword
            udp: true
            dialer-proxy: "♻️ 自动测速"

        proxy-groups:
          - name: "🚀 节点选择"
            type: select
            proxies:
              - "♻️ 自动测速"
              - "🏠 家宽落地"
              - "香港 IPLC 01"
              - "新加坡高速 02"
              - "日本东京 03"
              - DIRECT
          - name: "♻️ 自动测速"
            type: url-test
            url: https://www.gstatic.com/generate_204
            interval: 300
            proxies:
              - "香港 IPLC 01"
              - "新加坡高速 02"
              - "日本东京 03"
          - name: "🏠 家宽落地"
            type: select
            proxies:
              - "美国住宅家宽落地"

        rules:
          - DOMAIN-SUFFIX,openai.com,🏠 家宽落地
          - DOMAIN-SUFFIX,claude.ai,🏠 家宽落地
          - DOMAIN-SUFFIX,github.com,🚀 节点选择
          - DOMAIN-SUFFIX,google.com,🚀 节点选择
          - GEOIP,LAN,DIRECT,no-resolve
          - GEOIP,CN,DIRECT
          - MATCH,🚀 节点选择
    """.trimIndent()
}
