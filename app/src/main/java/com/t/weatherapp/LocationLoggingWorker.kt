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
        const val CHANNEL_ID    = "location_logging"
        const val NOTIFICATION_ID = 1001
        // Unique name used for ALL one-shot enqueues — guarantees only one job queued at a time
        const val WORK_NAME     = "LocationLogOnce"

        /** Enqueue one log now (deduplicated), then schedule the next clock-boundary run. */
        fun scheduleNext(context: Context) {
            val wm  = WorkManager.getInstance(context)
            val now = Calendar.getInstance()
            val min = now.get(Calendar.MINUTE)
            val sec = now.get(Calendar.SECOND)
            // ⚠️ TESTING MODE: fires every 1 minute — change back to 15-min boundary for release:
            // val toNext = ((15 - (min % 15)) * 60 - sec).toLong().coerceAtLeast(1)
            val toNext = 60L

            val req = OneTimeWorkRequestBuilder<LocationLoggingWorker>()
                .setInitialDelay(toNext, TimeUnit.SECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // REPLACE: if a pending next-run exists, replace it with the fresh timing
            wm.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }

        /** Run one log immediately (deduplicated), then chain the next boundary run. */
        fun runNow(context: Context) {
            val wm  = WorkManager.getInstance(context)
            val req = OneTimeWorkRequestBuilder<LocationLoggingWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // KEEP: don't interrupt a job already in flight
            wm.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, req)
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

    override suspend fun getForegroundInfo(): ForegroundInfo {
        createNotificationChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Weather App")
            .setContentText("Logging location…")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        // Run as expedited foreground so the OS doesn't kill us when screen is off
        setForeground(getForegroundInfo())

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

            // Schedule the next clock-boundary run regardless of success/retry
            scheduleNext(applicationContext)
            postResult

        } catch (e: Exception) {
            e.printStackTrace()
            scheduleNext(applicationContext)   // keep chain alive even on exception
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
                CHANNEL_ID,
                "Location Logging",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Silent background location logging" }
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
