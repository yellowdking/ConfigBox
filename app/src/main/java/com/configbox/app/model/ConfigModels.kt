package com.configbox.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

fun newShortId(): String = UUID.randomUUID().toString().replace("-", "").take(8)

@Serializable
enum class NodeSource {
    SUBSCRIPTION,
    CUSTOM
}

/**
 * Metadata persisted in meta.json for each legacy v1 split YAML profile.
 */
@Serializable
data class ProfileMeta(
    val id: String = newShortId(),
    val name: String = "",
    val subscriptionUrl: String = "",
    val alias: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val nodeCount: Int = 0,
    val groupCount: Int = 0,
    val ruleCount: Int = 0,
    val relayBoundCount: Int = 0,
    val subscriptionCount: Int = 0,
    val isComposed: Boolean = false,
    val baseProfileName: String = "",
    val subscriptionUserinfo: String = ""
)

/**
 * Legacy v1 per-profile node subscription source.
 */
@Serializable
data class NodeSubscription(
    val id: String = newShortId(),
    val name: String = "",
    val url: String = "",
    val namePrefix: String = "",
    val autoAddToGroups: List<String> = emptyList(),
    val lastUpdatedAt: Long = 0L,
    val nodeCount: Int = 0,
    val userinfo: String = ""
)

/**
 * An independent proxy node stored in the global node pool (`proxies:`).
 * When relay is configured directly on a node, [dialerProxy] is written to `dialer-proxy`.
 */
@Serializable
data class ProxyNode(
    val id: String = newShortId(),
    val name: String = "",
    val type: String = "",
    val server: String = "",
    val port: Int = 443,
    val udp: Boolean = true,
    val dialerProxy: String? = null,
    val source: NodeSource = NodeSource.SUBSCRIPTION,
    val subscriptionId: String? = null,
    val originProfileId: String? = null,
    val originProfileName: String? = null,
    val originalDomain: String? = null,
    val tags: List<String> = emptyList(),
    val rawYaml: String = ""
)

/**
 * Legacy v1 global pool helper entry.
 */
data class GlobalPoolNode(
    val key: String,
    val node: ProxyNode,
    val originProfileId: String,
    val originProfileName: String
)

/**
 * Legacy v1 donor selection helper.
 */
data class DonorSelection(
    val donorProfile: SplitProfile,
    val selectedGroupNames: Set<String> = emptySet(),
    val selectedRuleIds: Set<String> = emptySet()
)

/**
 * A proxy group entry (template or output board).
 */
@Serializable
data class ProxyGroupEntry(
    val id: String = newShortId(),
    val name: String = "",
    val type: String = "select",
    val proxies: List<String> = emptyList(),
    val url: String? = null,
    val interval: Int? = null,
    val rawYaml: String = "",
    val enabled: Boolean = true,
    val includeAllNodes: Boolean = false,
    val filterRegex: String = "",
    val excludeRegex: String = "",
    val dialerProxyGroup: String? = null
)

/**
 * A single routing rule entry.
 */
@Serializable
data class RuleEntry(
    val id: String = newShortId(),
    val type: String = "",
    val payload: String = "",
    val target: String = "",
    val noResolve: Boolean = false,
    val enabled: Boolean = true
) {
    fun toClashRuleString(): String {
        return buildString {
            append(type.trim())
            if (payload.isNotBlank()) {
                append(",")
                append(payload.trim())
            }
            if (target.isNotBlank()) {
                append(",")
                append(target.trim())
            }
            if (noResolve) {
                append(",no-resolve")
            }
        }
    }
}

/**
 * Legacy v1 modular split configuration profile (retained for v1 migration & v1 sync interop).
 */
@Serializable
data class SplitProfile(
    val meta: ProfileMeta = ProfileMeta(),
    val baseConfigYaml: String = "",
    val proxies: List<ProxyNode> = emptyList(),
    val proxyGroups: List<ProxyGroupEntry> = emptyList(),
    val rules: List<RuleEntry> = emptyList(),
    val ruleProvidersYaml: String = "",
    val nodeSubscriptions: List<NodeSubscription> = emptyList()
)

// ============================================================================
// ConfigBox v2 Data Model (Global Node Pool × Templates -> Output Subscriptions)
// ============================================================================

@Serializable
data class ExternalSubscription(
    val id: String = newShortId(),
    val name: String = "",
    val url: String = "",
    val namePrefix: String = "",
    val tag: String = "",
    val lastUpdatedAt: Long = 0L,
    val nodeCount: Int = 0,
    val userinfo: String = ""
)

@Serializable
data class ConfigTemplate(
    val id: String = newShortId(),
    val name: String = "",
    val baseConfigYaml: String = "",
    val proxyGroups: List<ProxyGroupEntry> = emptyList(),
    val rules: List<RuleEntry> = emptyList(),
    val ruleProvidersYaml: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
enum class NodeSelectionMode {
    @SerialName("all")
    ALL,

    @SerialName("tags")
    TAGS,

    @SerialName("manual")
    MANUAL
}

@Serializable
enum class GroupOrchestrationMode {
    @SerialName("auto")
    AUTO,

    @SerialName("board")
    BOARD
}

@Serializable
data class OutputSubscription(
    val id: String = newShortId(),
    val name: String = "",
    val alias: String = "",
    val templateId: String = "",
    val nodeSelectionMode: NodeSelectionMode = NodeSelectionMode.ALL,
    val selectedTags: List<String> = emptyList(),
    val selectedNodeIds: List<String> = emptyList(),
    val groupMode: GroupOrchestrationMode = GroupOrchestrationMode.AUTO,
    val customGroups: List<ProxyGroupEntry> = emptyList(),
    val overrideBaseYaml: String = "",
    val extraRules: List<RuleEntry> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class WorkspaceData(
    val schemaVersion: Int = 2,
    val nodes: List<ProxyNode> = emptyList(),
    val externalSubscriptions: List<ExternalSubscription> = emptyList(),
    val templates: List<ConfigTemplate> = emptyList(),
    val outputs: List<OutputSubscription> = emptyList()
)

@Serializable
data class WorkspaceSettings(
    val activeOutputId: String = "",
    val subPort: Int = 18080
)
