package com.ultron.ai.data.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class WeatherSnapshot(
    val tempCelsius: Double,
    val humidityPercent: Int = 0,
    val rainMm: Double = 0.0,
    val rainProbabilityPct: Int = 0,
    val tempMinC: Double = tempCelsius,
    val tempMaxC: Double = tempCelsius,
    val conditionLabel: String,
    val city: String,
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

data class BatterySnapshot(
    val percent: Int,
    val isCharging: Boolean
)

class SystemTelemetryRepository(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)

    fun readBatterySnapshot(): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val pct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 100
        }
        return BatterySnapshot(percent = pct, isCharging = isCharging)
    }

    suspend fun fetchCurrentWeather(locationQuery: String? = null): Result<WeatherSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanQuery = locationQuery?.trim().orEmpty()
                val useCurrentLocation = cleanQuery.isEmpty() ||
                    cleanQuery.equals("current", ignoreCase = true) ||
                    cleanQuery.equals("here", ignoreCase = true) ||
                    cleanQuery.equals("my location", ignoreCase = true)

                var lat = 28.6139
                var lon = 77.2090
                var city = "LOCAL"

                if (!useCurrentLocation) {
                    val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${Uri.encode(cleanQuery)}&count=1&language=en&format=json"
                    val geoReq = Request.Builder().url(geoUrl).build()
                    httpClient.newCall(geoReq).execute().use { res ->
                        if (!res.isSuccessful) error("Geocoding HTTP ${res.code}")
                        val raw = res.body?.string() ?: error("Empty geocoding body")
                        val results = JSONObject(raw).optJSONArray("results")
                            ?: error("Location \"$cleanQuery\" not found.")
                        if (results.length() == 0) error("Location \"$cleanQuery\" not found.")
                        val first = results.getJSONObject(0)
                        lat = first.getDouble("latitude")
                        lon = first.getDouble("longitude")
                        val name = first.optString("name", cleanQuery)
                        val country = first.optString("country", "")
                        city = if (country.isNotBlank()) "$name, $country" else name
                    }
                } else {
                    val gpsLocation = withTimeoutOrNull(3500L) { fetchFusedLocation() }
                    if (gpsLocation != null) {
                        lat = gpsLocation.latitude
                        lon = gpsLocation.longitude
                        city = reverseGeocodeCity(lat, lon) ?: "GPS (${String.format(Locale.US, "%.2f", lat)}, ${String.format(Locale.US, "%.2f", lon)})"
                    } else {
                        val ipReq = Request.Builder().url("https://ipwho.is/").build()
                        httpClient.newCall(ipReq).execute().use { res ->
                            if (res.isSuccessful) {
                                val raw = res.body?.string()
                                if (!raw.isNullOrBlank()) {
                                    val geoJson = JSONObject(raw)
                                    if (geoJson.optBoolean("success", true)) {
                                        lat = geoJson.optDouble("latitude", lat)
                                        lon = geoJson.optDouble("longitude", lon)
                                        city = geoJson.optString("city", city).ifBlank { city }
                                    }
                                }
                            }
                        }
                    }
                }

                val weatherUrl =
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code" +
                        "&daily=precipitation_probability_max,temperature_2m_max,temperature_2m_min" +
                        "&timezone=auto&forecast_days=1"
                val weatherReq = Request.Builder().url(weatherUrl).build()

                httpClient.newCall(weatherReq).execute().use { res ->
                    if (!res.isSuccessful) error("Weather HTTP ${res.code}")
                    val raw = res.body?.string() ?: error("Empty weather body")
                    val root = JSONObject(raw)
                    val current = root.getJSONObject("current")
                    val daily = root.optJSONObject("daily")

                    val temp = current.getDouble("temperature_2m")
                    val humidity = current.optInt("relative_humidity_2m", 0)
                    val rainMm = current.optDouble("precipitation", 0.0)
                    val code = current.optInt("weather_code", 0)

                    val rainProb = daily?.optJSONArray("precipitation_probability_max")?.optInt(0, 0) ?: 0
                    val maxTemp = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, temp) ?: temp
                    val minTemp = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, temp) ?: temp

                    WeatherSnapshot(
                        tempCelsius = temp,
                        humidityPercent = humidity,
                        rainMm = rainMm,
                        rainProbabilityPct = rainProb,
                        tempMinC = minTemp,
                        tempMaxC = maxTemp,
                        conditionLabel = mapWmoCode(code),
                        city = city
                    )
                }
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFusedLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        val lastLoc = suspendCancellableCoroutine<Location?> { cont ->
            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
        if (lastLoc != null) return lastLoc

        val tokenSource = CancellationTokenSource()
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { tokenSource.cancel() }
            fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                tokenSource.token
            )
                .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeCity(lat: Double, lon: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        val list = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
        list?.firstOrNull()?.let { addr ->
            addr.locality ?: addr.subAdminArea ?: addr.adminArea
        }
    }.getOrNull()

    private fun mapWmoCode(code: Int): String = when (code) {
        0 -> "CLEAR"
        1, 2, 3 -> "CLOUDY"
        45, 48 -> "FOG"
        in 51..67 -> "RAIN"
        in 71..77 -> "SNOW"
        in 80..82 -> "SHOWERS"
        in 95..99 -> "STORM"
        else -> "AMBIENT"
    }
}
