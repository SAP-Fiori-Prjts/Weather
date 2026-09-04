package com.t.weatherapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    // ── UI state ──────────────────────────────────────────────────────────────
    private var uiSubtitleStatus         by mutableStateOf("Locating device...")
    private var isLocationPermissionGranted by mutableStateOf(false)
    private var isPermissionPermanentlyDenied by mutableStateOf(false)
    private var hourlyForecastList       by mutableStateOf<List<Double>>(emptyList())
    private var hourlyWeatherCodesList   by mutableStateOf<List<Int>>(emptyList())
    private var uiLocationName           by mutableStateOf("My Location")
    private var deviceCurrentHour        by mutableStateOf(0)
    private var uiSunriseTime            by mutableStateOf("--:-- AM")
    private var uiSunsetTime             by mutableStateOf("--:-- PM")
    private var uiWeatherCode            by mutableStateOf(0)
    private var uiWindSpeed              by mutableStateOf("-- km/h")
    private var uiHumidity               by mutableStateOf("--%")
    private var uiPrecipitationProb      by mutableStateOf("--%")
    private var uiAirQualityText         by mutableStateOf("--")
    private var uiUVIndex                by mutableStateOf("--")
    private var isNightModeActive        by mutableStateOf(false)
    private var dailyWeatherCodesList    by mutableStateOf<List<Int>>(emptyList())
    private var dailyMinTempsList        by mutableStateOf<List<Double>>(emptyList())
    private var dailyMaxTempsList        by mutableStateOf<List<Double>>(emptyList())
    private var uiLastUpdated            by mutableStateOf("")
    private var isRefreshing             by mutableStateOf(false)
    private var isOffline                by mutableStateOf(false)

    // Raw Celsius values — WeatherScreen converts to °C or °F for display
    private var currentTempCelsius       by mutableStateOf(0.0)
    private var feelsLikeCelsius         by mutableStateOf(0.0)
    private var isCelsius                by mutableStateOf(true)
    private var lastFetchTimestamp       by mutableStateOf(0L)

    private var backgroundLocationRequested = false
    private var trackingEnsured = false
    private var isBackgroundPermissionMissing by mutableStateOf(false)

    // ── UI variant toggle — set true to test new Frosted Glass design ─────────
    private val useNewUI = true

    // ── Network / API ─────────────────────────────────────────────────────────
    private val weatherRetrofit by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    private val aqiRetrofit by lazy {
        Retrofit.Builder()
            .baseUrl("https://air-quality-api.open-meteo.com/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    private val weatherApiService    by lazy { weatherRetrofit.create(WeatherApiService::class.java) }
    private val airQualityApiService by lazy { aqiRetrofit.create(AirQualityApiService::class.java) }

    // ── Permission launchers ──────────────────────────────────────────────────
    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) ensureTrackingRunning() }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
                   || permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("location_granted", true).apply()
            isLocationPermissionGranted = true
            isPermissionPermanentlyDenied = false
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
        } else {
            // Detect "Don't ask again" — shouldShowRequestPermissionRationale returns false
            val canAskAgain = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
            isPermissionPermanentlyDenied = !canAskAgain
            uiSubtitleStatus = if (isPermissionPermanentlyDenied)
                "Permission blocked — open Settings to allow"
            else
                "Location permission denied."
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LaunchedEffect(Unit) {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                val savedGranted = prefs.getBoolean("location_granted", false)
                isCelsius = prefs.getBoolean("is_celsius", true)
                val systemGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                if (savedGranted && systemGranted) {
                    isLocationPermissionGranted = true
                    fetchLocationAndWeather()
                    requestBackgroundLocationIfNeeded()
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }

            if (useNewUI) {
                WeatherScreenV2(
                    locationName              = uiLocationName,
                    currentTempC              = currentTempCelsius,
                    feelsLikeC                = feelsLikeCelsius,
                    isCelsius                 = isCelsius,
                    statusText                = uiSubtitleStatus,
                    hourlyForecast            = hourlyForecastList,
                    hourlyWeatherCodes        = hourlyWeatherCodesList,
                    dailyWeatherCodes         = dailyWeatherCodesList,
                    dailyMinTemps             = dailyMinTempsList,
                    dailyMaxTemps             = dailyMaxTempsList,
                    currentHour               = deviceCurrentHour,
                    sunriseTime               = uiSunriseTime,
                    sunsetTime                = uiSunsetTime,
                    currentWeatherCode        = uiWeatherCode,
                    windSpeed                 = uiWindSpeed,
                    humidity                  = uiHumidity,
                    uvIndex                   = uiUVIndex,
                    rainProbability           = uiPrecipitationProb,
                    airQualityLabel           = uiAirQualityText,
                    lastUpdated               = uiLastUpdated,
                    lastFetchTimestamp        = lastFetchTimestamp,
                    isNightMode               = isNightModeActive,
                    isPermissionGranted       = isLocationPermissionGranted,
                    isPermissionPermanentlyDenied = isPermissionPermanentlyDenied,
                    isOffline                 = isOffline,
                    isBackgroundPermissionMissing = isBackgroundPermissionMissing,
                    isRefreshing              = isRefreshing,
                    onRefresh                 = { fetchLocationAndWeather() },
                    onToggleUnit              = { toggleTemperatureUnit() },
                    onShare                   = { shareWeather() },
                    onRequestPermissions      = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onOpenSettings            = { openAppSettings() },
                    onDismissBackgroundBanner = { isBackgroundPermissionMissing = false }
                )
            } else {
                WeatherScreen(
                    locationName              = uiLocationName,
                    currentTempC              = currentTempCelsius,
                    feelsLikeC                = feelsLikeCelsius,
                    isCelsius                 = isCelsius,
                    statusText                = uiSubtitleStatus,
                    hourlyForecast            = hourlyForecastList,
                    hourlyWeatherCodes        = hourlyWeatherCodesList,
                    dailyWeatherCodes         = dailyWeatherCodesList,
                    dailyMinTemps             = dailyMinTempsList,
                    dailyMaxTemps             = dailyMaxTempsList,
                    currentHour               = deviceCurrentHour,
                    sunriseTime               = uiSunriseTime,
                    sunsetTime                = uiSunsetTime,
                    currentWeatherCode        = uiWeatherCode,
                    windSpeed                 = uiWindSpeed,
                    humidity                  = uiHumidity,
                    uvIndex                   = uiUVIndex,
                    rainProbability           = uiPrecipitationProb,
                    airQualityLabel           = uiAirQualityText,
                    lastUpdated               = uiLastUpdated,
                    lastFetchTimestamp        = lastFetchTimestamp,
                    isNightMode               = isNightModeActive,
                    isPermissionGranted       = isLocationPermissionGranted,
                    isPermissionPermanentlyDenied = isPermissionPermanentlyDenied,
                    isOffline                 = isOffline,
                    isBackgroundPermissionMissing = isBackgroundPermissionMissing,
                    isRefreshing              = isRefreshing,
                    onRefresh                 = { fetchLocationAndWeather() },
                    onToggleUnit              = { toggleTemperatureUnit() },
                    onShare                   = { shareWeather() },
                    onRequestPermissions      = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onOpenSettings            = { openAppSettings() },
                    onDismissBackgroundBanner = { isBackgroundPermissionMissing = false }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-check foreground location — user may have just come back from Settings
        val nowGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (nowGranted && !isLocationPermissionGranted) {
            isLocationPermissionGranted = true
            isPermissionPermanentlyDenied = false
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
            return
        }

        // Detect background location granted via Settings (Android 11+ forces this path)
        if (isLocationPermissionGranted && !trackingEnsured && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bgGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (bgGranted) {
                trackingEnsured = true
                isBackgroundPermissionMissing = false
                ensureTrackingRunning()
            }
        }

        // Auto-refresh if data is stale (>30 min) or missing
        val thirtyMin = 30 * 60 * 1000L
        val isStale = lastFetchTimestamp > 0 && (System.currentTimeMillis() - lastFetchTimestamp) > thirtyMin
        if (isLocationPermissionGranted && (hourlyForecastList.isEmpty() || isStale) && !isRefreshing) {
            fetchLocationAndWeather()
        }
    }

    // ── Permission / tracking helpers ─────────────────────────────────────────
    private fun requestBackgroundLocationIfNeeded() {
        if (backgroundLocationRequested) return
        backgroundLocationRequested = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) {
                ensureTrackingRunning()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Android 11+: OS blocks the background location dialog entirely.
                // Show an in-app banner guiding the user to Settings instead.
                isBackgroundPermissionMissing = true
            } else {
                // Android 10 only: dialog is still allowed
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        } else {
            ensureTrackingRunning()
        }
    }

    private fun ensureTrackingRunning() {
        trackingEnsured = true
        val wm = WorkManager.getInstance(this)

        // Log one entry immediately when the app opens
        wm.enqueue(OneTimeWorkRequestBuilder<LocationLoggingWorker>().build())

        // Calculate delay to the next 15-min clock boundary (:00, :15, :30, :45)
        val now = Calendar.getInstance()
        val minuteOfHour = now.get(Calendar.MINUTE)
        val secondOfMinute = now.get(Calendar.SECOND)
        val minutesToNext = 15 - (minuteOfHour % 15)
        val delaySeconds = (minutesToNext * 60 - secondOfMinute).toLong().coerceAtLeast(1)

        val periodicReq = PeriodicWorkRequestBuilder<LocationLoggingWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(
            "BackgroundLocationTracker",
            ExistingPeriodicWorkPolicy.UPDATE,
            periodicReq
        )
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        )
    }

    // ── Location + weather fetch ──────────────────────────────────────────────
    @SuppressLint("MissingPermission")
    private fun fetchLocationAndWeather() {
        if (isRefreshing) return
        isOffline = !isNetworkAvailable()
        if (isOffline && hourlyForecastList.isNotEmpty()) return  // keep showing cached data
        if (isOffline) {
            // No internet and no cached data — show the offline error screen immediately
            isRefreshing = false
            uiSubtitleStatus = "No internet connection"
            return
        }

        isRefreshing = true
        uiSubtitleStatus = "Finding your location..."
        val fusedClient = LocationServices.getFusedLocationProviderClient(this)

        fusedClient.lastLocation.addOnSuccessListener { last ->
            if (last != null) {
                val ageMs = System.currentTimeMillis() - last.time
                if (ageMs < 5 * 60 * 1000L) {
                    processLocationAndFetchWeather(last.latitude, last.longitude)
                } else {
                    // Last location is stale — get fresh fix, fall back to stale if needed
                    uiSubtitleStatus = "Updating GPS..."
                    fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener { loc ->
                            processLocationAndFetchWeather(
                                loc?.latitude ?: last.latitude,
                                loc?.longitude ?: last.longitude
                            )
                        }
                        .addOnFailureListener { processLocationAndFetchWeather(last.latitude, last.longitude) }
                }
            } else {
                uiSubtitleStatus = "Waiting for GPS fix..."
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { loc ->
                        if (loc != null) processLocationAndFetchWeather(loc.latitude, loc.longitude)
                        else {
                            uiSubtitleStatus = "GPS unavailable — try moving outdoors"
                            isRefreshing = false
                        }
                    }
                    .addOnFailureListener {
                        uiSubtitleStatus = "Location error — pull to retry"
                        isRefreshing = false
                    }
            }
        }.addOnFailureListener {
            uiSubtitleStatus = "Location sensor failed — pull to retry"
            isRefreshing = false
        }
    }

    private fun processLocationAndFetchWeather(lat: Double, lon: Double) {
        uiSubtitleStatus = "Loading weather..."
        deviceCurrentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        isNightModeActive = (deviceCurrentHour < 6 || deviceCurrentHour >= 19)

        lifecycleScope.launch {
            // Geocode in parallel with weather+AQI
            launch {
                try {
                    val geocoder = Geocoder(this@MainActivity, Locale.getDefault())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        geocoder.getFromLocation(lat, lon, 1) { addresses ->
                            uiLocationName = addresses.firstOrNull()?.locality
                                ?: addresses.firstOrNull()?.subAdminArea
                                ?: "My Location"
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        val addresses = withContext(Dispatchers.IO) { geocoder.getFromLocation(lat, lon, 1) }
                        uiLocationName = addresses?.firstOrNull()?.locality
                            ?: addresses?.firstOrNull()?.subAdminArea
                            ?: "My Location"
                    }
                } catch (_: Exception) { }
            }

            try {
                // ── Parallel fetch: weather + AQI at the same time ────────────
                val weatherDeferred = async(Dispatchers.IO) { weatherApiService.getWeather(lat, lon) }
                val aqiDeferred     = async(Dispatchers.IO) {
                    try { airQualityApiService.getAirQuality(lat, lon) } catch (_: Exception) { null }
                }

                val response = weatherDeferred.await()

                currentTempCelsius = response.currentWeather.temperature
                uiWeatherCode      = response.currentWeather.weatherCode
                uiSubtitleStatus   = getWeatherConditionLabel(uiWeatherCode)
                val dir = windDirectionLabel(response.currentWeather.winddirection)
                uiWindSpeed        = "${response.currentWeather.windSpeed} km/h $dir"

                hourlyForecastList     = response.hourly.temperatureList.take(240)
                hourlyWeatherCodesList = response.hourly.weathercodeList?.take(240) ?: emptyList()
                dailyWeatherCodesList  = response.daily.dailyWeatherCodes
                dailyMinTempsList      = response.daily.dailyMinList ?: emptyList()
                dailyMaxTempsList      = response.daily.dailyMaxList ?: emptyList()

                val h = deviceCurrentHour
                response.hourly.humidityList?.getOrNull(h)?.let  { uiHumidity           = "${it.toInt()}%" }
                response.hourly.feelsLikeList?.getOrNull(h)?.let { feelsLikeCelsius      = it }
                response.hourly.rainProbList?.getOrNull(h)?.let  { uiPrecipitationProb  = "${it.toInt()}%" }
                response.hourly.uvIndexList?.getOrNull(h)?.let   { uiUVIndex            = "${it.toInt()}" }

                val apiFormat     = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ENGLISH)
                val displayFormat = SimpleDateFormat("h:mm a", Locale.ENGLISH)
                response.daily.sunriseList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunriseTime = displayFormat.format(it) }
                }
                response.daily.sunsetList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunsetTime = displayFormat.format(it) }
                }

                lastFetchTimestamp = System.currentTimeMillis()
                uiLastUpdated      = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
                isOffline          = false

                // AQI result (may be null if failed)
                aqiDeferred.await()?.hourly?.aqiList?.getOrNull(h)?.let {
                    uiAirQualityText = transformAqiToText(it.toInt())
                }

            } catch (e: Exception) {
                uiSubtitleStatus = "Network error — pull to retry"
                isOffline = !isNetworkAvailable()
            } finally {
                isRefreshing = false
            }
        }
    }

    // ── Action handlers ───────────────────────────────────────────────────────
    private fun toggleTemperatureUnit() {
        isCelsius = !isCelsius
        getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("is_celsius", isCelsius).apply()
    }

    private fun shareWeather() {
        val unit = if (isCelsius) "°C" else "°F"
        val temp = toDisplayTempValue(currentTempCelsius, isCelsius)
        val feels = toDisplayTempValue(feelsLikeCelsius, isCelsius)
        val text = buildString {
            appendLine("🌤 Weather in $uiLocationName")
            appendLine("$temp$unit — $uiSubtitleStatus")
            appendLine("💨 Wind: $uiWindSpeed")
            appendLine("💧 Humidity: $uiHumidity  |  🌡 Feels like: $feels$unit")
            appendLine("🌧 Rain: $uiPrecipitationProb  |  ☀️ UV Index: $uiUVIndex")
            appendLine("🌿 Air Quality: $uiAirQualityText")
            appendLine("🌅 Sunrise: $uiSunriseTime  |  🌇 Sunset: $uiSunsetTime")
            if (uiLastUpdated.isNotEmpty()) appendLine("Updated: $uiLastUpdated")
        }
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text.trim())
                },
                "Share Weather"
            )
        )
    }

    // ── Utilities ─────────────────────────────────────────────────────────────
    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun windDirectionLabel(degrees: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[((degrees + 22.5) / 45).toInt() % 8]
    }
}

fun toDisplayTempValue(celsius: Double, isCelsius: Boolean): Int =
    if (isCelsius) celsius.toInt() else ((celsius * 9.0 / 5.0) + 32).toInt()

private fun transformAqiToText(aqi: Int) = when {
    aqi <= 20 -> "Excellent"
    aqi <= 40 -> "Good"
    aqi <= 60 -> "Moderate"
    aqi <= 80 -> "Poor"
    else      -> "Hazardous"
}

private fun getWeatherConditionLabel(code: Int) = when (code) {
    0           -> "Clear Sky"
    1, 2, 3     -> "Partly Cloudy"
    45, 48      -> "Foggy"
    51, 53, 55,
    61, 63, 65  -> "Rain Showers"
    71, 73, 75  -> "Snow"
    80, 81, 82  -> "Heavy Rain"
    95, 96, 99  -> "Thunderstorm"
    else        -> "Mild"
}
