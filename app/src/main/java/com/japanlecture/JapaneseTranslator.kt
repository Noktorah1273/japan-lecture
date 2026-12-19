package com.japanlecture

import android.util.LruCache
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/**
 * Traduit n'importe quelle langue vers le japonais, directement sur le téléphone.
 * Toutes les fonctions sont bloquantes : à appeler hors du thread principal.
 */
object JapaneseTranslator {

    private const val FALLBACK = TranslateLanguage.FRENCH
    private val languageId = LanguageIdentification.getClient()
    private val translators = HashMap<String, Translator>()
    private val cache = LruCache<String, List<Segment>>(600)

    private fun translatorFor(source: String): Translator = synchronized(translators) {
        translators.getOrPut(source) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(source)
                    .setTargetLanguage(TranslateLanguage.JAPANESE)
                    .build()
            )
        }
    }

    /** Télécharge à l'avance les modèles (≈ 30 Mo par langue). */
    fun downloadModels(sources: List<String>) {
        val conditions = DownloadConditions.Builder().build()
        for (src in sources) {
            Tasks.await(translatorFor(src).downloadModelIfNeeded(conditions), 10, TimeUnit.MINUTES)
        }
    }

    private fun detect(text: String): String {
        val tag = try {
            Tasks.await(languageId.identifyLanguage(text), 5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            "und"
        }
        if (tag == "und") return FALLBACK
        return TranslateLanguage.fromLanguageTag(tag) ?: FALLBACK
    }

    /** Renvoie la traduction japonaise découpée en segments avec furigana, ou null. */
    fun translate(text: String): List<Segment>? {
        val clean = text.trim().take(300)
        if (clean.isEmpty() || clean.none { it.isLetter() }) return null
        cache.get(clean)?.let { return it }

        val source = detect(clean)
        val japanese = if (source == TranslateLanguage.JAPANESE) {
            // Déjà en japonais : on ajoute seulement les furigana s'il y a des kanji.
            if (!Furigana.hasKanji(clean)) return null
            clean
        } else {
            val tr = translatorFor(source)
            Tasks.await(
                tr.downloadModelIfNeeded(DownloadConditions.Builder().build()),
                10, TimeUnit.MINUTES
            )
            Tasks.await(tr.translate(clean), 30, TimeUnit.SECONDS)
        }
        val segments = Furigana.annotate(japanese)
        cache.put(clean, segments)
        return segments
    }
}
