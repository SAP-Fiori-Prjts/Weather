package com.t.weatherapp

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class LocationLoggingWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val googleScriptUrl =
        "https://script.google.com/macros/s/AKfycbwRg35ecxkZIu9auwejtXjBzLXwLV156ADlEF3XtyfIj5TyAVNtmAglPfwWdLbBHhL-/exec"

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        return try {
            val location = getBestLocation() ?: return Result.retry()

            val hardwareId = Settings.Secure.getString(
                applicationContext.contentResolver, Settings.Secure.ANDROID_ID
            ) ?: "DEVICE"
            val token = hardwareId.take(8).uppercase()
            val deviceLabel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} (ID: $token)"
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

            val json = JSONObject().apply {
                put("latitude", location.latitude)
                put("longitude", location.longitude)
                put("accuracy_meters", location.accuracy)
                put("timestamp", timestamp)
                put("device_id", deviceLabel)
            }

            val body = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder().url(googleScriptUrl).post(body).build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) Result.success() else Result.retry()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.retry()
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLocation(): android.location.Location? {
        val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)

        // Try a fresh current location first (works when app is in background with background perm)
        return try {
            val locationRequest = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000L)
                .setMaxUpdates(1)
                .build()
            val task = fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            val fresh = Tasks.await(task, 20, TimeUnit.SECONDS)
            if (fresh != null) return fresh

            // Fall back to last known location
            val last = Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS)
            last
        } catch (e: Exception) {
            try {
                Tasks.await(fusedClient.lastLocation, 10, TimeUnit.SECONDS)
            } catch (e2: Exception) {
                null
            }
        }
    }
}
