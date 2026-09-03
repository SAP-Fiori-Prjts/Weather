package com.t.weatherapp

/*
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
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

class LocationLoggingWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val googleScriptUrl = "https://script.google.com/macros/s/AKfycbwRg35ecxkZIu9auwejtXjBzLXwLV156ADlEF3XtyfIj5TyAVNtmAglPfwWdLbBHhL-/exec"

    private val client = OkHttpClient.Builder().followRedirects(true).followSslRedirects(true).build()

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        return try {
            val fusedLocationClient = LocationServices.getFusedLocationProviderClient(applicationContext)
            val locationTask = fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            var location = Tasks.await(locationTask)
            if (location == null) {
                location = Tasks.await(fusedLocationClient.lastLocation)
            }

            if (location != null) {
                val hardwareId = Settings.Secure.getString(applicationContext.contentResolver, Settings.Secure.ANDROID_ID) ?: "DEVICE"
                val permanentToken = hardwareId.take(8).uppercase()

                val physicalBrand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
                val physicalModel = Build.MODEL
                val finalDeviceIdentity = "$physicalBrand $physicalModel (UUID: $permanentToken)"

                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                val currentDateTime = sdf.format(Date())

                val jsonPayload = JSONObject().apply {
                    put("latitude", location.latitude)
                    put("longitude", location.longitude)
                    put("timestamp", currentDateTime)
                    put("device_id", finalDeviceIdentity)
                }

                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = jsonPayload.toString().toRequestBody(mediaType)
                val request = Request.Builder().url(googleScriptUrl).post(body).build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) Result.success() else Result.retry()
                }
            } else {
                Result.retry()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure()
        }
    }
}
*/
