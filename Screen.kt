package com.example.mira

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.accessibilityservice.GestureDescription
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView

class Screen : AccessibilityService() {
    companion object { var me: Screen? = null }
    private var bubble: View? = null

    override fun onServiceConnected() { me = this; showBubble() }
    private var lastLockShown = 0L
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg !in lockedPackages(this)) return
        if (unlockedRecently(this, pkg)) return
        if (System.currentTimeMillis() - lastLockShown < 3_000L) return
        lastLockShown = System.currentTimeMillis()
        startActivity(Intent(this, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("pkg", pkg))
    }
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { removeBubble(); me = null; return false }

    fun showBubble() {
        removeBubble()
        val prefs = getSharedPreferences("mira", MODE_PRIVATE)
        if (!prefs.getBoolean("bubble", true)) return
        val metrics = resources.displayMetrics
        val size = (120 * metrics.density).toInt()
        val view = OrbitLogo(this, true)
        view.contentDescription = "Mira"
        val params = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.x = prefs.getInt("bx", metrics.widthPixels - size)
        params.y = prefs.getInt("by", metrics.heightPixels / 3)
        // Drag to move; a short tap opens Mira. The new place is remembered.
        var startX = 0f
        var startY = 0f
        var startPX = 0
        var startPY = 0
        var moved = false
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX
                    startY = e.rawY
                    startPX = params.x
                    startPY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - startX).toInt()
                    val dy = (e.rawY - startY).toInt()
                    if (abs(dx) + abs(dy) > 12) moved = true
                    if (moved) {
                        params.x = startPX + dx
                        params.y = startPY + dy
                        getSystemService(WindowManager::class.java).updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) prefs.edit().putInt("bx", params.x).putInt("by", params.y).apply()
                    else v.performClick()
                }
            }
            true
        }
        view.setOnClickListener {
            startActivity(Intent(this@Screen, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("listen", true))
        }
        bubble = view
        getSystemService(WindowManager::class.java).addView(view, params)
    }

    private fun removeBubble() {
        bubble?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        bubble = null
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString().orEmpty()
        // Payment shield: no reading or tapping inside banking, wallet or payment apps
        val blocked = listOf("bank", "pay", "bkash", "nagad", "rocket", "upay", "wallet", "paytm", "phonepe",
            "sbi", "hdfc", "icici", "axis", "kotak", "wise", "revolut", "paypal", "binance", "coinbase")
        if (blocked.any { pkg.contains(it, true) }) return emptyList()
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo) {
            if (out.size > 300 || n.isPassword) return
            if (n.isVisibleToUser) out.add(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
        }
        walk(root)
        return out
    }

    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString().orEmpty()

    fun read() = nodes().map { label(it) }.filter { it.isNotBlank() }.distinct().joinToString(". ").take(3000)

    fun tap(word: String): Boolean {
        var n = nodes().firstOrNull { label(it).contains(word, true) }
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    fun write(text: String): Boolean {
        val field = nodes().firstOrNull { it.isEditable && it.isFocused } ?: nodes().firstOrNull { it.isEditable }
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return field?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true
    }

    // Puts text into the field that looks like a description, caption or tags; else the focused or first box
    fun fill(text: String): Boolean {
        val hints = listOf("description", "caption", "hashtag", "tags", "विवरण", "कैप्शन", "टैग", "বিবরণ", "ক্যাপশন", "ট্যাগ", "বর্ণনা")
        val fields = nodes().filter { it.isEditable }
        val field = fields.firstOrNull { f ->
            val all = listOf(label(f), f.hintText?.toString(), f.contentDescription?.toString(), f.viewIdResourceName)
                .joinToString(" ").lowercase()
            hints.any { all.contains(it) }
        } ?: fields.firstOrNull { it.isFocused } ?: fields.firstOrNull() ?: return false
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    // Screenshot of the whole screen (Android 12+). Result is a bitmap or null.
    fun snapshot(done: (Bitmap?) -> Unit) {
        takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val bmp = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                result.hardwareBuffer.close()
                done(bmp)
            }
            override fun onFailure(errorCode: Int) = done(null)
        })
    }

    // A short tap at screen pixels (x, y)
    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y); lineTo(x + 1f, y + 1f) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 80)).build()
        return dispatchGesture(gesture, null, null)
    }

    fun scroll(down: Boolean) = nodes().firstOrNull { it.isScrollable }?.performAction(
        if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
}
