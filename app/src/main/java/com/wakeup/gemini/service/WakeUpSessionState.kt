package com.wakeup.gemini.service

import com.wakeup.gemini.data.Speaker
import com.wakeup.gemini.data.TranscriptMessage
import com.wakeup.gemini.data.WakePhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.util.UUID

object WakeUpSessionState {
    private val _phase = MutableStateFlow(WakePhase.IDLE)
    val phase: StateFlow<WakePhase> = _phase.asStateFlow()

    private val _alarmLabel = MutableStateFlow("Morning Wake-Up")
    val alarmLabel: StateFlow<String> = _alarmLabel.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _speakerLevel = MutableStateFlow(0f)
    val speakerLevel: StateFlow<Float> = _speakerLevel.asStateFlow()

    private val _escalationCount = MutableStateFlow(0)
    val escalationCount: StateFlow<Int> = _escalationCount.asStateFlow()

    private val _scheduledNightAlarmText = MutableStateFlow<String?>(null)
    val scheduledNightAlarmText: StateFlow<String?> = _scheduledNightAlarmText.asStateFlow()

    private val _nightTargetDateIso = MutableStateFlow(LocalDate.now().plusDays(1).toString())
    val nightTargetDateIso: StateFlow<String> = _nightTargetDateIso.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _transcripts = MutableStateFlow<List<TranscriptMessage>>(emptyList())
    val transcripts: StateFlow<List<TranscriptMessage>> = _transcripts.asStateFlow()

    fun resetForNewSession(
        label: String,
        initialPhase: WakePhase,
        defaultNightTargetDate: String = LocalDate.now().plusDays(1).toString()
    ) {
        _alarmLabel.value = label
        _phase.value = initialPhase
        _isConnected.value = false
        _isMuted.value = false
        _micLevel.value = 0f
        _speakerLevel.value = 0f
        _escalationCount.value = 0
        _scheduledNightAlarmText.value = null
        _nightTargetDateIso.value = defaultNightTargetDate
        _errorMessage.value = null
        _transcripts.value = emptyList()
    }

    fun setPhase(phase: WakePhase) {
        _phase.value = phase
    }

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
    }

    fun updateMicLevel(level: Float) {
        _micLevel.value = level
    }

    fun updateSpeakerLevel(level: Float) {
        _speakerLevel.value = level
    }

    fun setEscalationCount(count: Int) {
        _escalationCount.value = count
    }

    fun setNightAlarmInfo(displayText: String, targetDateIso: String) {
        _scheduledNightAlarmText.value = displayText
        _nightTargetDateIso.value = targetDateIso
    }

    fun setError(message: String?) {
        _errorMessage.value = message
    }

    fun appendTranscript(speaker: Speaker, chunk: String) {
        if (chunk.isBlank()) return
        _transcripts.update { existing ->
            val current = existing.toMutableList()
            val last = current.lastOrNull()
            // Merge streaming incremental transcription chunks from the same speaker
            if (last != null && last.speaker == speaker && speaker != Speaker.SYSTEM) {
                val separator = if (last.text.endsWith(" ") || chunk.startsWith(" ")) "" else " "
                current[current.lastIndex] = last.copy(
                    text = (last.text + separator + chunk).trim(),
                    timestampMs = System.currentTimeMillis()
                )
            } else {
                current.add(
                    TranscriptMessage(
                        id = UUID.randomUUID().toString(),
                        speaker = speaker,
                        text = chunk.trim()
                    )
                )
            }
            current
        }
    }
}
