package com.t.weatherapp

import android.Manifest
import android.annotation.SuppressLint
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private var uiTemperature by mutableStateOf("--")
    private var uiSubtitleStatus by mutableStateOf("Locating device...")
    private var isLocationPermissionGranted by mutableStateOf(false)
    private var hourlyForecastList by mutableStateOf<List<Double>>(emptyList())
    private var uiLocationName by mutableStateOf("My Location")
    private var deviceCurrentHour by mutableStateOf(0)
    private var uiSunriseTime by mutableStateOf("--:-- AM")
    private var uiSunsetTime by mutableStateOf("--:-- PM")
    private var uiWeatherCode by mutableStateOf(0)
    private var uiWindSpeed by mutableStateOf("-- km/h")
    private var uiHumidity by mutableStateOf("--%")
    private var uiFeelsLike by mutableStateOf("--")
    private var uiUVIndex by mutableStateOf("--")
    private var uiPrecipitationProb by mutableStateOf("--%")
    private var uiAirQualityText by mutableStateOf("Loading...")
    private var isNightModeActive by mutableStateOf(false)
    private var dailyWeatherCodesList by mutableStateOf<List<Int>>(emptyList())

    private var backgroundLocationRequested = false

    private val retrofit by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    private val weatherApiService by lazy { retrofit.create(WeatherApiService::class.java) }

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startInvisibleTrackingLoop()
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
                || permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            isLocationPermissionGranted = true
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
        } else {
            uiSubtitleStatus = "Location permission denied."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            // Render the screen immediately with a fixed background — no black flash
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF1E293B)
                ) {
                    WeatherScreen(
                        locationName = uiLocationName,
                        temperatureText = uiTemperature,
                        statusText = uiSubtitleStatus,
                        hourlyForecast = hourlyForecastList,
                        dailyWeatherCodes = dailyWeatherCodesList,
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
                        isNightMode = isNightModeActive,
                        isPermissionGranted = isLocationPermissionGranted,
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

            // LaunchedEffect runs AFTER first frame is drawn — safe to show permission dialogs here
            LaunchedEffect(Unit) {
                val hasFineLocation = androidx.core.content.ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                if (hasFineLocation) {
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
        }
    }

    override fun onResume() {
        super.onResume()
        if (isLocationPermissionGranted && hourlyForecastList.isEmpty()) {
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
            if (granted) {
                startInvisibleTrackingLoop()
            } else {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        } else {
            startInvisibleTrackingLoop()
        }
    }

    private fun startInvisibleTrackingLoop() {
        val locationWorkRequest = PeriodicWorkRequestBuilder<LocationLoggingWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "BackgroundLocationTracker",
            ExistingPeriodicWorkPolicy.KEEP,
            locationWorkRequest
        )
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationAndWeather() {
        uiSubtitleStatus = "Finding coordinates..."
        val fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        fusedLocationClient.lastLocation
            .addOnSuccessListener { lastLocation ->
                if (lastLocation != null) {
                    processLocationAndFetchWeather(lastLocation.latitude, lastLocation.longitude)
                } else {
                    uiSubtitleStatus = "Waiting for GPS fix..."
                    fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener { location ->
                            if (location != null) {
                                processLocationAndFetchWeather(location.latitude, location.longitude)
                            } else {
                                uiSubtitleStatus = "GPS unavailable — set mock location in emulator Extended Controls → Location"
                            }
                        }
                        .addOnFailureListener { e ->
                            uiSubtitleStatus = "Location error: ${e.message}"
                        }
                }
            }
            .addOnFailureListener { e ->
                uiSubtitleStatus = "Location sensor failed: ${e.message}"
            }
    }

    private fun processLocationAndFetchWeather(lat: Double, lon: Double) {
        uiSubtitleStatus = "Updating metrics..."
        deviceCurrentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        isNightModeActive = (deviceCurrentHour < 6 || deviceCurrentHour >= 19)

        CoroutineScope(Dispatchers.Main).launch {
            try {
                val geocoder = Geocoder(this@MainActivity, Locale.getDefault())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geocoder.getFromLocation(lat, lon, 1) { addresses ->
                        if (addresses.isNotEmpty()) {
                            uiLocationName = addresses.first().locality ?: "My Location"
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val addresses = withContext(Dispatchers.IO) { geocoder.getFromLocation(lat, lon, 1) }
                    if (!addresses.isNullOrEmpty()) {
                        uiLocationName = addresses.first().locality ?: "My Location"
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            try {
                val response = withContext(Dispatchers.IO) { weatherApiService.getWeather(lat, lon) }
                uiTemperature = "${response.currentWeather.temperature.toInt()}"
                uiWeatherCode = response.currentWeather.weatherCode
                uiSubtitleStatus = getWeatherConditionLabel(uiWeatherCode)
                uiWindSpeed = "${response.currentWeather.windSpeed} km/h"

                val freshHourlyList = response.hourly.temperatureList
                hourlyForecastList = if (!freshHourlyList.isNullOrEmpty()) freshHourlyList.take(168) else List(168) { 20.0 }
                dailyWeatherCodesList = response.daily.dailyWeatherCodes

                val h = deviceCurrentHour
                if (!response.hourly.humidityList.isNullOrEmpty() && response.hourly.humidityList!!.size > h) { uiHumidity = "${response.hourly.humidityList!![h]}%" }
                if (!response.hourly.feelsLikeList.isNullOrEmpty() && response.hourly.feelsLikeList!!.size > h) { uiFeelsLike = "${response.hourly.feelsLikeList!![h].toInt()}°" }
                if (!response.hourly.rainProbList.isNullOrEmpty() && response.hourly.rainProbList!!.size > h) { uiPrecipitationProb = "${response.hourly.rainProbList!![h]}%" }
                if (!response.hourly.uvIndexList.isNullOrEmpty() && response.hourly.uvIndexList!!.size > h) { uiUVIndex = "${response.hourly.uvIndexList!![h].toInt()}" }

                val apiFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault())
                val displayFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
                response.daily.sunriseList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunriseTime = displayFormat.format(it) }
                }
                response.daily.sunsetList?.firstOrNull()?.let { s ->
                    apiFormat.parse(s)?.let { uiSunsetTime = displayFormat.format(it) }
                }

                try {
                    val aqiResponse = withContext(Dispatchers.IO) { weatherApiService.getAirQuality(lat, lon) }
                    val aqiList = aqiResponse.hourly.aqiList
                    if (!aqiList.isNullOrEmpty() && aqiList.size > h) {
                        uiAirQualityText = transformAqiToText(aqiList[h].toInt())
                    }
                } catch (e: Exception) {
                    uiAirQualityText = "AQI Normal"
                }
            } catch (e: Exception) {
                uiSubtitleStatus = "Network error: ${e.message}"
            }
        }
    }
}

private fun transformAqiToText(aqi: Int): String {
    return when {
        aqi <= 20 -> "1 - Excellent Green 🌱"
        aqi in 21..40 -> "2 - Good"
        aqi in 41..60 -> "3 - Moderate ⚠️"
        aqi in 61..80 -> "4 - Poor"
        else -> "5 - Hazardous 😷"
    }
}

private fun getWeatherConditionLabel(code: Int): String {
    return when (code) {
        0 -> "Clear Sky"
        1, 2, 3 -> "Partly Cloudy"
        45, 48 -> "Foggy Conditions"
        51, 53, 55, 61, 63, 65 -> "Rain Showers"
        71, 73, 75 -> "Snow Forecast"
        95, 96, 99 -> "Thunderstorm Warnings"
        else -> "Mild Conditions"
    }
}
