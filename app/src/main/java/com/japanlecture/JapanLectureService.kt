package com.japanlecture

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import java.util.concurrent.Executors

class JapanLectureService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var overlay: OverlayView? = null
    @Volatile private var generation = 0

    private var scanPending = false
    private var firstRequest = 0L
    private var lastSignature = ""

    private val scanRunnable = Runnable { scanPending = false; safeScan() }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_ENABLED) {
            if (Prefs.isEnabled(this)) {
                lastSignature = ""
                ensureOverlay().status = "読 prêt"
                scheduleScan(100)
            } else hideAll()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.get(this).registerOnSharedPreferenceChangeListener(prefListener)
        Toast.makeText(this, "Japan lecture est connecté ✿", Toast.LENGTH_SHORT).show()
        worker.execute {
            try {
                Furigana.warmUp()
            } catch (t: Throwable) {
                Log.e(TAG, "Kuromoji", t)
                setStatus("読 erreur furigana : ${t.javaClass.simpleName}")
            }
        }
        if (Prefs.isEnabled(this)) {
            ensureOverlay().status = "読 prêt"
            scheduleScan(300)
        }
    }

    private fun setStatus(s: String) {
        main.post { overlay?.status = s }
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
        lastSignature = ""
        main.removeCallbacks(scanRunnable)
        scanPending = false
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
                lastSignature = ""
                overlay?.clear()
                scheduleScan(600)
            }
            else -> scheduleScan(700)
        }
    }

    /**
     * Attend que l'écran se calme, mais jamais plus de 1,5 s : certaines applis
     * changent leur contenu en continu (vidéo, horloge…) et bloqueraient tout.
     */
    private fun scheduleScan(delay: Long) {
        val now = SystemClock.uptimeMillis()
        if (!scanPending) firstRequest = now
        if (scanPending && now - firstRequest > 1500) return
        main.removeCallbacks(scanRunnable)
        scanPending = true
        main.postDelayed(scanRunnable, delay)
    }

    private class Item(val text: String, val bounds: Rect)

    private fun safeScan() {
        try {
            scan()
        } catch (t: Throwable) {
            Log.e(TAG, "scan", t)
            runCatching { ensureOverlay().status = "読 erreur : ${t.javaClass.simpleName}" }
        }
    }

    /** La fenêtre de l'appli affichée (pas le clavier, pas la barre système, pas nous). */
    private fun findRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { if (it.packageName != packageName) return it }
        val apps = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root }
            .filter { it.packageName != packageName }
        return apps.firstOrNull()
    }

    private fun scan() {
        if (!Prefs.isEnabled(this)) return
        val view = ensureOverlay()
        val root = findRoot()
        if (root == null) {
            view.clear(); lastSignature = ""
            view.status = "読 (écran illisible)"
            return
        }

        val items = ArrayList<Item>()
        collect(root, items, 0)

        // Si rien n'a changé à l'écran, on garde les bulles actuelles.
        val signature = items.joinToString("|") { it.text + "@" + it.bounds.flattenToString() }
        if (signature == lastSignature) return
        lastSignature = signature

        val myGen = ++generation
        view.clear()
        if (items.isEmpty()) {
            view.status = "読 aucun texte trouvé"
            return
        }
        view.status = "読 traduction… (${items.size} textes)"

        worker.execute {
            val done = ArrayList<Label>()
            var errors = 0
            var lastError = ""
            for ((i, item) in items.withIndex()) {
                if (generation != myGen) return@execute
                val segments = try {
                    JapaneseTranslator.translate(item.text)
                } catch (t: Throwable) {
                    Log.w(TAG, "Traduction impossible", t)
                    errors++
                    lastError = t.message?.take(60) ?: t.javaClass.simpleName
                    null
                }
                if (segments != null) done.add(Label(item.bounds, segments))
                // On affiche au fur et à mesure, par petits paquets.
                if (i % 4 == 3 || i == items.lastIndex) {
                    val snapshot = ArrayList(done)
                    main.post { if (generation == myGen) overlay?.setLabels(snapshot) }
                }
            }
            val snapshot = ArrayList(done)
            val status = if (errors > 0 && done.isEmpty()) "読 erreur : $lastError"
                else "読 ${done.size} bulles"
            main.post {
                if (generation == myGen) {
                    overlay?.setLabels(snapshot)
                    overlay?.status = status
                }
            }
        }
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<Item>, depth: Int) {
        if (node == null || out.size >= 50 || depth > 60) return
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

    override fun onInterrupt() {}

    override fun onDestroy() {
        Prefs.get(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        hideAll()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object { private const val TAG = "JapanLecture" }
}
