package com.wakeup.gemini.service

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Plays an escalating alarm ringtone on USAGE_ALARM (bypasses silent/media mute)
 * and smoothly ducks/pauses while Gemini is speaking so voice recognition stays clear.
 */
class AlarmSoundController(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var currentVolume: Float = 0.45f
    private var isDucked: Boolean = false
    private var isPlaying: Boolean = false

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun startAlarm(initialVolume: Float = 0.45f) {
        if (isPlaying) return
        currentVolume = initialVolume.coerceIn(0.15f, 1.0f)
        isDucked = false

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        try {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, alarmUri)
                isLooping = true
                prepare()
                setVolume(currentVolume, currentVolume)
                start()
            }
            isPlaying = true
            startVibration()
        } catch (_: Exception) {
            isPlaying = false
        }
    }

    fun escalate(step: Float = 0.15f) {
        currentVolume = (currentVolume + step).coerceAtMost(1.0f)
        if (!isDucked) {
            mediaPlayer?.setVolume(currentVolume, currentVolume)
        }
        startVibration()
    }

    fun duckForVoice(duck: Boolean) {
        isDucked = duck
        val target = if (duck) 0.04f else currentVolume
        mediaPlayer?.setVolume(target, target)
    }

    fun stopAll() {
        isPlaying = false
        isDucked = false
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun startVibration() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val pattern = longArrayOf(0, 500, 400, 500, 800)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(pattern, 0)
        }
    }
}
