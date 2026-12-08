package com.medinest.professional.core.cloud

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DriveBackupClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var client: DriveBackupClient

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = DriveBackupClient(OkHttpClient(), server.url("/drive/v3/"), server.url("/upload/drive/v3/"))
    }

    @After fun tearDown() = server.shutdown()

    @Test fun listsOnlyTheAppDataFolderWithBearerToken() {
        server.enqueue(MockResponse().setBody("""{"files":[{"id":"a","name":"medinest-backup-1.mnbackup","size":"2048","modifiedTime":"2026-12-08T03:00:00Z"}]}"""))
        val files = client.list("tok")
        assertEquals("a", files.single().id)
        assertEquals(2048L, files.single().sizeBytes)
        val req = server.takeRequest()
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        assertEquals("appDataFolder", req.requestUrl!!.queryParameter("spaces"))
    }

    @Test fun uploadUsesResumableSessionIntoAppDataFolder() {
        val f = tmp.newFile("b.mnbackup").apply { writeBytes(ByteArray(10) { it.toByte() }) }
        server.enqueue(MockResponse().setHeader("Location", server.url("/upload/session/123").toString()))
        server.enqueue(MockResponse().setBody("""{"id":"new","name":"x.mnbackup","size":"10","modifiedTime":"2026-12-08T03:00:00Z"}"""))
        val up = client.upload("tok", f, "x.mnbackup")
        assertEquals("new", up.id)
        val start = server.takeRequest()
        assertEquals("resumable", start.requestUrl!!.queryParameter("uploadType"))
        assertTrue(start.body.readUtf8().contains("\"appDataFolder\""))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals(10L, put.bodySize)
    }

    @Test fun expiredTokenGivesClearMessage() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid Credentials"}}"""))
        try { client.account("bad"); fail("expected") } catch (e: DriveException) {
            assertEquals(401, e.status)
            assertTrue(e.message!!.contains("Connect Google Drive again"))
        }
    }

    @Test fun downloadWritesFile() {
        server.enqueue(MockResponse().setBody("cipher"))
        val dest = tmp.newFile("d")
        client.download("tok", "abc", dest)
        assertEquals("cipher", dest.readText())
        assertEquals("media", server.takeRequest().requestUrl!!.queryParameter("alt"))
    }
}
