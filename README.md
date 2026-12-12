# RiseAI — Gemini Live Voice Wake-Up & Morning Companion (Android)

**RiseAI** is a native Android (Kotlin + Jetpack Compose) alarm and morning companion powered by the **Gemini Live API** (`BidiGenerateContent` real-time voice WebSocket).

## What It Does

1. **Wakes You Up Reliably in the Background**
   - Uses `AlarmManager.setAlarmClock(...)` so alarms fire on time even when your screen is locked or Doze mode is active.
   - Launches `WakeUpForegroundService` (`microphone|mediaPlayback`) and wakes the screen over the lock screen via `WakeUpActivity` + Full-Screen Intent.
   - Reschedules enabled alarms automatically after phone reboot (`BootReceiver`).

2. **Refuses to Be Ignored (Anti-Ignorance Wake-Up)**
   - Plays an escalating `USAGE_ALARM` ringtone + vibration.
   - Connects live to Gemini (`gemini-4-live` or `gemini-3.1-flash-live-preview`), briefly ducks the chime, and speaks to you directly.
   - Listens continuously at 16 kHz PCM with hardware Acoustic Echo Cancellation (`VOICE_COMMUNICATION`).
   - If you stay quiet or ignore it, an escalation watchdog ramps up the alarm volume and nudges Gemini to call out more energetically until you verbally confirm (e.g. *"Yeah, I have woken up"* -> triggers `confirm_user_awake`).
   - Includes an offline math-challenge fallback if there is no internet or API key when the alarm fires.

3. **Natural Day-Planning Voice Conversation**
   - Once you confirm you are awake, the alarm stops and RiseAI smoothly transitions into a friendly morning companion:
     - Asks how you slept and *"How do you plan your day?"*
     - Listens naturally (supports real-time interruption / barge-in) and responds contextually to what you say.
     - Automatically captures tasks you mention via `save_daily_plan_item` into your **Today's Plan** checklist.

## How to Build & Install on Your Phone

> Note: This PC currently has Node.js installed, while Android Studio / JDK / Android SDK are not yet installed on `PATH`. To build the APK and install it on your Android phone:

1. Install **Android Studio** (includes JDK + Android SDK + Gradle): https://developer.android.com/studio
2. Open Android Studio -> **Open** -> select `c:\Users\Dell\Desktop\wake up!`.
3. Wait for Gradle Sync to download dependencies (`compileSdk 35`, `minSdk 26`).
4. Connect your Android phone via USB (with **USB Debugging** enabled in Developer Options) and click **Run** (▶), or choose **Build -> Build Bundle(s) / APK(s) -> Build APK(s)** to copy the APK to your phone.

## First-Time App Setup on Your Phone

1. Open **Settings** tab -> paste your Gemini API key from [Google AI Studio](https://aistudio.google.com/) -> tap **Save & Verify Key**.
2. On the **Alarms** tab, resolve any items in the **Required for reliable lock-screen wake-up** card:
   - Microphone permission
   - Notifications permission
   - Exact Alarms permission
   - Full-Screen Intent permission (lets the wake-up screen appear over your lock screen)
   - Unrestricted Battery (prevents OEM background killing overnight)
3. Tap **Test** to immediately try the full voice wake-up and day-planning conversation, or set a morning alarm with `+`.
