package com.v2text.app.engine

import com.v2text.app.audio.PcmFile
import com.v2text.app.core.AudioDiagnostics
import com.v2text.app.core.AudioPrep
import com.v2text.app.core.LanguageProfile
import com.v2text.app.core.LiveSegmenter
import com.v2text.app.core.Segment
import com.v2text.app.core.TranscriptFilter
import com.v2text.app.core.Wav

/**
 * Transcribes long audio (files, meetings) in ≤ 28 s pieces cut at pauses, with timestamps.
 * Each piece's text is passed as context to the next, so sentences and names carry over.
 */
class ChunkTranscriber(private val engine: SpeechEngine, private val profile: LanguageProfile,
                       private val hints: List<String>, private val boost: Boolean) {
    private val segmenter = LiveSegmenter(minChunkMs = 8_000, maxChunkMs = 28_000)
    private var context: String? = null

    /** Transcribe [from, to) of [pcm]; returns the new segments and the sample where it stopped. */
    suspend fun run(pcm: PcmFile, from: Int, to: Int, final: Boolean, onSegments: (List<Segment>) -> Unit,
                    cancelled: () -> Boolean = { false }): Int {
        var pos = from
        while (pos < to && !cancelled()) {
            val window = pcm.read(pos, minOf(to, pos + 16000 * 30))
            val cut = if (to - pos <= 16000 * 28) { if (final) window.size else segmenter.nextCut(window, 0) ?: break }
                else segmenter.nextCut(window, 0) ?: window.size.coerceAtMost(16000 * 28)
            val chunk = Wav.toFloat(window.copyOfRange(0, cut))
            if (AudioDiagnostics.analyze(chunk).speechDetected) {
                val audio = if (boost) AudioPrep.normalize(chunk).audio else chunk
                val offsetMs = pos / 16L
                val segs = if (engine is TimedEngine) engine.transcribeTimed(audio, profile, hints, context)
                    else listOf(Segment(0, cut / 16L, engine.transcribe(audio, profile, hints, context).text))
                val clean = segs.map { it.copy(text = TranscriptFilter.clean(it.text).text) }.filter { it.text.isNotBlank() }
                    .map { it.shifted(offsetMs) }
                if (clean.isNotEmpty()) { context = clean.joinToString(" ") { it.text }.takeLast(200); onSegments(clean) }
            }
            pos += cut
        }
        return pos
    }
}
