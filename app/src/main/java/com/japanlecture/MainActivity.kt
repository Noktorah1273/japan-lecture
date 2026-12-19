package com.japanlecture

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var toggle: SwitchCompat
    private lateinit var downloadInfo: TextView
    private lateinit var testResult: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(28))
        }

        col.addView(TextView(this).apply {
            text = "Japan lecture ✿"
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#C2185B"))
        })
        col.addView(TextView(this).apply {
            text = "日本語(にほんご)で読(よ)もう！ Tout ce qui est écrit sur ton écran, traduit en japonais avec furigana, juste au-dessus."
            textSize = 15f
            setPadding(0, dp(6), 0, dp(18))
        })

        status = TextView(this).apply { textSize = 15f; setPadding(0, 0, 0, dp(8)) }
        col.addView(status)

        col.addView(section("① Autoriser l'app"))
        col.addView(text("Dans Accessibilité, ouvre « Japan lecture » (parfois dans « Applis installées ») et active-le. Si c'est grisé : Réglages → Applis → Japan lecture → menu ⋮ en haut à droite → « Autoriser les paramètres restreints », puis réessaie."))
        col.addView(button("Ouvrir les réglages d'accessibilité") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        col.addView(section("② Télécharger les langues"))
        col.addView(text("Une seule fois, en Wi-Fi de préférence (≈ 60 Mo). Ensuite tout marche sans Internet. Les autres langues se téléchargent toutes seules quand elles apparaissent."))
        downloadInfo = text("")
        col.addView(button("Télécharger français + anglais → japonais") { download() })
        col.addView(downloadInfo)

        col.addView(section("③ Allumer"))
        toggle = SwitchCompat(this).apply {
            text = "Japan lecture activé"
            textSize = 17f
            setPadding(0, dp(4), 0, dp(4))
            setOnCheckedChangeListener { _, checked ->
                Prefs.setEnabled(this@MainActivity, checked)
                refresh()
            }
        }
        col.addView(toggle)
        col.addView(text("Astuce : ajoute la tuile « Japan lecture » dans tes réglages rapides (glisse deux fois du haut de l'écran → ✏️) pour l'allumer et l'éteindre d'un geste."))

        col.addView(section("④ Essayer ici"))
        val input = EditText(this).apply {
            hint = "Écris une phrase…"
            setText("Bonjour, je voudrais apprendre le japonais.")
        }
        col.addView(input)
        testResult = text("").apply { textSize = 18f }
        col.addView(button("Traduire") { test(input.text.toString()) })
        col.addView(testResult)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val allowed = Prefs.isServiceAllowed(this)
        val on = Prefs.isEnabled(this)
        toggle.isChecked = on
        status.text = when {
            !allowed -> "⚠️ L'autorisation d'accessibilité n'est pas encore donnée (étape ①)."
            on -> "✅ Japan lecture est allumé ! Va dans n'importe quelle app ✨"
            else -> "💤 Japan lecture est éteint."
        }
    }

    private fun download() {
        downloadInfo.text = "Téléchargement en cours… (ça peut prendre une minute)"
        worker.execute {
            val msg = try {
                JapaneseTranslator.downloadModels(
                    listOf(TranslateLanguage.FRENCH, TranslateLanguage.ENGLISH)
                )
                Furigana.warmUp()
                "✅ Prêt ! Les langues sont installées."
            } catch (e: Throwable) {
                "❌ Échec du téléchargement : ${e.message}. Vérifie ta connexion et réessaie."
            }
            runOnUiThread { downloadInfo.text = msg }
        }
    }

    private fun test(s: String) {
        testResult.text = "…"
        worker.execute {
            val msg = try {
                JapaneseTranslator.translate(s)?.let { Furigana.toPlain(it) } ?: "(rien à traduire)"
            } catch (e: Throwable) {
                "❌ ${e.message}"
            }
            runOnUiThread { testResult.text = msg }
        }
    }

    private fun section(t: String) = TextView(this).apply {
        text = t
        textSize = 19f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#C2185B"))
        setPadding(0, dp(22), 0, dp(4))
    }

    private fun text(t: String) = TextView(this).apply {
        text = t
        textSize = 14f
        setPadding(0, dp(2), 0, dp(6))
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
