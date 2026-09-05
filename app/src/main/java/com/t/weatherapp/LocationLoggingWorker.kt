package com.t.weatherapp

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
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
            val isDebug = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val toNext: Long = if (isDebug) {
                // Debug builds: fire every 1 minute for fast testing
                60L
            } else {
                // Release builds: align to :00/:15/:30/:45 clock boundaries
                val now = Calendar.getInstance()
                val min = now.get(Calendar.MINUTE)
                val sec = now.get(Calendar.SECOND)
                ((15 - (min % 15)) * 60 - sec).toLong().coerceAtLeast(1)
            }

            val req = OneTimeWorkRequestBuilder<LocationLoggingWorker>()
                .setInitialDelay(toNext, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }

        /** Run one log immediately (no-op if already queued/running). */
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
        // Schedule next run immediately — chain survives even if this run fails, returns early, or crashes
        scheduleNext(applicationContext)

        return try {
            val location = getBestLocation() ?: return Result.success()  // no GPS — skip this slot, next run already scheduled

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

            client.newCall(request).execute().use { resp ->
                when {
                    resp.isSuccessful -> Result.success()
                    resp.code in 300..399 -> {
                        val redirectUrl = resp.header("Location") ?: return Result.success()
                        val r2 = Request.Builder()
                            .url(redirectUrl)
                            .post(jsonString.toRequestBody(mediaType))
                            .build()
                        client.newCall(r2).execute().use { r ->
                            if (r.isSuccessful) Result.success() else Result.success()
                        }
                    }
                    else -> Result.success()
                }
            }

        } catch (e: Exception) {
            e.printStackTrace()
            Result.success()  // next run already scheduled at top — don't trigger WorkManager retry backoff
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLocation(): android.location.Location? {
        val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        return try {
            // BALANCED works in background/Doze (cell+WiFi ~100m). HIGH_ACCURACY needs GPS chip active.
            val fresh = Tasks.await(
                fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null),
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
}
