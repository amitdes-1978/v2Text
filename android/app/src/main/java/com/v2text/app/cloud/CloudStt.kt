package com.v2text.app.cloud

import com.v2text.app.core.LanguageProfile
import com.v2text.app.core.LiveSegmenter
import com.v2text.app.core.Segment
import com.v2text.app.core.Wav
import com.v2text.app.engine.SpeechEngine
import com.v2text.app.engine.SttException
import com.v2text.app.engine.TimedEngine
import com.v2text.app.engine.Transcript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cloud speech providers that work with the user's own key (no v2Text server in between). */
enum class SttProvider(val label: String, val defaultBase: String, val defaultModel: String, val note: String) {
    GROQ("Groq", "https://api.groq.com/openai/v1", "whisper-large-v3-turbo",
        "Whisper Large v3 Turbo, very fast. Free tier with limits (check console.groq.com)."),
    SARVAM("Sarvam AI (Indian languages)", "https://api.sarvam.ai", "saarika:v2.5",
        "Built for Indian languages incl. Hindi, Gujarati and code-mixed speech. Check docs.sarvam.ai for the current model name."),
    OPENAI("OpenAI", "https://api.openai.com/v1", "whisper-1", "Paid per minute."),
    CUSTOM("Custom (OpenAI-compatible)", "", "", "Any service with an OpenAI-style /audio/transcriptions endpoint.");

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: GROQ }
}

data class SttConfig(val provider: SttProvider, val baseUrl: String, val model: String, val key: String)

/**
 * Cloud transcription with the user's own key. Audio leaves the phone ONLY through this class, and
 * only when the user has switched it on and agreed. Long audio is split at pauses into ≤ 25 s pieces
 * (some providers reject longer synchronous requests).
 */
class CloudSttEngine(private val config: () -> SttConfig?) : SpeechEngine, TimedEngine {
    override val id = "cloud"
    override val label = "Cloud speech (your key)"

    private fun cfg(): SttConfig = config()?.takeIf { it.key.isNotBlank() && it.baseUrl.isNotBlank() && it.model.isNotBlank() }
        ?: throw SttException("Cloud speech isn't set up: add your provider, model and API key in Settings → Cloud & AI.",
            SttException.Kind.MODEL_MISSING)

    /** One request for ≤ 25 s of audio. */
    fun transcribeChunk(c: SttConfig, pcm: ShortArray, profile: LanguageProfile, prompt: String?): String {
        val wav = Wav.encode(pcm, 16000)
        try {
            return when (c.provider) {
                SttProvider.SARVAM -> {
                    val parts = mutableListOf(Http.Part("file", fileName = "audio.wav", bytes = wav, mime = "audio/wav"),
                        Http.Part("model", c.model))
                    parts += Http.Part("language_code", if (profile.whisperLanguage == null) "unknown" else profile.androidLocale)
                    Http.multipart("${c.baseUrl.trimEnd('/')}/speech-to-text", mapOf("api-subscription-key" to c.key), parts)
                        .optString("transcript")
                }
                else -> {
                    val parts = mutableListOf(Http.Part("file", fileName = "audio.wav", bytes = wav, mime = "audio/wav"),
                        Http.Part("model", c.model), Http.Part("response_format", "json"))
                    profile.whisperLanguage?.let { parts += Http.Part("language", it) }
                    if (!prompt.isNullOrBlank()) parts += Http.Part("prompt", prompt.takeLast(400))
                    Http.multipart("${c.baseUrl.trimEnd('/')}/audio/transcriptions", mapOf("Authorization" to "Bearer ${c.key}"), parts)
                        .optString("text")
                }
            }.trim()
        } catch (e: CloudException) {
            val hint = when (e.code) { 401, 403 -> " (check the API key)"; 404 -> " (check the base URL / model)"; 429 -> " (rate or free-tier limit reached)"; else -> "" }
            throw SttException("${c.provider.label}: ${e.message}$hint", SttException.Kind.FAILED)
        } catch (e: java.io.IOException) {
            throw SttException("${c.provider.label}: no connection (${e.javaClass.simpleName}). Your recording is saved; tap Retry later.",
                SttException.Kind.FAILED)
        }
    }

    override suspend fun transcribeTimed(audio: FloatArray, profile: LanguageProfile, hints: List<String>, context: String?): List<Segment> =
        withContext(Dispatchers.IO) {
            val c = cfg()
            val pcm = Wav.toPcm(audio)
            val seg = LiveSegmenter(maxChunkMs = 25_000, minChunkMs = 8_000)
            val out = mutableListOf<Segment>()
            var from = 0
            var prompt = listOfNotNull(hints.takeIf { it.isNotEmpty() }?.joinToString(", "), context).joinToString(". ")
            while (from < pcm.size) {
                val cut = if (pcm.size - from > 16000 * 25) seg.nextCut(pcm, from) ?: (from + 16000 * 25) else pcm.size
                val text = transcribeChunk(c, pcm.copyOfRange(from, cut), profile, prompt)
                if (text.isNotBlank()) {
                    out += Segment(from / 16L, cut / 16L, text)
                    prompt = text.takeLast(200)
                }
                from = cut
            }
            out
        }

    override suspend fun transcribe(audio: FloatArray, profile: LanguageProfile, hints: List<String>, context: String?): Transcript {
        val t0 = System.nanoTime()
        val c = cfg()
        val segs = transcribeTimed(audio, profile, hints, context)
        return Transcript(segs.joinToString(" ") { it.text }, id, "${c.provider.name.lowercase()}:${c.model}",
            profile.whisperLanguage, (System.nanoTime() - t0) / 1e9)
    }

    /** "Test connection": sends 1 s of silence; success means key, URL and model were accepted. */
    suspend fun test(c: SttConfig): String = withContext(Dispatchers.IO) {
        transcribeChunk(c, ShortArray(16000), com.v2text.app.core.Languages.get("en-IN"), null)
        "Connected to ${c.provider.label} (${c.model})."
    }
}
