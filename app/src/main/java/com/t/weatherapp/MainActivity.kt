package com.t.weatherapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.google.android.gms.location.LocationServices
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var permissionGranted by mutableStateOf(false)
    private var locationName by mutableStateOf("Locating...")

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
                || permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("location_granted", true).apply()
            permissionGranted = true
            fetchLocationName()
        } else {
            locationName = "Permission denied"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            WeatherScreen(
                permissionGranted = permissionGranted,
                locationName = locationName,
                onRequestPermissions = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            )

            LaunchedEffect(Unit) {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                val savedGranted = prefs.getBoolean("location_granted", false)
                val systemGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                if (savedGranted && systemGranted) {
                    permissionGranted = true
                    fetchLocationName()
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

    @SuppressLint("MissingPermission")
    private fun fetchLocationName() {
        val fusedClient = LocationServices.getFusedLocationProviderClient(this)
        fusedClient.lastLocation.addOnSuccessListener { location ->
            if (location != null) {
                try {
                    val geocoder = Geocoder(this, Locale.getDefault())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        geocoder.getFromLocation(location.latitude, location.longitude, 1) { addresses ->
                            locationName = addresses.firstOrNull()?.locality
                                ?: addresses.firstOrNull()?.subAdminArea
                                ?: "Unknown Area"
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
                        locationName = addresses?.firstOrNull()?.locality
                            ?: addresses?.firstOrNull()?.subAdminArea
                            ?: "Unknown Area"
                    }
                } catch (e: Exception) {
                    locationName = "Area unavailable"
                }
            } else {
                locationName = "GPS not available"
            }
        }.addOnFailureListener {
            locationName = "Location error"
        }
    }
}
