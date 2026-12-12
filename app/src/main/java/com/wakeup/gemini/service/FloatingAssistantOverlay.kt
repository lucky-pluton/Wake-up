package com.wakeup.gemini.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact draggable floating pill shown over other apps while your companion is actively
 * talking with you and executing phone commands.
 */
class FloatingAssistantOverlay(
    private val context: Context,
    private val onToggleMute: () -> Unit,
    private val onStopSession: () -> Unit
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var rootView: LinearLayout? = null
    private var statusTextView: TextView? = null
    private var muteButtonView: TextView? = null
    private var activeCompanionName: String = "Aria"

    @SuppressLint("ClickableViewAccessibility")
    fun show(companionName: String = "Aria") {
        activeCompanionName = companionName.ifBlank { "Aria" }
        if (rootView != null) {
            statusTextView?.post { statusTextView?.text = "$activeCompanionName • Live" }
            return
        }
        if (!Settings.canDrawOverlays(context)) return

        val density = context.resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (8 * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE141C33"))
                cornerRadius = 999f
                setStroke((1.5f * density).toInt(), Color.parseColor("#FF2EC4B6"))
            }
        }

        val statusLabel = TextView(context).apply {
            text = "$activeCompanionName • Live"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(0, 0, (10 * density).toInt(), 0)
        }
        statusTextView = statusLabel

        val muteBtn = TextView(context).apply {
            text = "Mute"
            setTextColor(Color.parseColor("#FF0B1020"))
            textSize = 12f
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF2EC4B6"))
                cornerRadius = 999f
            }
            setOnClickListener { onToggleMute() }
        }
        muteButtonView = muteBtn

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams((8 * density).toInt(), 1)
        }

        val stopBtn = TextView(context).apply {
            text = "Stop"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FFFF6B6B"))
                cornerRadius = 999f
            }
            setOnClickListener { onStopSession() }
        }

        container.addView(statusLabel)
        container.addView(muteBtn)
        container.addView(spacer)
        container.addView(stopBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * density).toInt()
            y = (72 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f

        statusLabel.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX - (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    try {
                        windowManager.updateViewLayout(container, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(container, params)
            rootView = container
        } catch (_: Exception) {
            rootView = null
        }
    }

    fun updateMuted(muted: Boolean) {
        muteButtonView?.post {
            muteButtonView?.text = if (muted) "Unmute" else "Mute"
            muteButtonView?.background = GradientDrawable().apply {
                setColor(Color.parseColor(if (muted) "#FFFF9F43" else "#FF2EC4B6"))
                cornerRadius = 999f
            }
            statusTextView?.text = if (muted) "$activeCompanionName • Muted" else "$activeCompanionName • Live"
        }
    }

    fun hide() {
        val view = rootView ?: return
        rootView = null
        statusTextView = null
        muteButtonView = null
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
    }
}
