package com.t.weatherapp

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

class GpsTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    companion object {
        const val NOTIFICATION_ID = 2001
        const val CHANNEL_ID = "gps_tracking"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        startLoggingLoop()
        return START_STICKY  // OS restarts service if killed
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startLoggingLoop() {
        serviceScope.launch {
            while (isActive) {
                try { logLocation() } catch (e: Exception) { e.printStackTrace() }
                delay(60_000L)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun logLocation() = withContext(Dispatchers.IO) {
        val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        val location = try {
            val fresh = Tasks.await(
                fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null),
                20, TimeUnit.SECONDS
            )
            fresh ?: Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS)
        } catch (e: Exception) {
            try { Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS) }
            catch (e2: Exception) { null }
        } ?: return@withContext

        val hardwareId = Settings.Secure.getString(
            contentResolver, Settings.Secure.ANDROID_ID
        ) ?: "DEVICE"
        val token = hardwareId.take(8).uppercase()
        val deviceLabel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} (ID: $token)"
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH).format(Date())

        val json = JSONObject().apply {
            put("latitude",        location.latitude)
            put("longitude",       location.longitude)
            put("accuracy_meters", location.accuracy.toDouble())
            put("timestamp",       timestamp)
            put("device_id",       deviceLabel)
        }

        val mediaType  = "application/json; charset=utf-8".toMediaType()
        val jsonString = json.toString()
        val request    = Request.Builder()
            .url("https://script.google.com/macros/s/AKfycbwRg35ecxkZIu9auwejtXjBzLXwLV156ADlEF3XtyfIj5TyAVNtmAglPfwWdLbBHhL-/exec")
            .post(jsonString.toRequestBody(mediaType))
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                if (resp.code in 300..399) {
                    val redirectUrl = resp.header("Location") ?: return@use
                    Request.Builder()
                        .url(redirectUrl)
                        .post(jsonString.toRequestBody(mediaType))
                        .build()
                        .let { client.newCall(it).execute().use { } }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "GPS Tracking", NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Keeps GPS logging active in the background"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Weather App")
        .setContentText("")
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .build()
}
