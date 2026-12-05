package com.ultron.ai.data.remote

import com.ultron.ai.data.prefs.SecurePrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DigiGoldQuote(
    val ratePerGramInr: Double,
    val userGrams: Double,
    val totalValueInr: Double,
    val source: String,
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

class DigiGoldRepository(
    private val prefs: SecurePrefsManager,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchLiveQuote(): Result<DigiGoldQuote> = withContext(Dispatchers.IO) {
        val userGrams = prefs.getDigiGoldGrams()
        val optionalKey = prefs.getGoldApiKey()

        // 1. Optional user-supplied GoldAPI.io key
        if (optionalKey.isNotBlank()) {
            val keyed = tryFetchGoldApiIo(optionalKey, userGrams)
            if (keyed.isSuccess) return@withContext keyed
        }

        // 2. Primary free keyless REST API: gold-api.com (XAU/USD) + open.er-api.com (USD/INR)
        val primary = tryFetchKeylessSpotAndFx(userGrams)
        if (primary.isSuccess) return@withContext primary

        // 3. Secondary free keyless REST API fallback: fawazahmed0 currency-api (XAU -> INR)
        val secondary = tryFetchFawazGoldInr(userGrams)
        if (secondary.isSuccess) return@withContext secondary

        Result.failure(
            primary.exceptionOrNull()
                ?: secondary.exceptionOrNull()
                ?: IllegalStateException("Unable to reach live gold pricing endpoints.")
        )
    }

    private fun tryFetchGoldApiIo(apiKey: String, grams: Double): Result<DigiGoldQuote> = runCatching {
        val req = Request.Builder()
            .url("https://www.goldapi.io/api/XAU/INR")
            .header("x-access-token", apiKey)
            .header("Content-Type", "application/json")
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("GoldAPI HTTP ${res.code}")
            val body = res.body?.string() ?: error("Empty response")
            val json = JSONObject(body)
            val perGram24k = when {
                json.has("price_gram_24k") -> json.getDouble("price_gram_24k")
                json.has("price") -> json.getDouble("price") / TROY_OUNCE_GRAMS
                else -> error("Missing price field")
            }
            DigiGoldQuote(
                ratePerGramInr = perGram24k,
                userGrams = grams,
                totalValueInr = perGram24k * grams,
                source = "GoldAPI.io (24K XAU/INR)"
            )
        }
    }

    private fun tryFetchKeylessSpotAndFx(grams: Double): Result<DigiGoldQuote> = runCatching {
        val goldReq = Request.Builder()
            .url("https://api.gold-api.com/price/XAU")
            .build()
        val xauUsd = httpClient.newCall(goldReq).execute().use { res ->
            if (!res.isSuccessful) error("gold-api HTTP ${res.code}")
            val json = JSONObject(res.body?.string() ?: error("Empty XAU body"))
            json.getDouble("price")
        }

        val fxReq = Request.Builder()
            .url("https://open.er-api.com/v6/latest/USD")
            .build()
        val usdInr = httpClient.newCall(fxReq).execute().use { res ->
            if (!res.isSuccessful) error("FX HTTP ${res.code}")
            val json = JSONObject(res.body?.string() ?: error("Empty FX body"))
            json.getJSONObject("rates").getDouble("INR")
        }

        val perGram24kInr = (xauUsd * usdInr) / TROY_OUNCE_GRAMS
        DigiGoldQuote(
            ratePerGramInr = perGram24kInr,
            userGrams = grams,
            totalValueInr = perGram24kInr * grams,
            source = "Live Spot XAU/USD + USD/INR"
        )
    }

    private fun tryFetchFawazGoldInr(grams: Double): Result<DigiGoldQuote> = runCatching {
        val req = Request.Builder()
            .url("https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/xau.json")
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("Currency-API HTTP ${res.code}")
            val json = JSONObject(res.body?.string() ?: error("Empty body"))
            val inrPerOz = json.getJSONObject("xau").getDouble("inr")
            val perGram24kInr = inrPerOz / TROY_OUNCE_GRAMS
            DigiGoldQuote(
                ratePerGramInr = perGram24kInr,
                userGrams = grams,
                totalValueInr = perGram24kInr * grams,
                source = "Global XAU/INR Index"
            )
        }
    }

    companion object {
        private const val TROY_OUNCE_GRAMS = 31.1034768
    }
}
