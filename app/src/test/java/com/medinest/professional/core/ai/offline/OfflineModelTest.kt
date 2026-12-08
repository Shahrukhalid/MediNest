package com.medinest.professional.core.ai.offline

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class OfflineModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val payload = ByteArray(300_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun caps(ramGb: Double, abi: String = "arm64-v8a", low: Boolean = false, freeGb: Double = 20.0) =
        DeviceCapabilities((ramGb * 1_073_741_824).toLong(), 0, listOf(abi), (freeGb * 1_073_741_824).toLong(), null, low)

    @Test fun deviceTiersFollowTheMemoryPolicy() {
        assertEquals(DeviceTier.RECOMMENDED, caps(11.3).tier)   // a "12 GB" phone reports ~11.3 GB
        assertEquals(DeviceTier.MINIMUM, caps(7.5).tier)        // an "8 GB" phone
        assertEquals(DeviceTier.UNSUPPORTED, caps(5.5).tier)
        assertEquals(DeviceTier.UNSUPPORTED, caps(16.0, abi = "x86_64").tier)
        assertEquals(DeviceTier.UNSUPPORTED, caps(16.0, low = true).tier)
        assertFalse(caps(16.0, freeGb = 4.5).hasRoomFor(OfflineModelSpec.APPROX_BYTES))
        assertTrue(caps(16.0, freeGb = 6.0).hasRoomFor(OfflineModelSpec.APPROX_BYTES))
    }

    @Test fun lighterModelCoversSmallerPhones() {
        val six = caps(5.6); val eight = caps(7.5); val twelve = caps(11.3)
        assertEquals(DeviceTier.UNSUPPORTED, six.tierFor(OfflineModels.MEDGEMMA))
        assertEquals(DeviceTier.MINIMUM, six.tierFor(OfflineModels.GEMMA_E2B))
        assertEquals(OfflineModels.GEMMA_E2B, six.recommendedModel())
        assertEquals(OfflineModels.GEMMA_E2B, eight.recommendedModel())   // MedGemma would only be "minimum" here
        assertEquals(OfflineModels.MEDGEMMA, twelve.recommendedModel())
        assertEquals(OfflineModels.GEMMA3_1B, caps(4.0).recommendedModel())   // Lite model for ~4 GB phones
        assertEquals(DeviceTier.RECOMMENDED, caps(4.0).tierFor(OfflineModels.GEMMA3_1B))
        assertNull(caps(2.5).recommendedModel()); assertFalse(caps(2.5).anySupported)
        assertTrue(OfflineModels.MEDGEMMA.medical); assertFalse(OfflineModels.GEMMA_E2B.medical)
        OfflineModels.all.mapNotNull { it.presetUrl }.forEach { assertTrue(it.startsWith("https://")) }
    }

    @Test fun checksumsAreNormalizedAndVerified() {
        assertEquals(sha, Checksums.normalize("\"sha256:${sha.uppercase()}\""))
        assertNull(Checksums.normalize("abc"))
        val f = tmp.newFile("m.bin").apply { writeBytes(payload) }
        assertTrue(verifyOrDelete(f, sha)); assertTrue(f.exists())
        val bad = tmp.newFile("bad.bin").apply { writeBytes(payload + 1) }
        assertFalse(verifyOrDelete(bad, sha)); assertFalse("a mismatching file is deleted", bad.exists())
    }

    @Test fun probeReadsHuggingFaceMetadataAndTokenStaysOnTheFirstHost() = runTest {
        server.enqueue(MockResponse().setHeader("X-Linked-Etag", "\"$sha\"").setHeader("X-Linked-Size", "300000").setHeader("Accept-Ranges", "bytes"))
        val info = ModelDownloader(OkHttpClient()).probe(server.url("/org/repo/resolve/main/m.litertlm"), "hf_token_123")
        assertEquals(sha, info.publishedSha256); assertEquals(300_000L, info.sizeBytes); assertTrue(info.acceptsRanges)
        val r = server.takeRequest()
        assertEquals("HEAD", r.method); assertEquals("Bearer hf_token_123", r.getHeader("Authorization"))
    }

    @Test fun downloadsResumesAndRestarts() = runTest {
        val dl = ModelDownloader(OkHttpClient())
        val part = tmp.root.resolve("m.part")
        // Fresh download.
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        assertEquals(300_000L, dl.download(server.url("/m"), null, part) { _, _ -> })
        assertTrue(verifyOrDelete(part, sha))

        // Resume: first 100 kB on disk, server answers 206 with the rest.
        part.writeBytes(payload.copyOf(100_000))
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 100000-299999/300000").setBody(Buffer().write(payload.copyOfRange(100_000, 300_000))))
        assertEquals(300_000L, dl.download(server.url("/m"), null, part) { _, _ -> })
        assertEquals("bytes=100000-", server.takeRequest().getHeader("Range"))
        assertTrue(verifyOrDelete(part, sha))

        // Server without range support answers 200: the file restarts from zero instead of being corrupted.
        part.writeBytes(ByteArray(50_000) { 9 })
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        dl.download(server.url("/m"), null, part) { _, _ -> }
        assertTrue(verifyOrDelete(part, sha))
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(401))
        try { dl.download(server.url("/m"), null, part) { _, _ -> }; fail() } catch (e: ModelDownloadException) { assertTrue(e.message!!.contains("licence")) }
    }

    @Test fun storeCommitsAndRemoves() {
        val store = ModelStore(tmp.root)
        assertNull(store.installed())
        val f = tmp.newFile("verified").apply { writeBytes(payload) }
        store.commit(f, InstalledModel(OfflineModelSpec.ID, store.modelFile.name, 300_000, sha, "example.org", 1L))
        assertEquals(sha, store.installed()!!.sha256); assertTrue(store.modelFile.exists())
        store.remove()
        assertNull(store.installed()); assertFalse(store.modelFile.exists())
    }
}
