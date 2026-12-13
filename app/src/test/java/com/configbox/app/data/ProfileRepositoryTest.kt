package com.configbox.app.data

import com.configbox.app.engine.ConfigEngine
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.RuleEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProfileRepositoryTest {

    @Test
    fun savesAndReloadsOriginalDomainsDeterministicIdsAndFastSectionSaves() = runBlocking {
        val tempRoot = Files.createTempDirectory("configbox_repo_test").toFile()
        try {
            val repo = ProfileRepository(tempRoot)
            val initial = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "仓储测试")
                .let {
                    it.copy(
                        meta = it.meta.copy(subscriptionUserinfo = "upload=1; download=2; total=100"),
                        nodeSubscriptions = listOf(
                            NodeSubscription(
                                id = "sub-1",
                                name = "机场1",
                                url = "https://sub.example.com",
                                userinfo = "upload=10; download=20; total=1000"
                            )
                        )
                    )
                }

            val hkNode = initial.proxies.first { it.name == "香港 IPLC 01" }
            val hkIpNode = ConfigEngine.replaceNodeServerWithIp(hkNode, "203.0.113.50")
            val withIp = initial.copy(
                proxies = initial.proxies.map { if (it.id == hkNode.id) hkIpNode else it }
            )

            val saved = repo.saveProfile(withIp)
            val profileDir = File(tempRoot, saved.meta.id)
            val proxiesYamlText = File(profileDir, "proxies.yaml").readText()
            assertFalse(proxiesYamlText.contains("originalDomain"))
            assertTrue(File(profileDir, "node_original_domains.json").readText().contains("hk01.example.com"))

            val compiled = ConfigEngine.compileConfig(saved)
            assertFalse(compiled.contains("originalDomain"))

            val reloaded = repo.loadProfile(saved.meta.id)
            assertNotNull(reloaded)
            reloaded!!
            assertEquals("upload=1; download=2; total=100", reloaded.meta.subscriptionUserinfo)
            assertEquals("upload=10; download=20; total=1000", reloaded.nodeSubscriptions.first().userinfo)
            assertEquals(saved.proxies.map { it.id }, reloaded.proxies.map { it.id })
            assertEquals(saved.proxyGroups.map { it.id }, reloaded.proxyGroups.map { it.id })

            val reloadedHk = reloaded.proxies.first { it.name == "香港 IPLC 01" }
            assertEquals("203.0.113.50", reloadedHk.server)
            assertEquals("hk01.example.com", reloadedHk.originalDomain)

            // Restore domain and verify originalDomain clears on reload
            val restored = ConfigEngine.restoreNodeDomain(reloadedHk)!!
            repo.saveProfile(
                reloaded.copy(proxies = reloaded.proxies.map { if (it.id == restored.id) restored else it })
            )
            val afterRestore = repo.loadProfile(saved.meta.id)!!
            val afterHk = afterRestore.proxies.first { it.name == "香港 IPLC 01" }
            assertEquals("hk01.example.com", afterHk.server)
            assertNull(afterHk.originalDomain)

            // Dirty-section fast saves must not rewrite proxies.yaml
            val proxiesFile = File(profileDir, "proxies.yaml")
            val sentinelTime = 1_600_000_000_000L
            assertTrue(proxiesFile.setLastModified(sentinelTime))

            val withNewRule = afterRestore.copy(
                rules = listOf(RuleEntry(type = "DOMAIN", payload = "fast.example.com", target = "DIRECT")) + afterRestore.rules
            )
            repo.saveRulesOnly(withNewRule)
            assertEquals(sentinelTime, proxiesFile.lastModified())
            assertTrue(repo.loadProfile(saved.meta.id)!!.rules.any { it.payload == "fast.example.com" })

            val withDisabledGroup = withNewRule.copy(
                proxyGroups = withNewRule.proxyGroups.mapIndexed { idx, g -> if (idx == 0) g.copy(enabled = false) else g }
            )
            repo.saveGroupsOnly(withDisabledGroup)
            assertEquals(sentinelTime, proxiesFile.lastModified())
            assertFalse(repo.loadProfile(saved.meta.id)!!.proxyGroups.first().enabled)

            val reordered = withDisabledGroup.copy(proxies = withDisabledGroup.proxies.reversed())
            repo.saveNodeOrderOnly(reordered)
            assertEquals(sentinelTime, proxiesFile.lastModified())
            assertEquals(reordered.proxies.map { it.name }, repo.loadProfile(saved.meta.id)!!.proxies.map { it.name })

            val updatedBase = reordered.copy(baseConfigYaml = reordered.baseConfigYaml + "\ntest-key: true\n")
            repo.saveBaseConfigOnly(updatedBase)
            assertEquals(sentinelTime, proxiesFile.lastModified())
            assertTrue(repo.loadProfile(saved.meta.id)!!.baseConfigYaml.contains("test-key: true"))

            // Deduplicate runs on loadProfile even if proxies.yaml & custom_proxies.yaml share a node name
            val customYaml = YamlCodec.dump(
                linkedMapOf(
                    "proxies" to listOf(
                        linkedMapOf(
                            "name" to "香港 IPLC 01",
                            "type" to "socks5",
                            "server" to "198.51.100.99",
                            "port" to 1080
                        )
                    )
                )
            )
            File(profileDir, "custom_proxies.yaml").writeText(customYaml)
            val dedupedOnLoad = repo.loadProfile(saved.meta.id)!!
            assertEquals(dedupedOnLoad.proxies.size, dedupedOnLoad.proxies.map { it.name }.toSet().size)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun migratesV1ProfilesToV2NonDestructivelyAndPersistsWorkspace() = runBlocking {
        val tempRoot = Files.createTempDirectory("configbox_v2_repo_test").toFile()
        try {
            val repo = ProfileRepository(tempRoot)
            val v1 = ConfigEngine.splitConfig(ConfigEngine.SAMPLE_CLASH_YAML, "旧版主力", "https://example.com/sub")
            repo.saveProfile(v1)

            val (migratedWs, settings) = repo.loadOrMigrateWorkspace()
            assertEquals(2, migratedWs.schemaVersion)
            assertEquals(v1.proxies.size, migratedWs.nodes.size)
            assertEquals(1, migratedWs.outputs.size)
            assertEquals(v1.meta.id, settings.activeOutputId)

            // v1 files remain intact on disk
            assertNotNull(repo.loadProfile(v1.meta.id))

            // Updating v2 workspace persists cleanly
            val updatedWs = migratedWs.copy(
                outputs = migratedWs.outputs.map { it.copy(name = "新版主力") }
            )
            repo.saveWorkspace(updatedWs)
            val reloadedWs = repo.loadWorkspace()!!
            assertEquals("新版主力", reloadedWs.outputs.first().name)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
