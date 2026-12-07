package com.medinest.professional.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PlacesClientTest {
    private val server = MockWebServer()
    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private val body = """
        {"places":[
          {"id":"far","displayName":{"text":"City Hospital"},"formattedAddress":"Main Rd","location":{"latitude":24.90,"longitude":67.00},
           "googleMapsUri":"https://maps.google.com/?cid=1","primaryType":"hospital","currentOpeningHours":{"openNow":true},"nationalPhoneNumber":"021 111 222"},
          {"id":"near","displayName":{"text":"Clinic Hospital"},"location":{"latitude":24.861,"longitude":67.001}},
          {"id":"bad","location":{"latitude":1,"longitude":1}}
        ]}
    """.trimIndent()

    @Test fun sendsOnlyLocationRadiusAndTypesWithKeyAndFieldMask() = runTest {
        server.enqueue(MockResponse().setBody(body))
        val r = PlacesClient(endpoint = server.url("/v1/places:searchNearby")).nearby("k".repeat(39), 24.8607, 67.0011, 5000.0, PlaceKind.PHARMACY)
        val req = server.takeRequest()
        assertEquals("k".repeat(39), req.getHeader("X-Goog-Api-Key"))
        assertEquals(PlacesClient.FIELD_MASK, req.getHeader("X-Goog-FieldMask"))
        val sent = JSONObject(req.body.readUtf8())
        assertEquals(setOf("includedTypes", "maxResultCount", "rankPreference", "locationRestriction"), sent.keys().asSequence().toSet())
        assertEquals("pharmacy", sent.getJSONArray("includedTypes").getString(0))
        assertEquals(5000.0, sent.getJSONObject("locationRestriction").getJSONObject("circle").getDouble("radius"), 0.0)
        // Sorted by distance; unnamed places dropped; missing fields stay null.
        assertEquals(listOf("near", "far"), r.map { it.id })
        assertNull(r[0].openNow); assertEquals(true, r[1].openNow); assertEquals("021 111 222", r[1].phone)
        assertTrue(r[0].distanceKm < 0.1)
    }

    @Test fun rejectedKeyIsReportedAsInvalid() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("{\"error\":{\"message\":\"API key not valid\"}}"))
        try { PlacesClient(endpoint = server.url("/x")).nearby("k", 0.0, 0.0, 1000.0, PlaceKind.HOSPITAL); fail() }
        catch (e: PlacesException) { assertTrue(e.invalidKey) }
    }

    @Test fun haversineDistance() {
        // Karachi to Lahore is roughly 1,030 km in a straight line.
        val d = PlacesClient.distanceKm(24.8607, 67.0011, 31.5204, 74.3587)
        assertTrue(d in 1000.0..1060.0)
        assertEquals(0.0, PlacesClient.distanceKm(1.0, 1.0, 1.0, 1.0), 1e-9)
    }
}
