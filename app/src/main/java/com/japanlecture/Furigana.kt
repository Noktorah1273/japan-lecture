package com.japanlecture

import com.atilika.kuromoji.ipadic.Tokenizer

/** Un morceau de texte, avec éventuellement sa lecture en hiragana (furigana) au-dessus. */
data class Segment(val base: String, val ruby: String?)

object Furigana {

    // Le dictionnaire se charge une seule fois (quelques secondes la première fois).
    private val tokenizer: Tokenizer by lazy { Tokenizer() }

    fun warmUp() {
        tokenizer.tokenize("準備")
    }

    fun hasKanji(s: String) = s.any { isKanji(it) }

    private fun isKanji(c: Char): Boolean {
        val block = Character.UnicodeBlock.of(c)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            c == '々' || c == 'ヶ'
    }

    private fun isKana(c: Char) = c in '\u3040'..'\u30FF'

    private fun toHiragana(s: String): String = buildString {
        for (c in s) append(if (c in '\u30A1'..'\u30F6') (c - 0x60) else c)
    }

    /** Découpe un texte japonais en segments avec furigana sur les kanji. */
    fun annotate(text: String): List<Segment> {
        val out = ArrayList<Segment>()
        for (token in tokenizer.tokenize(text)) {
            val surface = token.surface
            val reading = token.reading
            if (!hasKanji(surface) || reading.isNullOrEmpty() || reading == "*") {
                out.add(Segment(surface, null))
                continue
            }
            out.addAll(splitOkurigana(surface, toHiragana(reading)))
        }
        return out
    }

    /**
     * Enlève les kana communs au début et à la fin pour ne mettre les furigana
     * que sur les kanji : 食べる / たべる  ->  [食](た) + べる
     */
    private fun splitOkurigana(surface: String, reading: String): List<Segment> {
        val s = toHiragana(surface)
        var start = 0
        while (start < s.length && start < reading.length &&
            isKana(s[start]) && s[start] == reading[start]
        ) start++
        var endS = s.length
        var endR = reading.length
        while (endS > start && endR > start &&
            isKana(s[endS - 1]) && s[endS - 1] == reading[endR - 1]
        ) { endS--; endR-- }

        if (endS <= start || endR <= start) return listOf(Segment(surface, null))

        val result = ArrayList<Segment>(3)
        if (start > 0) result.add(Segment(surface.substring(0, start), null))
        result.add(Segment(surface.substring(start, endS), reading.substring(start, endR)))
        if (endS < surface.length) result.add(Segment(surface.substring(endS), null))
        return result
    }

    /** Version texte pour l'écran de test : 漢字(かんじ) */
    fun toPlain(segments: List<Segment>) =
        segments.joinToString("") { if (it.ruby != null) "${it.base}(${it.ruby})" else it.base }
}
