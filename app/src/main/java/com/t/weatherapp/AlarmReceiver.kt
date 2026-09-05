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
        // Fire the WorkManager job immediately (actual GPS+HTTP work)
        LocationLoggingWorker.runNow(context)
        // Schedule the next alarm
        scheduleAlarm(context)
    }

    companion object {
        private const val REQUEST_CODE = 1001

        fun scheduleAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = pendingIntent(context)

            val isDebug = (context.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

            val triggerAt = if (isDebug) {
                // Debug: fire every 1 minute
                System.currentTimeMillis() + 60_000L
            } else {
                // Release: next :00/:15/:30/:45 clock boundary
                val now = Calendar.getInstance()
                val min = now.get(Calendar.MINUTE)
                val sec = now.get(Calendar.SECOND)
                val millis = now.timeInMillis
                val toNext = ((15 - (min % 15)) * 60 - sec).toLong().coerceAtLeast(1)
                millis + toNext * 1000L
            }

            // setAndAllowWhileIdle fires during Doze maintenance windows (locked phone)
            // setExactAndAllowWhileIdle available on API 23+ — survives task clear + Doze
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }

        fun cancelAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pendingIntent(context))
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
