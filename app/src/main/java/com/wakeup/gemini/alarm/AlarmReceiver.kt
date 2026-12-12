package com.wakeup.gemini.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.wakeup.gemini.WakeUpApp
import com.wakeup.gemini.service.WakeUpForegroundService

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmScheduler.ACTION_TRIGGER_ALARM) return

        val powerManager = context.getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "RiseAI:AlarmReceiverWakeLock"
        )
        wakeLock.acquire(30_000L)

        try {
            val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID) ?: ""
            val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: "Morning Wake-Up"
            val strictness = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_STRICTNESS) ?: "PERSISTENT"

            val app = context.applicationContext as WakeUpApp
            val alarm = app.repository.getAlarm(alarmId)
            if (alarm != null) {
                if (alarm.daysOfWeek.isEmpty()) {
                    // One-time alarm: disable after firing
                    app.repository.upsertAlarm(alarm.copy(enabled = false))
                } else {
                    // Repeating alarm: schedule the next occurrence
                    app.alarmScheduler.schedule(alarm)
                }
            }

            val serviceIntent = Intent(context, WakeUpForegroundService::class.java).apply {
                action = WakeUpForegroundService.ACTION_START_WAKEUP
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
                putExtra(AlarmScheduler.EXTRA_ALARM_STRICTNESS, strictness)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }
}
