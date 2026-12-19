package com.japanlecture

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors

class JapanLectureService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var overlay: OverlayView? = null
    @Volatile private var generation = 0

    private val scanRunnable = Runnable { scan() }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_ENABLED) {
            if (Prefs.isEnabled(this)) scheduleScan(100) else hideAll()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.get(this).registerOnSharedPreferenceChangeListener(prefListener)
        worker.execute { runCatching { Furigana.warmUp() } }
        if (Prefs.isEnabled(this)) scheduleScan(300)
    }

    private fun ensureOverlay(): OverlayView {
        overlay?.let { return it }
        val view = OverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        getSystemService(WindowManager::class.java).addView(view, params)
        overlay = view
        return view
    }

    private fun hideAll() {
        generation++
        main.removeCallbacks(scanRunnable)
        overlay?.let {
            runCatching { getSystemService(WindowManager::class.java).removeView(it) }
        }
        overlay = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !Prefs.isEnabled(this)) return
        if (event.packageName == packageName) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // L'écran bouge : on efface tout de suite pour ne pas laisser de bulles mal placées.
                generation++
                overlay?.clear()
                scheduleScan(650)
            }
            else -> scheduleScan(800)
        }
    }

    private fun scheduleScan(delay: Long) {
        main.removeCallbacks(scanRunnable)
        main.postDelayed(scanRunnable, delay)
    }

    private class Item(val text: String, val bounds: Rect)

    private fun scan() {
        if (!Prefs.isEnabled(this)) return
        val root = rootInActiveWindow ?: return
        if (root.packageName == packageName) { overlay?.clear(); return }

        val items = ArrayList<Item>()
        collect(root, items, 0)
        val myGen = ++generation
        val view = ensureOverlay()
        view.clear()
        if (items.isEmpty()) return

        worker.execute {
            val done = ArrayList<Label>()
            for ((i, item) in items.withIndex()) {
                if (generation != myGen) return@execute
                val segments = try {
                    JapaneseTranslator.translate(item.text)
                } catch (e: Exception) {
                    Log.w("JapanLecture", "Traduction impossible", e)
                    null
                } ?: continue
                done.add(Label(item.bounds, segments))
                // On affiche au fur et à mesure, par petits paquets.
                if (i % 4 == 3 || i == items.lastIndex) {
                    val snapshot = ArrayList(done)
                    main.post { if (generation == myGen) overlay?.setLabels(snapshot) }
                }
            }
            val snapshot = ArrayList(done)
            main.post { if (generation == myGen) overlay?.setLabels(snapshot) }
        }
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<Item>, depth: Int) {
        if (node == null || out.size >= 50 || depth > 40) return
        if (!node.isVisibleToUser) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty() && !node.isPassword && !isPasswordField(node)) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) out.add(Item(text, r))
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), out, depth + 1)
        }
    }

    private fun isPasswordField(node: AccessibilityNodeInfo): Boolean {
        val variation = node.inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    }

    override fun onInterrupt() {
        hideAll()
    }

    override fun onDestroy() {
        Prefs.get(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        hideAll()
        worker.shutdownNow()
        super.onDestroy()
    }
}
