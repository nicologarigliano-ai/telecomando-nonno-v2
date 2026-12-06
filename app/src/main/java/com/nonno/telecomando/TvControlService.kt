package com.nonno.telecomando

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class TvControlService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var lastCommandId: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        startPollingCommands()
    }

    private fun startPollingCommands() {
        scope.launch {
            while (isActive) {
                try {
                    val prefs = getSharedPreferences("telecomando_prefs", Context.MODE_PRIVATE)
                    val baseUrl = prefs.getString("firebase_url", "") ?: ""
                    if (baseUrl.isNotEmpty()) {
                        val url = URL("$baseUrl/tv_command.json")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.requestMethod = "GET"
                        conn.connectTimeout = 4000
                        conn.readTimeout = 4000

                        if (conn.responseCode == 200) {
                            val response = conn.inputStream.bufferedReader().readText()
                            if (response != "null" && response.isNotBlank()) {
                                val json = JSONObject(response)
                                val cmdId = json.optString("id", "")
                                val action = json.optString("action", "")
                                if (cmdId.isNotEmpty() && cmdId != lastCommandId) {
                                    lastCommandId = cmdId
                                    withContext(Dispatchers.Main) {
                                        executeTvCommand(action)
                                    }
                                }
                            }
                        }
                        conn.disconnect()
                    }
                } catch (_: Exception) {
                }
                delay(700)
            }
        }
    }

    private fun executeTvCommand(action: String) {
        when (action.uppercase()) {
            "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "UP" -> performSwipe(500f, 700f, 500f, 300f)
            "DOWN" -> performSwipe(500f, 300f, 500f, 700f)
            "LEFT" -> performSwipe(700f, 500f, 300f, 500f)
            "RIGHT" -> performSwipe(300f, 500f, 700f, 500f)
            "OK", "ENTER" -> clickFocusedNode()
            "DAZN" -> openDazn()
        }
    }

    private fun clickFocusedNode() {
        val root = rootInActiveWindow ?: return
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (focused != null && focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return
        }
        val rect = Rect()
        if (focused != null) {
            focused.getBoundsInScreen(rect)
            performTap(rect.centerX().toFloat(), rect.centerY().toFloat())
        } else {
            performTap(960f, 540f)
        }
    }

    private fun performTap(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 150)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun openDazn() {
        val launchIntent: Intent? = packageManager.getLaunchIntentForPackage("com.dazn")
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
