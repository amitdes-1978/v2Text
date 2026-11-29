package com.v2text.app.core

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Decides where to cut a recording that is still in progress, so finished phrases can be
 * transcribed while the user keeps talking ("you see your words as you talk") and only the last
 * phrase is left to process when they stop.
 *
 * A cut is made in the middle of a pause of at least [pauseMs], once at least [minChunkMs] of audio
 * has accumulated since the previous cut. If nobody pauses, a cut is forced at [maxChunkMs] at the
 * quietest frame in the last second, so no chunk exceeds Whisper's 30 s window.
 */
class LiveSegmenter(
    private val sr: Int = 16000,
    private val pauseMs: Int = 600,
    private val minChunkMs: Int = 2500,
    private val maxChunkMs: Int = 24000,
) {
    private val frame = sr / 50 // 20 ms

    /** Next cut position (sample index, > [from]) within audio[from until end], or null if not yet. */
    fun nextCut(audio: ShortArray, from: Int, end: Int = audio.size): Int? {
        val len = end - from
        if (len < sr * minChunkMs / 1000) return null
        val frames = len / frame
        val db = DoubleArray(frames) { f ->
            var e = 0.0
            val s = from + f * frame
            for (i in s until s + frame) { val v = audio[i] / 32768.0; e += v * v }
            20 * log10(sqrt(e / frame).coerceAtLeast(1e-9))
        }
        val floor = db.sorted()[(frames - 1) / 10]
        val thr = maxOf(AudioDiagnostics.MIN_SPEECH_DBFS, minOf(floor + 10, -45.0))
        val needed = pauseMs / 20
        val minFrames = minChunkMs / 20
        var run = 0
        for (f in 0 until frames) {
            if (db[f] <= thr) run++ else run = 0
            // the pause must start after at least minChunkMs of audio since the last cut
            if (run >= needed && f + 1 - run >= minFrames) {
                val mid = f - run / 2
                return from + mid * frame
            }
        }
        val maxFrames = maxChunkMs / 20
        if (frames >= maxFrames) {
            val lo = maxFrames - 50
            val quietest = (lo until maxFrames).minByOrNull { db[it] } ?: maxFrames
            return from + quietest * frame
        }
        return null
    }
}
