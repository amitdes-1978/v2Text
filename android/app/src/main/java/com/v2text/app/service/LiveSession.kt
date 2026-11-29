package com.v2text.app.service

import com.v2text.app.DictationController
import com.v2text.app.V2TextApp
import com.v2text.app.audio.Recorder
import com.v2text.app.core.AudioDiagnostics
import com.v2text.app.core.AudioPrep
import com.v2text.app.core.Languages
import com.v2text.app.core.LiveSegmenter
import com.v2text.app.core.TranscriptFilter
import com.v2text.app.core.Wav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "You see your words as you talk": while recording, finished phrases (cut at natural pauses) are
 * transcribed in the background and shown live. When the user stops, only the last phrase is left to
 * recognise, which also cuts the waiting time for long dictation.
 *
 * Safe by design: if any live chunk fails, the session reports no prefix and the controller simply
 * transcribes the whole recording as before. No words can be lost.
 */
class LiveSession(private val app: V2TextApp, private val rec: Recorder, private val onText: (String) -> Unit) {
    private val segmenter = LiveSegmenter()
    @Volatile private var stopping = false
    @Volatile private var failed = false
    private var cut = 0
    private val texts = mutableListOf<String>()
    private var engineId: String? = null
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        val engine = app.engineFor(app.settings.language)
        if (engine.id == "android") return          // the system recognizer can't be fed chunk by chunk reliably
        engineId = engine.id
        val s = app.settings
        val profile = Languages.get(s.language)
        val hints = s.dictionary.map { it.term }
        job = scope.launch(Dispatchers.Default) {
            while (!stopping) {
                delay(350)
                val size = rec.capturedSize()
                if (size - cut < Recorder.SR * 2) continue
                val window = rec.copyRange(cut, size)
                val c = segmenter.nextCut(window, 0) ?: continue
                val chunk = Wav.toFloat(window.copyOfRange(0, c))
                if (AudioDiagnostics.analyze(chunk, Recorder.SR).speechDetected) {
                    val trimmed = AudioPrep.trimSilence(chunk, Recorder.SR)
                    val audio = if (s.boostQuiet) AudioPrep.normalize(trimmed).audio else trimmed
                    val text = try {
                        engine.transcribe(audio, profile, hints, texts.joinToString(" ").takeLast(160).ifBlank { null }).text
                    } catch (e: Throwable) {
                        failed = true; break
                    }
                    if (text.isNotBlank()) {
                        texts += text.trim()
                        onText(TranscriptFilter.clean(texts.joinToString(" ")).text)
                    }
                }
                cut += c
            }
        }
    }

    /** Stop live work (after the chunk in progress) and return what was already transcribed. */
    suspend fun finish(): DictationController.LivePrefix? {
        stopping = true
        job?.join()
        val id = engineId ?: return null
        return if (!failed && cut > 0) DictationController.LivePrefix(cut, texts.joinToString(" "), id) else null
    }

    fun cancel() { stopping = true; job?.cancel() }
}
