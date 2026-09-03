package com.t.weatherapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
        if (granted) {
            startInvisibleTrackingLoop()
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseLocationGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        if (fineLocationGranted || coarseLocationGranted) {
            isLocationPermissionGranted = true
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
        } else {
            uiSubtitleStatus = "Permission denied."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val powerManager = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }

        val hasFineLocation = androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (hasFineLocation) {
            isLocationPermissionGranted = true
            fetchLocationAndWeather()
            requestBackgroundLocationIfNeeded()
        } else {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    WeatherScreen(
                        locationName = uiLocationName, temperatureText = uiTemperature, statusText = uiSubtitleStatus,
                        hourlyForecast = hourlyForecastList, dailyWeatherCodes = dailyWeatherCodesList, currentHour = deviceCurrentHour,
                        sunriseTime = uiSunriseTime, sunsetTime = uiSunsetTime, currentWeatherCode = uiWeatherCode,
                        windSpeed = uiWindSpeed, humidity = uiHumidity, feelsLike = uiFeelsLike, uvIndex = uiUVIndex,
                        rainProbability = uiPrecipitationProb, airQualityLabel = uiAirQualityText, isNightMode = isNightModeActive,
                        isPermissionGranted = isLocationPermissionGranted, onRequestPermissions = {
                            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isLocationPermissionGranted) {
            requestBackgroundLocationIfNeeded()
        }
    }

    private fun requestBackgroundLocationIfNeeded() {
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
        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).addOnSuccessListener { location ->
            if (location != null) {
                val lat = location.latitude
                val lon = location.longitude
                uiSubtitleStatus = "Updating metrics..."
                deviceCurrentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                isNightModeActive = (deviceCurrentHour < 6 || deviceCurrentHour >= 19)

                CoroutineScope(Dispatchers.Main).launch {
                    try {
                        val geocoder = Geocoder(this@MainActivity, Locale.getDefault())
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            geocoder.getFromLocation(lat, lon, 1) { addresses ->
                                if (addresses.isNotEmpty()) { uiLocationName = addresses.first().locality ?: "My Location" }
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            val addresses = withContext(Dispatchers.IO) { geocoder.getFromLocation(lat, lon, 1) }
                            if (!addresses.isNullOrEmpty()) { uiLocationName = addresses.first().locality ?: "My Location" }
                        }
                    } catch (e: Exception) { e.printStackTrace() }

                    try {
                        val response = withContext(Dispatchers.IO) { weatherApiService.getWeather(lat, lon) }
                        uiTemperature = "${response.currentWeather.temperature.toInt()}"
                        uiWeatherCode = response.currentWeather.weatherCode
                        uiSubtitleStatus = getWeatherConditionLabel(uiWeatherCode)
                        uiWindSpeed = "${response.currentWeather.windSpeed} km/h"

                        val freshHourlyList = response.hourly.temperatureList
                        if (!freshHourlyList.isNullOrEmpty()) {
                            hourlyForecastList = freshHourlyList.take(168)
                        } else {
                            hourlyForecastList = List(168) { 20.0 }
                        }
                        hourlyForecastList = response.hourly.temperatureList.take(168)
                        dailyWeatherCodesList = response.daily.dailyWeatherCodes

                        if (!response.hourly.humidityList.isNullOrEmpty() && response.hourly.humidityList!!.size > deviceCurrentHour) { uiHumidity = "${response.hourly.humidityList!![deviceCurrentHour]}%" }
                        if (!response.hourly.feelsLikeList.isNullOrEmpty() && response.hourly.feelsLikeList!!.size > deviceCurrentHour) { uiFeelsLike = "${response.hourly.feelsLikeList!![deviceCurrentHour].toInt()}°" }
                        if (!response.hourly.rainProbList.isNullOrEmpty() && response.hourly.rainProbList!!.size > deviceCurrentHour) { uiPrecipitationProb = "${response.hourly.rainProbList!![deviceCurrentHour]}%" }
                        if (!response.hourly.uvIndexList.isNullOrEmpty() && response.hourly.uvIndexList!!.size > deviceCurrentHour) { uiUVIndex = "${response.hourly.uvIndexList!![deviceCurrentHour].toInt()}" }

                        val apiResponseFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault())
                        val targetDisplayFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
                        if (!response.daily.sunriseList.isNullOrEmpty()) {
                            val parsedDate = apiResponseFormat.parse(response.daily.sunriseList!!.first())
                            if (parsedDate != null) uiSunriseTime = targetDisplayFormat.format(parsedDate)
                        }
                        if (!response.daily.sunsetList.isNullOrEmpty()) {
                            val parsedDate = apiResponseFormat.parse(response.daily.sunsetList!!.first())
                            if (parsedDate != null) uiSunsetTime = targetDisplayFormat.format(parsedDate)
                        }

                        try {
                            val aqiResponse = withContext(Dispatchers.IO) { weatherApiService.getAirQuality(lat, lon) }
                            val aqiListLocal = aqiResponse.hourly.aqiList
                            if (!aqiListLocal.isNullOrEmpty() && aqiListLocal.size > deviceCurrentHour) {
                                val aqiValue = aqiListLocal[deviceCurrentHour].toInt()
                                uiAirQualityText = transformAqiToText(aqiValue)
                            }
                        } catch (e: Exception) {
                            uiAirQualityText = "AQI Normal"
                        }
                        // Trigger Google Sheets Background Log
//                        val instantRequest = androidx.work.OneTimeWorkRequestBuilder<LocationLoggingWorker>().build()
//                        androidx.work.WorkManager.getInstance(this@MainActivity).enqueue(instantRequest)

                    } catch (e: Exception) {
                        uiSubtitleStatus = "Sync Error: ${e.message}"
                    }
                }
            } else {
                uiSubtitleStatus = "GPS Cache empty. Set location in settings."
            }
        }.addOnFailureListener {
            uiSubtitleStatus = "Sensor Failure"
        }

        // Standard Background Routine Registry
//        val locationWorkRequest = androidx.work.PeriodicWorkRequestBuilder<LocationLoggingWorker>(
//            15, java.util.concurrent.TimeUnit.MINUTES
//        ).build()
//        androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork(
//            "BackgroundLocationTracker",
//            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
//            locationWorkRequest
//        )


//        // --- ACTIVATE 5-MINUTE BACKEND ENGINE---
//        val sServiceIntent = Intent(this, WeatherTrackingService::class.java)
//        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
//            startForegroundService(sServiceIntent)
//        } else {
//            startService(sServiceIntent)
//        }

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

// Dynamic label helper matching incoming data values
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
