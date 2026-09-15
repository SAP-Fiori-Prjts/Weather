package com.t.weatherapp

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Schedule next alarm FIRST — chain survives even if work below fails
        scheduleAlarm(context)
        // Restart foreground service if OEM killed it
        val serviceIntent = Intent(context, GpsTrackingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
        // Also fire WorkManager as a fallback log
        LocationLoggingWorker.runNow(context)
    }

    companion object {
        private const val REQUEST_CODE = 1001

        fun scheduleAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            // On Android 12+ check if exact alarms are permitted before calling setExact
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (!am.canScheduleExactAlarms()) {
                    // Exact alarm permission not granted — fall back to inexact (still fires, just less precise)
                    am.set(AlarmManager.RTC_WAKEUP, triggerAtMillis(context), pendingIntent(context))
                    return
                }
            }

            // setExactAndAllowWhileIdle: fires precisely on schedule even during Doze mode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis(context), pendingIntent(context))
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis(context), pendingIntent(context))
            }
        }

        fun cancelAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pendingIntent(context))
        }

        private fun triggerAtMillis(context: Context): Long {
            val isDebug = (context.applicationInfo.flags and
                    android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
            return if (isDebug) {
                System.currentTimeMillis() + 60_000L
            } else {
                val now = Calendar.getInstance()
                val min = now.get(Calendar.MINUTE)
                val sec = now.get(Calendar.SECOND)
                val toNextSec = ((15 - (min % 15)) * 60 - sec).toLong().coerceAtLeast(5)
                System.currentTimeMillis() + toNextSec * 1000L
            }
        }

        private fun pendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, AlarmReceiver::class.java)
            return PendingIntent.getBroadcast(
                context, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
