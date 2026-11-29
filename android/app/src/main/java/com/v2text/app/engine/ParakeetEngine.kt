package com.v2text.app.engine

import com.v2text.app.core.LanguageProfile
import com.v2text.app.core.Segment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

/** JNI entry points in src/main/cpp/v2text_parakeet_jni.c (same native library as Whisper). */
object ParakeetNative {
    @JvmStatic external fun initContext(path: String): Long
    @JvmStatic external fun freeContext(ptr: Long)
    @JvmStatic external fun transcribe(ptr: Long, threads: Int, audio: FloatArray): ByteArray?
}

/**
 * NVIDIA Parakeet TDT v3 on-device: very fast, punctuated output for English and 24 European
 * languages. It does NOT support Hindi or Gujarati; the app routes those to Whisper.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ParakeetEngine(private val modelFile: () -> File?, private val threads: () -> Int) : SpeechEngine, TimedEngine {
    override val id = "parakeet"
    override val label = "Parakeet (NVIDIA, on-device, English + European)"

    private val thread = Dispatchers.IO.limitedParallelism(1)
    private var ptr = 0L
    private var loaded: String? = null

    private fun ensureLoaded(): String {
        WhisperNative.unavailableReason?.let { throw SttException(it, SttException.Kind.UNSUPPORTED_DEVICE) }
        val f = modelFile()?.takeIf { it.exists() } ?: throw SttException(
            "No Parakeet model installed. Speech engine → Parakeet → Download.", SttException.Kind.MODEL_MISSING)
        if (ptr != 0L && loaded == f.absolutePath) return f.name
        release()
        val p = ParakeetNative.initContext(f.absolutePath)
        if (p == 0L) throw SttException("${f.name} could not be loaded as a Parakeet model.", SttException.Kind.MODEL_MISSING)
        ptr = p; loaded = f.absolutePath
        return f.name
    }

    override suspend fun warmUp() { withContext(thread) { ensureLoaded() } }

    override suspend fun transcribeTimed(audio: FloatArray, profile: LanguageProfile, hints: List<String>, context: String?): List<Segment> =
        withContext(thread) {
            if (profile.code in UNSUPPORTED) throw SttException(
                "Parakeet doesn't support ${profile.label}. Choose Whisper or cloud speech for this language.",
                SttException.Kind.LANGUAGE_UNAVAILABLE)
            ensureLoaded()
            val bytes = ParakeetNative.transcribe(ptr, threads(), audio)
                ?: throw SttException("Parakeet failed to decode this recording.", SttException.Kind.FAILED)
            Segment.parseTimed(String(bytes, Charsets.UTF_8))
        }

    override suspend fun transcribe(audio: FloatArray, profile: LanguageProfile, hints: List<String>, context: String?): Transcript {
        val t0 = System.nanoTime()
        val segs = transcribeTimed(audio, profile, hints, context)
        return Transcript(segs.joinToString(" ") { it.text }.trim(), id, loaded?.let { File(it).name } ?: "?", null,
            (System.nanoTime() - t0) / 1e9)
    }

    override fun release() { if (ptr != 0L) { ParakeetNative.freeContext(ptr); ptr = 0L; loaded = null } }

    companion object { val UNSUPPORTED = setOf("hi", "gu", "hinglish") }
}
