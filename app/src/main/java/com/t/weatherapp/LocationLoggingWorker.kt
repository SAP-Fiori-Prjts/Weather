package com.t.weatherapp

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

class LocationLoggingWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        const val WORK_NAME = "LocationLogOnce"

        /** Schedule next run at the next :00/:15/:30/:45 clock boundary. */
        fun scheduleNext(context: Context) {
            val now = Calendar.getInstance()
            val min = now.get(Calendar.MINUTE)
            val sec = now.get(Calendar.SECOND)
            // ⚠️ TESTING MODE: fires every 1 minute — change back to 15-min boundary for release:
            // val toNext = ((15 - (min % 15)) * 60 - sec).toLong().coerceAtLeast(1)
            val toNext = 60L

            val req = OneTimeWorkRequestBuilder<LocationLoggingWorker>()
                .setInitialDelay(toNext, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }

        /** Run one log immediately (no duplicate if already queued/running). */
        fun runNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<LocationLoggingWorker>().build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, req)
        }
    }

    // followRedirects=false: Google Apps Script returns 302; OkHttp would silently convert
    // the POST to GET (dropping the body). We handle the redirect manually, re-POSTing.
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        // Promote to foreground service so the OS doesn't kill us when screen is off.
        // Wrapped in try-catch — on emulator or if permission is missing this can throw,
        // but we still want the location log attempt to proceed.
        try {
            createNotificationChannel()
            val notification = NotificationCompat.Builder(applicationContext, "location_logging")
                .setContentTitle("Weather App")
                .setContentText("Logging location…")
                .setSmallIcon(android.R.drawable.ic_dialog_map)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .build()
            val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                ForegroundInfo(1001, notification)
            }
            setForeground(foregroundInfo)
        } catch (_: Exception) {
            // setForeground can throw on emulator or restricted environments — safe to ignore
        }

        return try {
            val location = getBestLocation() ?: return Result.retry()

            val hardwareId = Settings.Secure.getString(
                applicationContext.contentResolver, Settings.Secure.ANDROID_ID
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

            val postResult = client.newCall(request).execute().use { resp ->
                when {
                    resp.isSuccessful -> Result.success()
                    resp.code in 300..399 -> {
                        val redirectUrl = resp.header("Location") ?: return Result.retry()
                        val r2 = Request.Builder()
                            .url(redirectUrl)
                            .post(jsonString.toRequestBody(mediaType))
                            .build()
                        client.newCall(r2).execute().use { r ->
                            if (r.isSuccessful) Result.success() else Result.retry()
                        }
                    }
                    else -> Result.retry()
                }
            }

            scheduleNext(applicationContext)
            postResult

        } catch (e: Exception) {
            e.printStackTrace()
            scheduleNext(applicationContext)
            Result.retry()
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLocation(): android.location.Location? {
        val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        return try {
            // HIGH_ACCURACY = GPS chip (5-15 m). BALANCED would give ~100 m (cell towers).
            val fresh = Tasks.await(
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null),
                20, TimeUnit.SECONDS
            )
            if (fresh != null) return fresh
            Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS)
        } catch (e: Exception) {
            try {
                Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS)
            } catch (e2: Exception) {
                null
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "location_logging",
                "Location Logging",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Silent background location logging" }
            (applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }
}
