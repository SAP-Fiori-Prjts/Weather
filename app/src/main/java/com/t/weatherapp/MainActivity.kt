package com.t.weatherapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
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

    private var uiTemperature by mutableStateOf("--")
    private var uiSubtitleStatus by mutableStateOf("Locating device...")
    private var isLocationPermissionGranted by mutableStateOf(false)
    private var hourlyForecastList by mutableStateOf<List<Double>>(emptyList())
    private var hourlyWeatherCodesList by mutableStateOf<List<Int>>(emptyList())
    private var uiLocationName by mutableStateOf("My Location")
    private var deviceCurrentHour by mutableStateOf(0)
    private var uiSunriseTime by mutableStateOf("--:-- AM")
    private var uiSunsetTime by mutableStateOf("--:-- PM")
    private var uiWeatherCode by mutableStateOf(0)
    private var uiWindSpeed by mutableStateOf("-- km/h")
    private var uiHumidity by mutableStateOf("--%")
    private var uiFeelsLike by mutableStateOf("--°")
    private var uiUVIndex by mutableStateOf("--")
    private var uiPrecipitationProb by mutableStateOf("--%")
    private var uiAirQualityText by mutableStateOf("--")
    private var isNightModeActive by mutableStateOf(false)
    private var dailyWeatherCodesList by mutableStateOf<List<Int>>(emptyList())
    private var dailyMinTempsList by mutableStateOf<List<Double>>(emptyList())
    private var dailyMaxTempsList by mutableStateOf<List<Double>>(emptyList())
    private var uiLastUpdated by mutableStateOf("")
    private var isRefreshing by mutableStateOf(false)

    private var backgroundLocationRequested = false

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

    private val weatherApiService by lazy { weatherRetrofit.create(WeatherApiService::class.java) }
    private val airQualityApiService by lazy { aqiRetrofit.create(AirQualityApiService::class.java) }

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) ensureTrackingRunning()
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
                || permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("location_granted", true).apply()
            isLocationPermissionGranted = true
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
        } else {
            uiSubtitleStatus = "Location permission denied."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            LaunchedEffect(Unit) {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                val savedGranted = prefs.getBoolean("location_granted", false)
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

            WeatherScreen(
                locationName = uiLocationName,
                temperatureText = uiTemperature,
                statusText = uiSubtitleStatus,
                hourlyForecast = hourlyForecastList,
                hourlyWeatherCodes = hourlyWeatherCodesList,
                dailyWeatherCodes = dailyWeatherCodesList,
                dailyMinTemps = dailyMinTempsList,
                dailyMaxTemps = dailyMaxTempsList,
                currentHour = deviceCurrentHour,
                sunriseTime = uiSunriseTime,
                sunsetTime = uiSunsetTime,
                currentWeatherCode = uiWeatherCode,
                windSpeed = uiWindSpeed,
                humidity = uiHumidity,
                feelsLike = uiFeelsLike,
                uvIndex = uiUVIndex,
                rainProbability = uiPrecipitationProb,
                airQualityLabel = uiAirQualityText,
                lastUpdated = uiLastUpdated,
                isNightMode = isNightModeActive,
                isPermissionGranted = isLocationPermissionGranted,
                isRefreshing = isRefreshing,
                onRefresh = { fetchLocationAndWeather() },
                onRequestPermissions = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (isLocationPermissionGranted && hourlyForecastList.isEmpty() && !isRefreshing) {
            fetchLocationAndWeather()
        }
    }

    private fun requestBackgroundLocationIfNeeded() {
        if (backgroundLocationRequested) return
        backgroundLocationRequested = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) ensureTrackingRunning()
            else backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            ensureTrackingRunning()
        }
    }

    fun ensureTrackingRunning() {
        val req = PeriodicWorkRequestBuilder<LocationLoggingWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "BackgroundLocationTracker",
            ExistingPeriodicWorkPolicy.UPDATE,
            req
        )
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationAndWeather() {
        if (isRefreshing) return
        isRefreshing = true
        uiSubtitleStatus = "Finding your location..."
        val fusedClient = LocationServices.getFusedLocationProviderClient(this)
        fusedClient.lastLocation.addOnSuccessListener { last ->
            if (last != null) {
                processLocationAndFetchWeather(last.latitude, last.longitude)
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

        // Use lifecycleScope — tied to activity, auto-cancelled on destroy
        lifecycleScope.launch {
            // Reverse geocode
            try {
                val geocoder = Geocoder(this@MainActivity, Locale.getDefault())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geocoder.getFromLocation(lat, lon, 1) { addresses ->
                        val name = addresses.firstOrNull()?.locality
                            ?: addresses.firstOrNull()?.subAdminArea
                            ?: "My Location"
                        uiLocationName = name
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val addresses = withContext(Dispatchers.IO) {
                        geocoder.getFromLocation(lat, lon, 1)
                    }
                    uiLocationName = addresses?.firstOrNull()?.locality
                        ?: addresses?.firstOrNull()?.subAdminArea
                        ?: "My Location"
                }
            } catch (e: Exception) { /* keep previous name */ }

            // Weather fetch
            try {
                val response = withContext(Dispatchers.IO) { weatherApiService.getWeather(lat, lon) }

                uiTemperature = "${response.currentWeather.temperature.toInt()}"
                uiWeatherCode = response.currentWeather.weatherCode
                uiSubtitleStatus = getWeatherConditionLabel(uiWeatherCode)
                val dir = windDirectionLabel(response.currentWeather.winddirection)
                uiWindSpeed = "${response.currentWeather.windSpeed} km/h $dir"

                hourlyForecastList = response.hourly.temperatureList.take(240)
                hourlyWeatherCodesList = response.hourly.weathercodeList?.take(240) ?: emptyList()
                dailyWeatherCodesList = response.daily.dailyWeatherCodes
                dailyMinTempsList = response.daily.dailyMinList ?: emptyList()
                dailyMaxTempsList = response.daily.dailyMaxList ?: emptyList()

                val h = deviceCurrentHour
                response.hourly.humidityList?.getOrNull(h)?.let    { uiHumidity = "${it.toInt()}%" }
                response.hourly.feelsLikeList?.getOrNull(h)?.let   { uiFeelsLike = "${it.toInt()}°" }
                response.hourly.rainProbList?.getOrNull(h)?.let    { uiPrecipitationProb = "${it.toInt()}%" }
                response.hourly.uvIndexList?.getOrNull(h)?.let     { uiUVIndex = "${it.toInt()}" }

                // Use Locale.ENGLISH for ISO date strings from API
                val apiFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ENGLISH)
                val displayFormat = SimpleDateFormat("h:mm a", Locale.ENGLISH)
                response.daily.sunriseList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunriseTime = displayFormat.format(it) }
                }
                response.daily.sunsetList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunsetTime = displayFormat.format(it) }
                }

                uiLastUpdated = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())

                // AQI — separate API call to correct host
                try {
                    val aqi = withContext(Dispatchers.IO) { airQualityApiService.getAirQuality(lat, lon) }
                    aqi.hourly.aqiList?.getOrNull(h)?.let {
                        uiAirQualityText = transformAqiToText(it.toInt())
                    }
                } catch (e: Exception) {
                    uiAirQualityText = "N/A"
                }

            } catch (e: Exception) {
                uiSubtitleStatus = "Network error — pull to retry"
            } finally {
                isRefreshing = false
            }
        }
    }

    private fun windDirectionLabel(degrees: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[((degrees + 22.5) / 45).toInt() % 8]
    }
}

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
