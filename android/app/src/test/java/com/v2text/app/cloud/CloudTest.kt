package com.v2text.app.cloud

import com.v2text.app.core.Languages
import com.v2text.app.core.Tone
import com.v2text.app.engine.SttException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CloudTest {
    private lateinit var server: MockWebServer
    private val base get() = server.url("/v1").toString().trimEnd('/')
    private fun speech(seconds: Double) = FloatArray((16000 * seconds).toInt()) { (0.2 * sin(2 * PI * 220 * it / 16000)).toFloat() }

    @Before fun up() { server = MockWebServer(); server.start() }
    @After fun down() { server.shutdown() }

    // ---------------- speech-to-text
    @Test fun openAiCompatibleTranscriptionRequest() = runTest {
        server.enqueue(MockResponse().setBody("""{"text":" Hello from Groq. "}"""))
        val eng = CloudSttEngine { SttConfig(SttProvider.GROQ, base, "whisper-large-v3-turbo", "gsk_test") }
        val t = eng.transcribe(speech(2.0), Languages.get("hi"), listOf("LNG"), "earlier text")
        assertEquals("Hello from Groq.", t.text)
        val req = server.takeRequest()
        assertEquals("/v1/audio/transcriptions", req.path)
        assertEquals("Bearer gsk_test", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type")!!.startsWith("multipart/form-data; boundary="))
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"model\"\r\n\r\nwhisper-large-v3-turbo"))
        assertTrue(body.contains("name=\"language\"\r\n\r\nhi"))
        assertTrue(body.contains("name=\"prompt\"\r\n\r\nLNG. earlier text"))
        assertTrue(body.contains("filename=\"audio.wav\"\r\nContent-Type: audio/wav") && body.contains("RIFF"))
    }

    @Test fun sarvamRequestUsesSubscriptionKeyAndLocale() = runTest {
        server.enqueue(MockResponse().setBody("""{"request_id":"r1","transcript":"કાલે ટેન્કર આવશે","language_code":"gu-IN"}"""))
        val eng = CloudSttEngine { SttConfig(SttProvider.SARVAM, base, "saarika:v2.5", "sk_test") }
        assertEquals("કાલે ટેન્કર આવશે", eng.transcribe(speech(1.0), Languages.get("gu"), emptyList(), null).text)
        val req = server.takeRequest()
        assertEquals("/v1/speech-to-text", req.path)
        assertEquals("sk_test", req.getHeader("api-subscription-key"))
        assertNull(req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"language_code\"\r\n\r\ngu-IN") && body.contains("name=\"model\"\r\n\r\nsaarika:v2.5"))
    }

    @Test fun longAudioIsSplitIntoChunks() = runTest {
        repeat(3) { server.enqueue(MockResponse().setBody("""{"text":"part $it"}""")) }
        val eng = CloudSttEngine { SttConfig(SttProvider.GROQ, base, "m", "k") }
        val segs = eng.transcribeTimed(speech(60.0), Languages.get("en-IN"), emptyList(), null)
        assertEquals(3, server.requestCount)
        assertEquals(listOf("part 0", "part 1", "part 2"), segs.map { it.text })
        assertTrue(segs.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
    }

    @Test fun serverErrorsAreReadable() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid API Key"}}"""))
        val eng = CloudSttEngine { SttConfig(SttProvider.GROQ, base, "m", "bad") }
        val e = runCatching { eng.transcribe(speech(1.0), Languages.get("en-IN"), emptyList(), null) }.exceptionOrNull()
        assertTrue("got: $e", e is SttException && e.message!!.contains("Invalid API Key") && e.message!!.contains("check the API key"))
    }

    @Test fun notConfiguredIsAClearError() = runTest {
        val e = runCatching { CloudSttEngine { null }.transcribe(speech(1.0), Languages.get("en-IN"), emptyList(), null) }.exceptionOrNull()
        assertTrue(e is SttException && e.message!!.contains("Settings"))
    }

    // ---------------- AI
    private fun ai() = AiFormatter { AiConfig(AiProvider.GROQ, base, "llama-test", "k") }
    private fun chat(content: String) = MockResponse().setBody(
        JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("finish_reason", "stop")
            .put("message", JSONObject().put("role", "assistant").put("content", content)))).toString())

    @Test fun polishMasksFactsAndRestoresThem() = runTest {
        server.enqueue(chat("Hi Ravi, the tanker [[P0]] arrives at [[P1]]."))
        val r = ai().polish("hi ravi the tanker GJ 01 AB 1234 arrives at 4 pm", Tone.FORMAL, "Gmail", emptyList())
        assertEquals("Hi Ravi, the tanker GJ 01 AB 1234 arrives at 4 pm.", r.text)
        val req = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("llama-test", req.getString("model"))
        val user = req.getJSONArray("messages").getJSONObject(1).getString("content")
        assertTrue("facts must not be sent in clear", "GJ 01 AB 1234" !in user && "4 pm" !in user && "[[P0]]" in user)
    }

    @Test fun polishRejectsChangedNumbers() = runTest {
        server.enqueue(chat("The tanker arrives at 5 pm."))
        val r = ai().polish("the tanker arrives at 4 pm", Tone.CASUAL, null, emptyList())
        assertNull(r.text)
        assertTrue(r.note!!.contains("rejected"))
    }

    @Test fun rawToneNeverCallsAi() = runTest {
        assertNull(ai().polish("git status", Tone.RAW, null, emptyList()).text)
        assertEquals(0, server.requestCount)
    }

    @Test fun commandModeAndModelList() = runTest {
        server.enqueue(chat("Thanks so much for the nudge!"))
        assertEquals("Thanks so much for the nudge!", ai().command("make it friendlier", "thanks for the nudge").text)
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"models/gemini-x"},{"id":"llama-a"}]}"""))
        assertEquals(listOf("gemini-x", "llama-a"), ai().models(AiConfig(AiProvider.GEMINI, base, "", "k")))
    }

    @Test fun aiFailureReturnsNoteNotException() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Rate limit"}}"""))
        val r = ai().command("shorter", "some text")
        assertNull(r.text)
        assertTrue(r.note!!.contains("Rate limit"))
    }

    @Test fun localProvidersNeedNoKey() {
        assertTrue(AiFormatter { AiConfig(AiProvider.OLLAMA, "http://x:11434/v1", "llama3", "") }.configured() != null)
        assertNull(AiFormatter { AiConfig(AiProvider.GROQ, "https://x", "m", "") }.configured())
    }

    @Test fun secretStoreRoundTrip() {
        val s = InMemorySecretStore()
        s.put("groq", "k1"); assertEquals("k1", s.get("groq"))
        s.put("groq", ""); assertNull(s.get("groq"))
    }
}
