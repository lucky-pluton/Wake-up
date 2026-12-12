# RiseAI — Gemini Live Night-to-Morning Voice Companion (Android)

**RiseAI** is a native Android (Kotlin + Jetpack Compose) bedtime companion, wake-up alarm, and morning planner powered by the **Gemini Live API** (`BidiGenerateContent` real-time voice WebSocket).

## The Night-to-Morning Loop

1. **Night Check-In (Before Sleep)**
   - Tap **Start Night Talk & Set Alarm** on the home screen.
   - RiseAI talks with you naturally, asks what time to wake you up tomorrow morning, and arms your exact phone alarm (`set_morning_alarm`).
   - It asks what you plan to accomplish tomorrow and saves your commitments (`save_tomorrow_commitment`) before wishing you goodnight (`finish_night_checkin`).

2. **Background & Lock-Screen Wake-Up**
   - Uses `AlarmManager.setAlarmClock(...)` so alarms fire on time even when your screen is locked or Doze mode is active, and reschedules after reboot (`BootReceiver`).
   - Launches `WakeUpForegroundService` (`microphone|mediaPlayback`) and wakes the screen over the lock screen via `WakeUpActivity` + Full-Screen Intent.

3. **Anti-Ignorance Wake-Up + Yesterday's Memory**
   - Plays an escalating `USAGE_ALARM` ringtone + vibration and ducks briefly while Gemini calls out to wake you up.
   - If you stay quiet or ignore it, an escalation watchdog ramps up the alarm volume and nudges Gemini until you verbally confirm you are awake (`confirm_user_awake`).
   - Reminds you of what you told it the night before (*"Yesterday night you told me you wanted to..."*), then chats naturally with you to refine and save your **Today's Plan** checklist (`save_daily_plan_item`).
   - Includes an offline math-challenge fallback if there is no internet or API key when the alarm fires.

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
3. Tap **Start Night Talk & Set Alarm** before bed, or **Test** to try the morning wake-up right away.
