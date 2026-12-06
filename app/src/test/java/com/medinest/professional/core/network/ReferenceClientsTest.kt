package com.medinest.professional.core.network

import com.medinest.professional.core.model.ReferenceError
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ReferenceClientsTest {
    private val server = MockWebServer()
    private val client = OkHttpClient()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    @Test fun rxnormSendsOnlyTheMedicineName() = runTest {
        server.enqueue(MockResponse().setBody("""{"drugGroup":{"conceptGroup":[{"conceptProperties":[{"rxcui":"1","name":"x","tty":"SCD"}]}]}}"""))
        val c = RxNormClient(client, server.url("/REST/"))
        val r = c.parse(c.searchRaw("amoxicillin 500"))
        assertEquals("1", r.single().rxcui)
        val req = server.takeRequest()
        assertEquals("/REST/drugs.json?name=amoxicillin%20500", req.path)
    }

    @Test fun openFdaNotFoundIsNoLabelAndRateLimitIsReported() = runTest {
        val c = OpenFdaLabelClient(client, server.url("/"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":"NOT_FOUND"}}"""))
        assertNull(c.labelRaw("308182"))
        val req = server.takeRequest().requestUrl!!
        assertEquals("/drug/label.json", req.encodedPath)
        assertEquals("openfda.rxcui:\"308182\"", req.queryParameter("search"))
        assertEquals("1", req.queryParameter("limit"))
        server.enqueue(MockResponse().setResponseCode(429))
        try { c.labelRaw("308182"); fail() } catch (e: ReferenceError.RateLimited) { }
        server.enqueue(MockResponse().setResponseCode(500))
        try { c.labelRaw("308182"); fail() } catch (e: ReferenceError.Upstream) { assertEquals(500, e.code) }
        try { c.labelRaw("1 OR 1"); fail() } catch (e: IllegalArgumentException) { }
    }
}
