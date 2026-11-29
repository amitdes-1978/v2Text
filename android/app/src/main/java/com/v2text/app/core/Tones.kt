package com.v2text.app.core

/**
 * Per-app tone (Vowen: Formal / Casual / Raw). Applied after the rule-based formatter.
 * Without an AI key the tone is applied with rules; with one, the AI rewrite follows [aiInstruction].
 */
enum class Tone(val label: String, val aiInstruction: String) {
    FORMAL("Formal", "Professional tone with complete sentences, correct capitalisation and punctuation, suitable for " +
        "email and documents. Do not add greetings or sign-offs that were not spoken."),
    CASUAL("Casual", "Friendly, conversational chat-message tone. Keep contractions. Light punctuation; no full stop at " +
        "the end of a single short message."),
    RAW("Raw", "Keep the wording exactly as spoken. Only fix obvious recognition spacing. No rephrasing, no added " +
        "punctuation (this text goes into a terminal or code editor).");

    companion object {
        fun of(name: String?): Tone = entries.firstOrNull { it.name == name } ?: FORMAL

        /** Default tone by app (package name contains). Users can override per app. */
        val DEFAULTS: List<Pair<String, Tone>> = listOf(
            "whatsapp" to CASUAL, "telegram" to CASUAL, "messag" to CASUAL, "instagram" to CASUAL, "snapchat" to CASUAL,
            "slack" to CASUAL, "discord" to CASUAL, "teams" to CASUAL, "signal" to CASUAL,
            "gmail" to FORMAL, "outlook" to FORMAL, "email" to FORMAL, "mail" to FORMAL, "docs" to FORMAL,
            "office" to FORMAL, "notes" to FORMAL, "keep" to FORMAL, "linkedin" to FORMAL,
            "termux" to RAW, "terminal" to RAW, "code" to RAW, "ssh" to RAW,
        )

        fun forApp(pkg: String?, overrides: Map<String, Tone>, fallback: Tone = FORMAL): Tone {
            if (pkg.isNullOrEmpty()) return fallback
            overrides[pkg]?.let { return it }
            val p = pkg.lowercase()
            return DEFAULTS.firstOrNull { p.contains(it.first) }?.second ?: fallback
        }
    }
}

object ToneRules {
    private val sentenceEnd = Regex("""[.!?]""")

    /**
     * Rule-based tone, applied to already-formatted text.
     *  - FORMAL: make sure the text ends with sentence punctuation.
     *  - CASUAL: drop the full stop at the end of a single-sentence message.
     *  - RAW: return the verbatim transcript with only fillers and stutters removed (no casing/punctuation edits).
     */
    fun apply(clean: String, tone: Tone, rawFallback: String): String = when (tone) {
        Tone.FORMAL -> if (clean.isNotEmpty() && clean.last().isLetterOrDigit()) "$clean." else clean
        Tone.CASUAL -> {
            val singleSentence = sentenceEnd.findAll(clean.dropLast(1)).none() && '\n' !in clean
            if (singleSentence && clean.endsWith('.') && !clean.endsWith("...")) clean.dropLast(1) else clean
        }
        Tone.RAW -> rawFallback
    }

    fun patternsForCompatCheck() = listOf(sentenceEnd.pattern)
}
