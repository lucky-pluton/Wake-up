package com.wakeup.gemini.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class PhoneControlAccessibilityService : AccessibilityService() {

    private data class CachedNode(
        val index: Int,
        val bounds: Rect,
        val text: String,
        val contentDesc: String,
        val hint: String,
        val className: String,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean
    )

    private val cachedNodes = mutableListOf<CachedNode>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen snapshots are pulled on demand by voice commands
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    fun captureScreenSnapshot(): JsonObject {
        val root = rootInActiveWindow ?: return buildJsonObject {
            put("error", "No active window available. Phone may be locked.")
        }

        val activePkg = root.packageName?.toString() ?: "unknown"
        val items = mutableListOf<CachedNode>()
        val metrics = resources.displayMetrics
        val screenRect = Rect(0, 0, metrics.widthPixels, metrics.heightPixels)

        traverseTree(root, screenRect, items, depth = 0)

        synchronized(cachedNodes) {
            cachedNodes.clear()
            cachedNodes.addAll(items)
        }

        return buildJsonObject {
            put("active_package", activePkg)
            put("screen_width", metrics.widthPixels)
            put("screen_height", metrics.heightPixels)
            put("elements", buildJsonArray {
                items.forEach { n ->
                    add(buildJsonObject {
                        put("index", n.index)
                        if (n.text.isNotEmpty()) put("text", n.text)
                        if (n.contentDesc.isNotEmpty()) put("desc", n.contentDesc)
                        if (n.hint.isNotEmpty()) put("hint", n.hint)
                        put("type", n.className)
                        if (n.clickable) put("clickable", true)
                        if (n.editable) put("editable", true)
                        if (n.scrollable) put("scrollable", true)
                        put("center_x", n.bounds.centerX())
                        put("center_y", n.bounds.centerY())
                    })
                }
            })
        }
    }

    fun tapElement(index: Int?, textQuery: String?): JsonObject {
        val root = rootInActiveWindow ?: return buildJsonObject {
            put("error", "No active window to tap")
        }

        val targetBounds: Rect? = synchronized(cachedNodes) {
            when {
                index != null -> cachedNodes.firstOrNull { it.index == index }?.bounds
                !textQuery.isNullOrBlank() -> {
                    val q = textQuery.trim().lowercase()
                    cachedNodes.firstOrNull {
                        it.text.lowercase() == q || it.contentDesc.lowercase() == q
                    }?.bounds ?: cachedNodes.firstOrNull {
                        it.text.lowercase().contains(q) ||
                            it.contentDesc.lowercase().contains(q) ||
                            it.hint.lowercase().contains(q)
                    }?.bounds
                }
                else -> null
            }
        }

        if (targetBounds == null && !textQuery.isNullOrBlank()) {
            // Live fallback search in the current tree
            val found = findNodeByText(root, textQuery.trim())
            if (found != null) {
                val rect = Rect()
                found.getBoundsInScreen(rect)
                if (found.isClickable && found.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return buildJsonObject {
                        put("status", "tapped")
                        put("method", "node_action")
                        put("target", textQuery)
                    }
                }
                val ok = performTapGesture(rect.centerX().toFloat(), rect.centerY().toFloat())
                return buildJsonObject {
                    put("status", if (ok) "tapped" else "tap_failed")
                    put("x", rect.centerX())
                    put("y", rect.centerY())
                }
            }
        }

        if (targetBounds == null) {
            return buildJsonObject {
                put("status", "element_not_found")
                put("hint", "Call read_current_screen first to inspect visible elements.")
            }
        }

        val ok = performTapGesture(targetBounds.centerX().toFloat(), targetBounds.centerY().toFloat())
        return buildJsonObject {
            put("status", if (ok) "tapped" else "tap_failed")
            put("x", targetBounds.centerX())
            put("y", targetBounds.centerY())
        }
    }

    fun tapCoordinates(x: Int, y: Int): JsonObject {
        val ok = performTapGesture(x.toFloat(), y.toFloat())
        return buildJsonObject {
            put("status", if (ok) "tapped" else "tap_failed")
            put("x", x)
            put("y", y)
        }
    }

    fun typeText(text: String, targetIndex: Int?, targetHint: String?): JsonObject {
        val root = rootInActiveWindow ?: return buildJsonObject {
            put("error", "No active window to type into")
        }

        val editableNodes = mutableListOf<AccessibilityNodeInfo>()
        collectEditableNodes(root, editableNodes)

        var targetNode: AccessibilityNodeInfo? = null

        if (targetIndex != null) {
            val bounds = synchronized(cachedNodes) {
                cachedNodes.firstOrNull { it.index == targetIndex }?.bounds
            }
            if (bounds != null) {
                targetNode = editableNodes.firstOrNull { node ->
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    Rect.intersects(r, bounds)
                }
                if (targetNode == null) {
                    // Tap the field first so it focuses and opens IME
                    performTapGesture(bounds.centerX().toFloat(), bounds.centerY().toFloat())
                    Thread.sleep(250)
                    val refreshed = rootInActiveWindow
                    if (refreshed != null) {
                        targetNode = refreshed.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    }
                }
            }
        }

        if (targetNode == null && !targetHint.isNullOrBlank()) {
            val q = targetHint.trim().lowercase()
            targetNode = editableNodes.firstOrNull { node ->
                val t = node.text?.toString()?.lowercase() ?: ""
                val d = node.contentDescription?.toString()?.lowercase() ?: ""
                val h = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.lowercase() ?: ""
                } else ""
                t.contains(q) || d.contains(q) || h.contains(q)
            }
        }

        if (targetNode == null) {
            targetNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: editableNodes.firstOrNull()
        }

        if (targetNode == null) {
            return buildJsonObject {
                put("status", "no_editable_field_found")
                put("hint", "Tap a text box or search bar first, then call type_text.")
            }
        }

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val success = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        return buildJsonObject {
            put("status", if (success) "typed" else "type_failed")
            put("text", text)
        }
    }

    fun scrollScreen(direction: String): JsonObject {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        val (sx, sy, ex, ey) = when (direction.trim().uppercase()) {
            "DOWN" -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
            "UP" -> listOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.72f)
            "LEFT" -> listOf(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            "RIGHT" -> listOf(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
        }

        val ok = performSwipeGesture(sx, sy, ex, ey, durationMs = 360L)
        return buildJsonObject {
            put("status", if (ok) "scrolled" else "scroll_failed")
            put("direction", direction.uppercase())
        }
    }

    fun pressSystemNavigation(actionName: String): JsonObject {
        val code = when (actionName.trim().uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return buildJsonObject { put("error", "Unsupported navigation action: $actionName") }
        }
        val ok = performGlobalAction(code)
        return buildJsonObject {
            put("status", if (ok) "performed" else "failed")
            put("action", actionName.uppercase())
        }
    }

    private fun performTapGesture(x: Float, y: Float): Boolean {
        if (x < 0f || y < 0f) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchBlockingGesture(gesture)
    }

    private fun performSwipeGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchBlockingGesture(gesture)
    }

    private fun dispatchBlockingGesture(gesture: GestureDescription): Boolean {
        val latch = CountDownLatch(1)
        val result = AtomicBoolean(false)
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    result.set(true)
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    result.set(false)
                    latch.countDown()
                }
            },
            null
        )
        if (!dispatched) return false
        latch.await(1200, TimeUnit.MILLISECONDS)
        return result.get()
    }

    private fun traverseTree(
        node: AccessibilityNodeInfo,
        screenRect: Rect,
        out: MutableList<CachedNode>,
        depth: Int
    ) {
        if (depth > 22 || out.size >= 80) return
        if (!node.isVisibleToUser) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val onScreen = bounds.width() > 0 && bounds.height() > 0 && Rect.intersects(bounds, screenRect)

        val text = node.text?.toString()?.trim()?.take(120) ?: ""
        val desc = node.contentDescription?.toString()?.trim()?.take(120) ?: ""
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.trim()?.take(80) ?: ""
        } else ""

        val meaningful = onScreen && (
            text.isNotEmpty() ||
                desc.isNotEmpty() ||
                hint.isNotEmpty() ||
                node.isClickable ||
                node.isEditable
            )

        if (meaningful) {
            val shortClass = node.className?.toString()?.substringAfterLast('.') ?: "View"
            out.add(
                CachedNode(
                    index = out.size,
                    bounds = bounds,
                    text = text,
                    contentDesc = desc,
                    hint = hint,
                    className = shortClass,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable
                )
            )
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traverseTree(child, screenRect, out, depth + 1)
        }
    }

    private fun findNodeByText(node: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        if (node.isVisibleToUser) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            if (text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findNodeByText(child, query)
            if (match != null) return match
        }
        return null
    }

    private fun collectEditableNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isVisibleToUser && node.isEditable) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectEditableNodes(child, out)
        }
    }

    companion object {
        @Volatile
        var instance: PhoneControlAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isAccessibilityEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = "${context.packageName}/${PhoneControlAccessibilityService::class.java.name}"
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expected, ignoreCase = true)) return true
            }
            return false
        }
    }
}
