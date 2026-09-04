package com.t.weatherapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            // Log one entry immediately after boot, then self-schedule every :00/:15/:30/:45
            LocationLoggingWorker.runNow(context)
        }
    }
}
