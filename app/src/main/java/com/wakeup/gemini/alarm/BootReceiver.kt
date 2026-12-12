package com.wakeup.gemini.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wakeup.gemini.WakeUpApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val app = context.applicationContext as WakeUpApp
                app.alarmScheduler.rescheduleAllEnabled()
            }
        }
    }
}
