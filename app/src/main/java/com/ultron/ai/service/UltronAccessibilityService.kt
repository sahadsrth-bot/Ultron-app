package com.ultron.ai.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

class UltronAccessibilityService : AccessibilityService() {

    private var lastSnapshotNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
    @Volatile
    private var lastForegroundAppPackage: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank() && !isIgnoredOverlayOrSystemPackage(pkg)) {
            lastForegroundAppPackage = pkg
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        clearNodeCache()
        _isConnected.value = false
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        super.onDestroy()
    }

    private fun clearNodeCache() {
        lastSnapshotNodes = emptyMap()
    }

    suspend fun dumpScreenUi(): JSONObject = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext JSONObject()
            .put("status", "unavailable")
            .put("message", "No active window root available right now.")

        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        val nodeMap = LinkedHashMap<Int, AccessibilityNodeInfo>()
        val itemsArray = JSONArray()
        var nextId = 1

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 28 || nextId > 140) return
            if (!node.isVisibleToUser) return

            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val validBounds = bounds.width() > 4 && bounds.height() > 4 &&
                bounds.right > 0 && bounds.bottom > 0 &&
                bounds.left < screenW && bounds.top < screenH

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val shortClass = node.className?.toString()?.substringAfterLast('.')?.trim().orEmpty()

            val isInteractive = node.isClickable || node.isEditable || node.isScrollable ||
                node.isCheckable || node.isLongClickable
            val hasContent = text.isNotEmpty() || desc.isNotEmpty()

            if (validBounds && (isInteractive || hasContent)) {
                val id = nextId++
                nodeMap[id] = node
                val cx = ((bounds.left + bounds.right) / 2).coerceIn(1, screenW - 1)
                val cy = ((bounds.top + bounds.bottom) / 2).coerceIn(1, screenH - 1)

                val flags = buildList {
                    if (node.isClickable) add("clickable")
                    if (node.isEditable) add("editable")
                    if (node.isScrollable) add("scrollable")
                    if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                    if (node.isFocused) add("focused")
                    if (node.isSelected) add("selected")
                }

                itemsArray.put(
                    JSONObject()
                        .put("id", id)
                        .put("type", shortClass)
                        .put("text", text.take(100))
                        .put("desc", desc.take(100))
                        .put("view_id", viewId)
                        .put("center_x", cx)
                        .put("center_y", cy)
                        .put("bounds", "[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]")
                        .put("flags", JSONArray(flags))
                )
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        lastSnapshotNodes = nodeMap

        JSONObject()
            .put("status", "ok")
            .put("package", root.packageName?.toString().orEmpty())
            .put("screen_width", screenW)
            .put("screen_height", screenH)
            .put("element_count", itemsArray.length())
            .put("elements", itemsArray)
    }

    suspend fun clickNodeById(nodeId: Int): JSONObject = withContext(Dispatchers.Main) {
        val node = lastSnapshotNodes[nodeId]
            ?: return@withContext JSONObject()
                .put("status", "error")
                .put("message", "Node #$nodeId is no longer valid. Call read_screen_ui again.")

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val cx = ((bounds.left + bounds.right) / 2).coerceAtLeast(1)
        val cy = ((bounds.top + bounds.bottom) / 2).coerceAtLeast(1)

        // Try semantic click on node or clickable ancestor first
        var current: AccessibilityNodeInfo? = node
        var clicked = false
        for (hop in 0 until 4) {
            if (current == null) break
            if (current.isClickable) {
                clicked = runCatching { current.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (clicked) break
            }
            current = current.parent
        }

        if (!clicked) {
            clicked = performTapGesture(cx.toFloat(), cy.toFloat(), doubleTap = false)
        }

        JSONObject()
            .put("status", if (clicked) "ok" else "failed")
            .put("node_id", nodeId)
            .put("tapped_x", cx)
            .put("tapped_y", cy)
    }

    suspend fun performTapGesture(x: Float, y: Float, doubleTap: Boolean = false): Boolean =
        withContext(Dispatchers.Main) {
            val dm = resources.displayMetrics
            val safeX = x.coerceIn(1f, (dm.widthPixels - 1).toFloat())
            val safeY = y.coerceIn(1f, (dm.heightPixels - 1).toFloat())

            val firstTap = dispatchSingleTap(safeX, safeY)
            if (!firstTap) return@withContext false

            if (doubleTap) {
                delay(85L)
                return@withContext dispatchSingleTap(safeX, safeY)
            }
            true
        }

    private suspend fun dispatchSingleTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSuspend(gesture)
    }

    suspend fun performSwipeGesture(direction: String, distanceRatio: Float = 0.55f): Boolean =
        withContext(Dispatchers.Main) {
            val dm = resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()
            val ratio = distanceRatio.coerceIn(0.2f, 0.85f)

            val cx = w * 0.5f
            val cy = h * 0.5f
            val dy = h * ratio * 0.5f
            val dx = w * ratio * 0.5f

            val (sx, sy, ex, ey) = when (direction.lowercase()) {
                "up" -> listOf(cx, cy + dy, cx, cy - dy)       // swipe finger up -> scroll down feed
                "down" -> listOf(cx, cy - dy, cx, cy + dy)     // swipe finger down -> scroll up
                "left" -> listOf(cx + dx, cy, cx - dx, cy)
                "right" -> listOf(cx - dx, cy, cx + dx, cy)
                else -> listOf(cx, cy + dy, cx, cy - dy)
            }

            val path = Path().apply {
                moveTo(sx.coerceIn(10f, w - 10f), sy.coerceIn(10f, h - 10f))
                lineTo(ex.coerceIn(10f, w - 10f), ey.coerceIn(10f, h - 10f))
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 340L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGestureSuspend(gesture)
        }

    suspend fun typeTextIntoScreen(
        text: String,
        nodeId: Int? = null,
        submitAfter: Boolean = false
    ): JSONObject = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow ?: return@withContext JSONObject()
            .put("status", "error")
            .put("message", "No active window available for typing.")

        var targetNode: AccessibilityNodeInfo? = if (nodeId != null) lastSnapshotNodes[nodeId] else null
        if (targetNode == null) {
            targetNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: findFirstEditableNode(root)
        }

        if (targetNode == null) {
            return@withContext JSONObject()
                .put("status", "error")
                .put("message", "No editable text field found on screen. Tap the input field first, then call type_text.")
        }

        // Focus & tap the field first so custom apps (e.g. Instagram comment box) activate IME
        val bounds = Rect()
        targetNode.getBoundsInScreen(bounds)
        if (!targetNode.isFocused && bounds.width() > 4 && bounds.height() > 4) {
            performTapGesture(
                ((bounds.left + bounds.right) / 2).toFloat(),
                ((bounds.top + bounds.bottom) / 2).toFloat()
            )
            delay(280L)
        }
        runCatching { targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var entered = runCatching {
            targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)

        if (!entered) {
            // Fallback via clipboard paste for apps blocking ACTION_SET_TEXT
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("ultron_input", text))
            entered = runCatching {
                targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }.getOrDefault(false)
        }

        var submitted = false
        if (entered && submitAfter && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            delay(180L)
            submitted = runCatching {
                targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }.getOrDefault(false)
        }

        JSONObject()
            .put("status", if (entered) "ok" else "failed")
            .put("typed_text", text)
            .put("ime_submitted", submitted)
    }

    suspend fun triggerGlobalAction(actionName: String): Boolean = withContext(Dispatchers.Main) {
        val code = when (actionName.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return@withContext false
        }
        performGlobalAction(code)
    }

    fun getCurrentOrLastAppPackage(): String? {
        val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!activePkg.isNullOrBlank() && !isIgnoredOverlayOrSystemPackage(activePkg)) {
            lastForegroundAppPackage = activePkg
            return activePkg
        }
        return lastForegroundAppPackage
    }

    suspend fun clickMessagingSendAndReturn(
        targetPackages: Set<String> = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging",
            "org.telegram.messenger"
        ),
        returnToPackage: String?
    ): Boolean = withContext(Dispatchers.Main) {
        var sent = false
        for (attempt in 0 until 8) {
            delay(450L)
            val root = rootInActiveWindow ?: continue
            val activePkg = root.packageName?.toString().orEmpty()
            if (activePkg !in targetPackages) continue

            val sendNode = findMessagingSendNode(root) ?: continue
            var clicked = runCatching {
                sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
            if (!clicked) {
                val bounds = Rect()
                sendNode.getBoundsInScreen(bounds)
                if (bounds.width() > 4 && bounds.height() > 4) {
                    clicked = performTapGesture(
                        ((bounds.left + bounds.right) / 2).toFloat(),
                        ((bounds.top + bounds.bottom) / 2).toFloat()
                    )
                }
            }
            if (clicked) {
                sent = true
                delay(550L)
                break
            }
        }

        if (!returnToPackage.isNullOrBlank() && returnToPackage !in targetPackages) {
            val launchIntent = packageManager.getLaunchIntentForPackage(returnToPackage)?.apply {
                addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                        android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            if (launchIntent != null) {
                runCatching { startActivity(launchIntent) }
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
        sent
    }

    private fun findMessagingSendNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        val viewId = node.viewIdResourceName.orEmpty().lowercase()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val matchesId = viewId.endsWith(":id/send") ||
            viewId.endsWith(":id/send_message_button_icon") ||
            viewId.endsWith(":id/send_button")
        val matchesDesc = desc.equals("Send", ignoreCase = true) ||
            desc.equals("Send SMS", ignoreCase = true) ||
            desc.equals("Send message", ignoreCase = true)
        if (node.isClickable && (matchesId || matchesDesc)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findMessagingSendNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun isIgnoredOverlayOrSystemPackage(pkg: String): Boolean {
        return pkg == packageName ||
            pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true)
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }

    companion object {
        private var instanceRef: WeakReference<UltronAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun getInstance(): UltronAccessibilityService? = instanceRef?.get()

        fun isEnabled(context: Context): Boolean {
            if (_isConnected.value && instanceRef?.get() != null) return true
            val expected = ComponentName(context, UltronAccessibilityService::class.java).flattenToString()
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expected, ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
    }
}
