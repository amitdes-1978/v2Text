package com.v2text.app.core

/** A timestamped piece of transcript (milliseconds from the start of the audio). */
data class Segment(val startMs: Long, val endMs: Long, val text: String) {
    fun shifted(byMs: Long) = copy(startMs = startMs + byMs, endMs = endMs + byMs)

    companion object {
        /** Parses the native "<t0_ms>\t<t1_ms>\t<text>\n" format. Blank segments are dropped. */
        fun parseTimed(raw: String): List<Segment> = raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t', limit = 3)
            if (parts.size < 3) return@mapNotNull null
            val text = parts[2].trim()
            val a = parts[0].trim().toLongOrNull(); val b = parts[1].trim().toLongOrNull()
            if (a == null || b == null || text.isEmpty()) null else Segment(a, maxOf(a, b), text)
        }.toList()
    }
}

/** Export formats for file / meeting transcripts (Vowen: TXT, Markdown, PDF, SRT, VTT). */
object Subtitles {
    private fun ts(ms: Long, sep: Char): String {
        val h = ms / 3_600_000; val m = ms / 60_000 % 60; val s = ms / 1000 % 60; val f = ms % 1000
        return "%02d:%02d:%02d%c%03d".format(h, m, s, sep, f)
    }

    private fun short(ms: Long): String {
        val h = ms / 3_600_000; val m = ms / 60_000 % 60; val s = ms / 1000 % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun srt(segs: List<Segment>): String = segs.mapIndexed { i, s ->
        "${i + 1}\n${ts(s.startMs, ',')} --> ${ts(s.endMs, ',')}\n${s.text}\n"
    }.joinToString("\n")

    fun vtt(segs: List<Segment>): String = "WEBVTT\n\n" + segs.joinToString("\n") { s ->
        "${ts(s.startMs, '.')} --> ${ts(s.endMs, '.')}\n${s.text}\n"
    }

    fun txt(segs: List<Segment>): String = segs.joinToString(" ") { it.text }.replace(Regex(" +"), " ").trim()

    fun markdown(title: String, segs: List<Segment>, summary: String? = null): String = buildString {
        append("# ").append(title).append("\n\n")
        if (!summary.isNullOrBlank()) append("## Summary\n\n").append(summary.trim()).append("\n\n")
        append("## Transcript\n\n")
        segs.forEach { append("**[").append(short(it.startMs)).append("]** ").append(it.text).append("\n\n") }
    }
}
