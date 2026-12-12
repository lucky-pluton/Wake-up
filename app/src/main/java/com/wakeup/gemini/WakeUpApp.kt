package com.wakeup.gemini

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.wakeup.gemini.alarm.AlarmScheduler
import com.wakeup.gemini.data.AppRepository

class WakeUpApp : Application() {

    lateinit var repository: AppRepository
        private set

    lateinit var alarmScheduler: AlarmScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        alarmScheduler = AlarmScheduler(this, repository)
        createNotificationChannels()
        alarmScheduler.rescheduleAllEnabled()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val alarmChannel = NotificationChannel(
                CHANNEL_ALARM_WAKEUP,
                "Morning Wake-Up Alarm",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen morning alarm and live Gemini voice companion"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
                enableVibration(true)
                // Alarm sound is managed directly by WakeUpForegroundService via USAGE_ALARM
                setSound(null, null)
            }
            manager.createNotificationChannel(alarmChannel)
        }
    }

    companion object {
        const val CHANNEL_ALARM_WAKEUP = "riseai_alarm_wakeup_channel"
    }
}
