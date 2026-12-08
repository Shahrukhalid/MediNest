package com.medinest.professional.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A rejected key must say why (the provider's own reason), so users can fix scopes, projects or typos. */
class ProviderErrorTest {
    private val server = MockWebServer()

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    @Test fun `rejected OpenAI key shows the provider reason`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"error":{"message":"You have insufficient permissions for this operation. Missing scopes: api.model.read.","type":"invalid_request_error"}}"""),
        )
        val api = OpenAiApi(server.url("/v1/"), OkHttpClient())
        val check = api.check("sk-test-0000000000000000000000")
        assertFalse(check.ok)
        assertTrue(check.message, check.message.contains("Missing scopes: api.model.read"))
        assertTrue(server.takeRequest().getHeader("Authorization") == "Bearer sk-test-0000000000000000000000")
    }

    @Test fun `rejected key without a JSON body keeps the plain message`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("nope"))
        val check = OpenAiApi(server.url("/v1/"), OkHttpClient()).check("sk-test-0000000000000000000000")
        assertFalse(check.ok)
        assertTrue(check.message.startsWith("The AI service rejected the key"))
    }
}
