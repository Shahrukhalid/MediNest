package com.medinest.professional.core.network

import com.medinest.professional.core.model.DrugConcept
import com.medinest.professional.core.model.DrugLabel
import com.medinest.professional.core.model.ReferenceError
import com.medinest.professional.core.model.ReferenceParsers
import com.medinest.professional.core.model.ReferenceSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Extensible reference interfaces (Part 16). A regional catalog is added by implementing one of these and
 * registering it in `ReferenceRepository`. Requests carry only a medicine name or concept ID, never patient data.
 */
interface DrugTerminologyService {
    val source: ReferenceSource
    /** Raw JSON of the search, so it can be cached exactly as received. */
    suspend fun searchRaw(name: String): String
    fun parse(raw: String): List<DrugConcept>
}

interface DrugLabelService {
    val source: ReferenceSource
    /** Raw JSON, or null when the service has no label for this concept. */
    suspend fun labelRaw(rxcui: String): String?
    fun parse(raw: String): DrugLabel?
}

private val SHARED_CLIENT: OkHttpClient by lazy {
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
}

/** GET returning the body; 404 → null; other failures → [ReferenceError]. */
internal suspend fun httpGet(client: OkHttpClient, url: HttpUrl): String? = withContext(Dispatchers.IO) {
    try {
        client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            when {
                r.isSuccessful -> r.body?.string().orEmpty()
                r.code == 404 -> null
                r.code == 429 -> throw ReferenceError.RateLimited()
                else -> throw ReferenceError.Upstream(r.code)
            }
        }
    } catch (e: IOException) {
        throw ReferenceError.Network(e.message ?: "connection failed")
    }
}

/** RxNav REST API from the U.S. National Library of Medicine (public, no key). */
class RxNormClient(private val client: OkHttpClient, private val base: HttpUrl) : DrugTerminologyService {
    @Inject constructor() : this(SHARED_CLIENT, "https://rxnav.nlm.nih.gov/REST/".toHttpUrl())

    override val source = ReferenceSource.RXNORM
    override suspend fun searchRaw(name: String): String {
        val url = base.newBuilder().addPathSegment("drugs.json").addQueryParameter("name", name).build()
        return httpGet(client, url) ?: "{}"
    }
    override fun parse(raw: String) = ReferenceParsers.rxnormDrugs(raw)
}

/** openFDA drug label API (public; works without a key at low request rates). */
class OpenFdaLabelClient(private val client: OkHttpClient, private val base: HttpUrl) : DrugLabelService {
    @Inject constructor() : this(SHARED_CLIENT, "https://api.fda.gov/".toHttpUrl())

    override val source = ReferenceSource.OPENFDA
    override suspend fun labelRaw(rxcui: String): String? {
        require(rxcui.all { it.isDigit() } && rxcui.isNotEmpty()) { "Invalid RxCUI" }
        val url = base.newBuilder().addPathSegments("drug/label.json")
            .addQueryParameter("search", "openfda.rxcui:\"$rxcui\"").addQueryParameter("limit", "1").build()
        return httpGet(client, url)
    }
    override fun parse(raw: String) = ReferenceParsers.openFdaLabel(raw)
}
