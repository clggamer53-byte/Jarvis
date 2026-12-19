package com.jarvis.ai.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Where you are, the weather, and routes. Your position is used only for the question you asked
 * and is never saved. Weather and routes use free services that need no key.
 */
class LocationTools(private val context: Context) {

    private fun allowed() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Current position, or null with the reason in [why]. Blocks up to about 10 seconds: call off the main thread. */
    @SuppressLint("MissingPermission")
    fun position(): Pair<Location?, String> {
        if (!allowed()) return null to "I do not have location permission. Open JARVIS, turn on hands-free once and allow Location."
        val manager = context.getSystemService(LocationManager::class.java)
        if (!manager.isLocationEnabled) return null to "Location is switched off on the phone. Turn it on in settings."
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
            try { manager.isProviderEnabled(it) } catch (e: Exception) { false }
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                for (provider in providers) {
                    var found: Location? = null
                    val latch = CountDownLatch(1)
                    val cancel = CancellationSignal()
                    manager.getCurrentLocation(provider, cancel, context.mainExecutor) { found = it; latch.countDown() }
                    if (!latch.await(if (provider == LocationManager.GPS_PROVIDER) 8 else 5, TimeUnit.SECONDS)) cancel.cancel()
                    found?.let { return it to "" }
                }
            }
            val last = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
            if (last != null) return last to ""
        } catch (e: SecurityException) {
            return null to "Android would not give me the location. In app settings, set Location to Allow all the time for hands-free use."
        }
        return null to "I could not get a position fix. Try near a window or outside. If hands-free, set Location to Allow all the time in app settings."
    }

    fun where(): String {
        val (loc, why) = position()
        if (loc == null) return why
        val address = address(loc.latitude, loc.longitude)
        return "Latitude ${"%.5f".format(loc.latitude)}, longitude ${"%.5f".format(loc.longitude)}, accuracy about ${loc.accuracy.toInt()} metres." +
            (if (address != null) " Address: $address." else " (No street address available.)")
    }

    @Suppress("DEPRECATION")
    private fun address(lat: Double, lon: Double): String? = try {
        Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { a ->
            (0..a.maxAddressLineIndex).joinToString(", ") { a.getAddressLine(it) }.ifEmpty { null }
        }
    } catch (e: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun geocode(place: String): Triple<Double, Double, String>? {
        try {
            Geocoder(context, Locale.getDefault()).getFromLocationName(place, 1)?.firstOrNull()?.let {
                return Triple(it.latitude, it.longitude, it.getAddressLine(0) ?: place)
            }
        } catch (e: Exception) {
            // fall through to the second service
        }
        val json = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(place, "UTF-8")) ?: return null
        val first = JSONObject(json).optJSONArray("results")?.optJSONObject(0) ?: return null
        return Triple(first.getDouble("latitude"), first.getDouble("longitude"), first.optString("name", place) + ", " + first.optString("admin1"))
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "JARVIS-AI-Android")
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun sky(code: Int) = when (code) {
        0 -> "clear sky"
        1, 2 -> "mostly clear"
        3 -> "cloudy"
        45, 48 -> "fog"
        in 51..57 -> "drizzle"
        in 61..67 -> "rain"
        in 71..77 -> "snow"
        in 80..82 -> "rain showers"
        85, 86 -> "snow showers"
        95 -> "thunderstorm"
        96, 99 -> "thunderstorm with hail"
        else -> "unclear"
    }

    /** Weather now and today. A blank [place] means where you are. */
    fun weather(place: String): String {
        val lat: Double
        val lon: Double
        val label: String
        if (place.isBlank()) {
            val (loc, why) = position()
            if (loc == null) return why
            lat = loc.latitude; lon = loc.longitude
            label = address(lat, lon)?.split(",")?.take(2)?.joinToString(",")?.trim() ?: "your location"
        } else {
            val found = geocode(place) ?: return "I could not find a place called \"$place\"."
            lat = found.first; lon = found.second; label = found.third
        }
        val text = get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&timezone=auto&forecast_days=2" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code"
        ) ?: return "I could not reach the weather service. Check the internet."
        val json = JSONObject(text)
        val now = json.getJSONObject("current")
        val day = json.getJSONObject("daily")
        fun d(key: String, i: Int) = day.getJSONArray(key).get(i)
        return "Weather for $label. Now: ${now.getDouble("temperature_2m")} C, feels like ${now.getDouble("apparent_temperature")} C, " +
            "${sky(now.getInt("weather_code"))}, humidity ${now.getInt("relative_humidity_2m")}%, wind ${now.getDouble("wind_speed_10m")} km/h, rain now ${now.getDouble("precipitation")} mm. " +
            "Today: ${d("temperature_2m_min", 0)} to ${d("temperature_2m_max", 0)} C, ${sky(d("weather_code", 0).toString().toDouble().toInt())}, chance of rain ${d("precipitation_probability_max", 0)}%. " +
            "Tomorrow: ${d("temperature_2m_min", 1)} to ${d("temperature_2m_max", 1)} C, ${sky(d("weather_code", 1).toString().toDouble().toInt())}, chance of rain ${d("precipitation_probability_max", 1)}%."
    }

    /** Distance, time and road names of up to three driving routes. This does NOT include live traffic. */
    fun routes(destination: String): String {
        val (loc, why) = position()
        if (loc == null) return why
        val to = geocode(destination) ?: return "I could not find \"$destination\"."
        val text = get(
            "https://router.project-osrm.org/route/v1/driving/${loc.longitude},${loc.latitude};${to.second},${to.first}" +
                "?alternatives=true&overview=false&steps=true"
        ) ?: return "I could not reach the route service."
        val routes = JSONObject(text).optJSONArray("routes") ?: return "No driving route was found."
        val lines = (0 until minOf(3, routes.length())).map { i ->
            val route = routes.getJSONObject(i)
            val km = route.getDouble("distance") / 1000
            val min = (route.getDouble("duration") / 60).toInt()
            val steps = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
            val roads = (0 until steps.length()).map { steps.getJSONObject(it) }
                .filter { it.optString("name").isNotBlank() }
                .sortedByDescending { it.getDouble("distance") }
                .map { it.getString("name") }.distinct().take(3)
            "Route ${i + 1}: ${"%.1f".format(km)} km, about $min minutes without traffic, mainly via ${roads.joinToString(", ").ifEmpty { "local roads" }}."
        }
        return "From your position to ${to.third}.\n" + lines.joinToString("\n") +
            "\nThese times do NOT include live traffic. For live traffic and the fastest route right now, open Google Maps navigation."
    }
}
