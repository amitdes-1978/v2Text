package com.v2text.app.core

/**
 * Voice shortcuts (Vowen: "say a phrase to open an app, a page or a folder").
 * A shortcut fires only when the whole utterance is the phrase (optionally with "open" in front),
 * so normal dictation that merely contains the words is never swallowed.
 */
data class VoiceShortcut(val phrase: String, val kind: Kind, val target: String, val enabled: Boolean = true) {
    enum class Kind { APP, URL }
}

object Shortcuts {
    private val nonWord = Regex("""[^\p{L}\p{M}\p{N}]+""")

    fun normalize(s: String): String = nonWord.replace(s.lowercase(), " ").trim()

    fun match(utterance: String, shortcuts: List<VoiceShortcut>): VoiceShortcut? {
        val u = normalize(utterance)
        if (u.isEmpty()) return null
        val withoutOpen = u.removePrefix("open ").removePrefix("launch ").removePrefix("go to ")
        return shortcuts.firstOrNull { it.enabled && normalize(it.phrase).let { p -> p.isNotEmpty() && (p == u || p == withoutOpen) } }
    }

    fun patternsForCompatCheck() = listOf(nonWord.pattern)
}
