package com.wakeup.gemini.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

class PhoneActionExecutor(private val context: Context) {

    data class InstalledApp(val label: String, val packageName: String)

    fun listInstalledApps(filter: String? = null): List<InstalledApp> {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
        val apps = resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim() ?: pkg
            InstalledApp(label = label, packageName = pkg)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }

        if (filter.isNullOrBlank()) return apps
        val q = filter.trim().lowercase()
        return apps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    fun openAppByName(query: String): JsonObject {
        val clean = query.trim().lowercase()
        if (clean.isBlank()) {
            return buildJsonObject { put("error", "App name is empty") }
        }

        // Special quick aliases for common system destinations
        if (clean == "settings" || clean == "phone settings") {
            val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return buildJsonObject {
                put("status", "opened")
                put("app_name", "Settings")
            }
        }

        val apps = listInstalledApps()
        val exact = apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }
        val startsWith = exact ?: apps.firstOrNull { it.label.lowercase().startsWith(clean) }
        val contains = startsWith ?: apps.firstOrNull {
            it.label.lowercase().contains(clean) ||
                clean.split(" ").all { token -> token.length >= 2 && it.label.lowercase().contains(token) }
        }
        val pkgMatch = contains ?: apps.firstOrNull { it.packageName.lowercase().contains(clean) }

        if (pkgMatch == null) {
            val suggestions = apps.take(12).map { it.label }
            return buildJsonObject {
                put("status", "not_found")
                put("requested", query)
                put("sample_installed_apps", buildJsonArray { suggestions.forEach { add(JsonPrimitive(it)) } })
            }
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkgMatch.packageName)
        if (launchIntent == null) {
            return buildJsonObject {
                put("status", "cannot_launch")
                put("app_name", pkgMatch.label)
                put("package", pkgMatch.packageName)
            }
        }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        context.startActivity(launchIntent)
        return buildJsonObject {
            put("status", "opened")
            put("app_name", pkgMatch.label)
            put("package", pkgMatch.packageName)
        }
    }

    fun openUrlOrSearch(queryOrUrl: String): JsonObject {
        val raw = queryOrUrl.trim()
        if (raw.isBlank()) return buildJsonObject { put("error", "Query or URL is empty") }

        val targetUrl = if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            raw
        } else {
            val encoded = URLEncoder.encode(raw, "UTF-8")
            "https://www.google.com/search?q=$encoded"
        }

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return buildJsonObject {
            put("status", "opened")
            put("url", targetUrl)
        }
    }

    fun dialPhoneNumber(phoneNumber: String): JsonObject {
        val sanitized = phoneNumber.trim()
        if (sanitized.isBlank()) return buildJsonObject { put("error", "Phone number is empty") }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return buildJsonObject {
            put("status", "dialer_opened")
            put("phone_number", sanitized)
        }
    }

    fun setFlashlight(enabled: Boolean): JsonObject {
        return try {
            val camMgr = context.getSystemService(CameraManager::class.java)
            val torchCamId = camMgr.cameraIdList.firstOrNull { id ->
                camMgr.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (torchCamId == null) {
                buildJsonObject { put("error", "No flashlight hardware found") }
            } else {
                camMgr.setTorchMode(torchCamId, enabled)
                buildJsonObject {
                    put("status", if (enabled) "flashlight_on" else "flashlight_off")
                }
            }
        } catch (e: Exception) {
            buildJsonObject { put("error", e.localizedMessage ?: "Failed to toggle flashlight") }
        }
    }

    fun setMediaVolume(percent: Int): JsonObject {
        val clamped = percent.coerceIn(0, 100)
        val audioMgr = context.getSystemService(AudioManager::class.java)
        val max = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = ((clamped / 100f) * max).toInt().coerceIn(0, max)
        audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return buildJsonObject {
            put("status", "volume_updated")
            put("percent", clamped)
        }
    }

    fun startTimer(seconds: Int, label: String): JsonObject {
        val cleanSec = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, cleanSec)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "RiseAI Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            buildJsonObject {
                put("status", "timer_started")
                put("seconds", cleanSec)
                put("label", label)
            }
        } catch (e: Exception) {
            buildJsonObject { put("error", e.localizedMessage ?: "Could not start timer") }
        }
    }
}
