package com.configbox.app.sync

import com.configbox.app.engine.ConfigEngine
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.yellowdking.synctool.envelope.SyncUri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class ConfigBoxSyncTest {

    @Test
    fun officialRelayLockedByDefaultAndSyntheticPbkdf2RoundtripWorks() {
        assertEquals("", ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(""))
        assertNull(ConfigBoxRelayCodec.verifyOfficialUnlockCode("wrong-verification-code"))

        val placeholder = SyncUri.parseRelayUri(ConfigBoxRelayCodec.LOCKED_PLACEHOLDER_URI)
        assertTrue(placeholder.endpoint.contains("127.0.0.1:1"))

        val syntheticUri =
            "synctool://relay?v=1&u=https%3A%2F%2F198.51.100.9%3A54843" +
                "&pin=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" +
                "#k=abcdefghijklmnopqrstuvwxyz0123456789ABCDEF"
        val key = ConfigBoxRelayCodec.derivePbkdf2Sha256Key32(
            "synthetic-pass".toByteArray(StandardCharsets.UTF_8),
            "synthetic-salt".toByteArray(StandardCharsets.UTF_8),
            1024
        )
        val (sealedHex, tagHex) = ConfigBoxRelayCodec.sealRelayUriWithKey(syntheticUri, key)
        assertEquals(syntheticUri, ConfigBoxRelayCodec.unsealRelayUriWithKey(sealedHex, tagHex, key))

        val wrongKey = ConfigBoxRelayCodec.derivePbkdf2Sha256Key32(
            "wrong-pass".toByteArray(StandardCharsets.UTF_8),
            "synthetic-salt".toByteArray(StandardCharsets.UTF_8),
            1024
        )
        assertEquals("", ConfigBoxRelayCodec.unsealRelayUriWithKey(sealedHex, tagHex, wrongKey))

        val redacted = ConfigBoxRelayCodec.redactSecrets("error at https://127.0.0.1:1#k=secret12345678901234567890123456")
        assertFalse(redacted.contains("secret123456"))
        assertFalse(redacted.contains("127.0.0.1:1"))
    }

    @Test
    fun keyStoreAndSyncBundleRoundtripMatchesDesktopSchema() = runBlocking {
        val dir = Files.createTempDirectory("cb_sync_test").toFile()
        try {
            val ks = ConfigBoxKeyStore(dir)
            val seed1 = ks.loadOrCreateMasterSeed()
            val seed2 = ks.loadOrCreateMasterSeed()
            assertEquals(32, seed1.size)
            assertTrue(seed1.contentEquals(seed2))

            val defaultRelay = ks.loadRelaySettings()
            assertEquals("default", defaultRelay.mode)
            assertEquals("", defaultRelay.officialKeyHex)

            ks.setLocalLabel("Pixel 9 Pro")
            assertEquals("Pixel 9 Pro", ks.getLocalLabel())

            val starter = ConfigEngine.createBlankProfile("双端同步配置", true)
            val bundle = ConfigBoxSyncBundle(
                schemaVersion = 1,
                exportedAt = "2026-12-08T06:00:00Z",
                sourcePlatform = "windows",
                sourceDevice = "Desktop-PC",
                activeProfileId = starter.meta.id,
                profiles = listOf(starter)
            )
            val raw = ConfigBoxRelayCodec.bundleJson.encodeToString(ConfigBoxSyncBundle.serializer(), bundle)
            assertTrue(raw.contains("\"schemaVersion\":1"))
            assertTrue(raw.contains("\"activeProfileId\":\"${starter.meta.id}\""))

            val decoded = ConfigBoxRelayCodec.bundleJson.decodeFromString(ConfigBoxSyncBundle.serializer(), raw)
            assertEquals(1, decoded.profiles.size)
            assertEquals("双端同步配置", decoded.profiles[0].meta.name)
            assertEquals("windows", decoded.sourcePlatform)

            // v2 wire format parity with ConfigBox-Desktop
            var ws = ConfigEngine.defaultWorkspaceData()
            val out0 = ws.outputs.first().copy(
                nodeSelectionMode = NodeSelectionMode.TAGS,
                selectedTags = listOf("香港"),
                groupMode = GroupOrchestrationMode.BOARD,
                customGroups = listOf(
                    ConfigEngine.buildProxyGroup(
                        name = "🏠 落地",
                        type = "select",
                        proxies = listOf("DIRECT"),
                        dialerProxyGroup = "🚀 节点选择"
                    )
                )
            )
            ws = ws.copy(outputs = listOf(out0))
            val bundleV2 = ConfigBoxSyncBundle(
                schemaVersion = 2,
                exportedAt = "2026-12-13T12:00:00Z",
                sourcePlatform = "android",
                sourceDevice = "Pixel 9 Pro",
                activeOutputId = out0.id,
                workspace = ws
            )
            val rawV2 = ConfigBoxRelayCodec.bundleJson.encodeToString(ConfigBoxSyncBundle.serializer(), bundleV2)
            assertTrue(rawV2.contains("\"schemaVersion\":2"))
            assertTrue(rawV2.contains("\"nodeSelectionMode\":\"tags\""))
            assertTrue(rawV2.contains("\"groupMode\":\"board\""))
            assertTrue(rawV2.contains("\"dialerProxyGroup\":\"🚀 节点选择\""))

            val parcelV2 = ConfigBoxRelayCodec.buildParcel(bundleV2, "Pixel 9 Pro")
            assertEquals(ConfigBoxRelayCodec.SCHEMA_V2, parcelV2.schema)
            val parcelV1 = ConfigBoxRelayCodec.buildParcel(bundle, "Desktop-PC")
            assertEquals(ConfigBoxRelayCodec.SCHEMA, parcelV1.schema)
        } finally {
            dir.deleteRecursively()
        }
    }
}
