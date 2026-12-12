# RiseAI — Gemini Live Voice Alarm, Planner & Phone Agent (Android)

**RiseAI** is a native Android (Kotlin + Jetpack Compose) bedtime companion, anti-ignorance wake-up alarm, morning day planner, and hands-free phone controller powered by the **Gemini Live API** (`BidiGenerateContent` real-time voice WebSocket).

## Core Capabilities

1. **Night Check-In (Before Sleep)**
   - Tap **Start Night Talk & Set Alarm** on the home screen.
   - RiseAI talks with you naturally, asks what time to wake you up tomorrow morning, and arms your exact phone alarm (`set_morning_alarm`).
   - Saves your commitments for tomorrow (`save_tomorrow_commitment`) before wishing you goodnight (`finish_night_checkin`).

2. **Anti-Ignorance Lock-Screen Wake-Up + Yesterday's Memory**
   - Uses `AlarmManager.setAlarmClock(...)` and `WakeUpForegroundService` (`microphone|mediaPlayback`) + `WakeUpActivity` over the lock screen.
   - Plays an escalating `USAGE_ALARM` ringtone and nudges you until you verbally confirm you are awake (`confirm_user_awake`).
   - Reminds you of what you promised the night before (*"Yesterday night you told me you wanted to..."*), then talks with you to refine your **Today's Plan** checklist (`save_daily_plan_item`).

3. **Hands-Free Phone Control (App Launcher + Accessibility Agent)**
   - Tap **Start Voice Phone Control** (or give commands right after waking up in the morning).
   - Opens any installed app (`open_app`), searches the web (`open_url_or_search`), opens the dialer (`dial_number`), toggles flashlight (`set_flashlight`), adjusts volume (`set_media_volume`), or starts timers (`start_timer`).
   - Uses `PhoneControlAccessibilityService` to read visible UI elements (`read_current_screen`), tap (`tap_ui_element` / `tap_coordinates`), type (`type_text`), scroll (`scroll_screen`), and press `Back` / `Home` / `Recents` (`system_navigation`) while showing a draggable **Floating Pill Overlay** (`FloatingAssistantOverlay`) over other apps.

## Vivo & Android 13+ Accessibility Setup

Because **RiseAI** uses an Accessibility Service for cross-app control on a sideloaded APK:
1. Open phone **Settings -> Apps -> See all apps -> RiseAI**.
2. Tap the **⋮** menu (top-right) -> **Allow restricted settings** (enter your lock PIN).
3. Go to **Settings -> Accessibility -> Installed apps -> RiseAI Phone Control** -> turn **ON**.
4. Also enable **Display over other apps** for the floating Mute/Stop pill.

## Build & Install

1. Open `c:\Users\Dell\Desktop\wake up!` in **Android Studio**.
2. Wait for Gradle Sync (`compileSdk 35`, `minSdk 26`).
3. Connect your Android phone with **USB Debugging** enabled and click **Run (▶)**, or **Build -> Build APK(s)**.
4. Open the **Settings** tab in **RiseAI**, paste your Google AI Studio Gemini API key, and tap **Save & Verify Key**.
