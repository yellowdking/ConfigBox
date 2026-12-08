package com.configbox.app.sync

import com.configbox.app.engine.ConfigEngine
import com.yellowdking.synctool.envelope.SyncUri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ConfigBoxSyncTest {

    @Test
    fun builtinRelayUnsealAndRedactionWorks() {
        val uri = ConfigBoxRelayCodec.unsealBuiltinRelayUri()
        assertTrue(uri.startsWith("synctool://relay?v=1&u="))
        val prof = SyncUri.parseRelayUri(uri)
        assertTrue(prof.endpoint.isNotEmpty())
        assertTrue(prof.accessKey.isNotEmpty())
        assertTrue(prof.resolvedPins.isNotEmpty())

        val redacted = ConfigBoxRelayCodec.redactSecrets("error at ${prof.endpoint}#k=${prof.accessKey}")
        assertFalse(redacted.contains(prof.accessKey))
        assertFalse(redacted.contains(prof.endpoint))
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

            ks.setLocalLabel("Pixel 9 Pro")
            assertEquals("Pixel 9 Pro", ks.getLocalLabel())

            val starter = ConfigEngine.createBlankProfile("双端同步配置", withStarterGroupsAndRules = true)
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
        } finally {
            dir.deleteRecursively()
        }
    }
}
