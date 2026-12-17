package com.vistaar.tv

import java.text.Normalizer
import java.util.Locale

private val titleSeparators = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val titleSpaces = Regex("\\s+")
private val titleMarks = Regex("\\p{M}+")
private val repeated = Regex("(.)\\1+")
private val knownVariants = listOf(
    Regex("तारक\\s+मेहता") to "tarak mehta",
    Regex("चिड[़िी]+या\\s*घर") to "chidiya ghar",
    Regex("(?i)chidiya\\s*ghar") to "chidiya ghar"
)
private val hindiLatin = object : ThreadLocal<android.icu.text.Transliterator?>() {
    override fun initialValue(): android.icu.text.Transliterator? = try {
        android.icu.text.Transliterator.getInstance("Devanagari-Latin")
    } catch (_: Throwable) { null }
}

/** Normalize titles, not channel names or descriptions. */
internal fun normalizeShowTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).replace(titleSeparators, " ").trim().replace(titleSpaces, " ")

private fun romanizeShowTitle(value: String): String {
    val aliases = knownVariants.fold(value) { text, (pattern, replacement) -> text.replace(pattern, replacement) }
    val latin = try { hindiLatin.get()?.transliterate(aliases) ?: aliases } catch (_: Throwable) { aliases }
    val folded = Normalizer.normalize(latin, Normalizer.Form.NFD).replace(titleMarks, "")
    return normalizeShowTitle(folded).split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
        when (val normalized = word.replace(repeated, "$1")) {
            "tarak", "taraka" -> "tarak"
            "mehta", "mehata" -> "mehta"
            "chidiya", "cidiya", "ciriya" -> "chidiya"
            "ghar", "ghara" -> "ghar"
            else -> normalized
        }
    }
}

/** Returns null for non-matches; smaller scores are more relevant. */
internal class ShowTitleMatcher(query: String) {
    private val q = normalizeShowTitle(query)
    private val romanQuery = romanizeShowTitle(q)
    fun score(title: String): Int? {
        val t = normalizeShowTitle(title)
        if (q.isEmpty() || t.isEmpty()) return null
        if (t == q) return 0
        if (t.startsWith(q)) return 1
        if (t.contains(q)) return 2
        val tr = romanizeShowTitle(t)
        if (romanQuery.isEmpty() || tr.isEmpty()) return null
        if (tr == romanQuery) return 3
        if (tr.startsWith(romanQuery)) return 4
        if (tr.contains(romanQuery)) return 5
        // All query words must match a title word, preventing unrelated single-word results.
        val titleWords = tr.split(' ')
        return if (romanQuery.split(' ').all { part -> part.isNotEmpty() && titleWords.any { it.startsWith(part) } }) 6 else null
    }
}
internal fun showTitleScore(query: String, title: String): Int? = ShowTitleMatcher(query).score(title)
