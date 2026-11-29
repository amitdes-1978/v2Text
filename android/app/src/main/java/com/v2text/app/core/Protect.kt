package com.v2text.app.core

/**
 * Keeps AI rewriting from changing facts. Before text is sent to an AI provider, protected values
 * (numbers, times, dates, amounts, vehicle registrations, emails, URLs, dictionary terms) are replaced
 * by placeholders like [[P0]]. The AI output is rejected if it invents placeholders or digits.
 */
object Protect {
    data class Masked(val text: String, val map: Map<String, String>)

    private val placeholder = Regex("""\[\[P\d+\]\]""")
    private val digit = Regex("""\d""")

    fun mask(text: String, terms: List<String> = emptyList()): Masked {
        val map = LinkedHashMap<String, String>()
        var t = text
        fun tokenFor(v: String): String { val k = "[[P${map.size}]]"; map[k] = v; return k }
        for (term in terms.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            t = Regex("""(?<!${TextProcessor.WORD})${Regex.escape(term)}(?!${TextProcessor.WORD})""", RegexOption.IGNORE_CASE)
                .replace(t) { tokenFor(it.value) }
        }
        // protect values outside existing placeholders
        val parts = Regex("""(\[\[P\d+\]\])""").split(t)
        val tokens = placeholder.findAll(t).map { it.value }.toList()
        val sb = StringBuilder()
        parts.forEachIndexed { i, part ->
            sb.append(TextProcessor.protectedRegex.replace(part) { tokenFor(it.value) })
            if (i < tokens.size) sb.append(tokens[i])
        }
        return Masked(sb.toString(), map)
    }

    fun unmask(text: String, map: Map<String, String>): String = map.entries.fold(text) { acc, (k, v) -> acc.replace(k, v) }

    /** Null if the AI output is acceptable, otherwise the reason it was rejected. */
    fun violation(aiOutput: String, masked: Masked): String? {
        val used = placeholder.findAll(aiOutput).map { it.value }.toSet()
        if (!masked.map.keys.containsAll(used)) return "AI invented a protected value"
        if (digit.containsMatchIn(placeholder.replace(aiOutput, ""))) return "AI changed or added a number"
        return null
    }

    fun patternsForCompatCheck() = listOf(placeholder.pattern, digit.pattern, """(\[\[P\d+\]\])""",
        """(?<!${TextProcessor.WORD})\QLNG\E(?!${TextProcessor.WORD})""")
}
