package com.v2text.app

import com.v2text.app.cloud.InMemorySecretStore
import com.v2text.app.core.LanguageProfile
import com.v2text.app.core.Tone
import com.v2text.app.core.VoiceShortcut
import com.v2text.app.engine.SpeechEngine
import com.v2text.app.engine.Transcript
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

/** Vowen-style features through the real controller: shortcuts, Command Mode, AI tone polish, live prefix, routing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V3ControllerTest {
    private lateinit var app: V2TextApp
    private lateinit var server: MockWebServer
    private val heard = mutableListOf<Int>()

    private inner class Fake(var text: String) : SpeechEngine {
        override val id = "fake"; override val label = "fake"
        override suspend fun transcribe(audio: FloatArray, profile: LanguageProfile, hints: List<String>, context: String?): Transcript {
            heard += audio.size; return Transcript(text, id, "m", "en", 0.01)
        }
    }

    private fun speech(seconds: Double) = ShortArray((16000 * seconds).toInt()) { i ->
        val t = i / 16000.0; if (t in 0.2..(seconds - 0.2)) (6000 * sin(2 * PI * 220 * t)).toInt().toShort() else 0
    }

    private fun chat(content: String) = MockResponse().setBody(JSONObject().put("choices", JSONArray().put(JSONObject()
        .put("finish_reason", "stop").put("message", JSONObject().put("role", "assistant").put("content", content)))).toString())

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication() as V2TextApp
        app.secrets = InMemorySecretStore()
        app.db.clear()
        server = MockWebServer(); server.start()
        app.settings.apply {
            offlineOnly = true; cloudConsent = false; aiEnabled = false; insertMode = "auto"; retention = "never"
            shortcuts = emptyList(); toneOverrides = emptyMap(); defaultTone = Tone.FORMAL; cloudLanguages = emptySet(); language = "en-IN"
        }
    }

    @After fun down() { server.shutdown(); app.engineOverride = null }

    private fun enableAi() {
        app.settings.apply { offlineOnly = false; cloudConsent = true; aiEnabled = true; aiProvider = "CUSTOM"
            aiBase = server.url("/v1").toString().trimEnd('/'); aiModel = "test-model" }
        app.secrets.put("ai_CUSTOM", "k")
    }

    @Test fun voiceShortcutOpensTargetAndTypesNothing() = runTest {
        app.settings.shortcuts = listOf(VoiceShortcut("standup notes", VoiceShortcut.Kind.URL, "https://example.com/standup"))
        app.engineOverride = Fake("Standup notes.")
        val out = app.controller.process(speech(1.5), null, null)
        assertEquals("shortcut", out.status)
        val started = shadowOf(app).nextStartedActivity
        assertEquals("https://example.com/standup", started.dataString)
        assertNull(out.insert)
    }

    @Test fun ordinarySentenceIsNotAShortcut() = runTest {
        app.settings.shortcuts = listOf(VoiceShortcut("standup notes", VoiceShortcut.Kind.URL, "https://example.com"))
        app.engineOverride = Fake("Please share the standup notes with Ravi.")
        assertTrue(app.controller.process(speech(1.5), null, null).status != "shortcut")
    }

    @Test fun commandModeRewritesSelection() = runTest {
        enableAi()
        server.enqueue(chat("Thanks so much for the nudge! The pricing page goes live on Thursday."))
        app.engineOverride = Fake("make it friendlier")
        val out = app.controller.process(speech(1.5), null, null, selection = "thanks for the nudge. pricing page goes live thursday")
        assertEquals("Thanks so much for the nudge! The pricing page goes live on Thursday.", out.clean)
        val sent = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("messages").getJSONObject(1).getString("content")
        assertTrue(sent.contains("<instruction>\nMake it friendlier") && sent.contains("pricing page goes live thursday"))
    }

    @Test fun commandModeFailureLeavesSelectionAlone() = runTest {
        enableAi()
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":{"message":"boom"}}"""))
        app.engineOverride = Fake("make it shorter")
        val out = app.controller.process(speech(1.5), null, null, selection = "some selected text")
        assertEquals("stt_error", out.status)
        assertNull(out.insert)                       // nothing typed over the selection
        assertTrue(out.error!!.contains("selection left unchanged"))
    }

    @Test fun aiPolishKeepsFactsAndRecordsChange() = runTest {
        enableAi()
        server.enqueue(chat("Dear team, the tanker [[P0]] will reach the depot at [[P1]]."))
        app.engineOverride = Fake("um the tanker GJ 01 AB 1234 will reach the depot at 4 pm")
        val out = app.controller.process(speech(1.5), null, null)
        assertEquals("Dear team, the tanker GJ 01 AB 1234 will reach the depot at 4 pm.", out.clean)
        assertTrue(app.db.get(out.id)!!.changes!!.contains("ai_polish"))
    }

    @Test fun aiRejectedWhenItChangesNumbers() = runTest {
        enableAi()
        server.enqueue(chat("The tanker arrives at 6 pm."))
        app.engineOverride = Fake("the tanker arrives at 4 pm")
        val out = app.controller.process(speech(1.5), null, null)
        assertEquals("The tanker arrives at 4 pm.", out.clean)
        assertTrue(app.db.get(out.id)!!.error!!.contains("AI polish skipped"))
    }

    @Test fun offlineOnlyNeverCallsAi() = runTest {
        enableAi(); app.settings.offlineOnly = true
        app.engineOverride = Fake("hello there")
        app.controller.process(speech(1.5), null, null)
        assertEquals(0, server.requestCount)
    }

    @Test fun livePrefixTranscribesOnlyTheRest() = runTest {
        val fake = Fake("and the second part")
        app.engineOverride = fake
        val pcm = speech(6.0)
        val out = app.controller.process(pcm, null, null,
            live = DictationController.LivePrefix(16000 * 4, "Here is the first part", "fake"))
        assertEquals("Here is the first part and the second part.", out.clean)
        assertTrue("only the remaining ~2 s were sent, got ${heard.last()} samples", heard.last() <= 16000 * 2)
    }

    @Test fun cloudLanguageRouting() {
        app.engineOverride = null
        app.settings.apply { offlineOnly = false; cloudConsent = true; sttProvider = "GROQ"; cloudLanguages = setOf("gu"); engine = "whisper" }
        app.secrets.put("stt_GROQ", "k")
        assertEquals("cloud", app.engineFor("gu").id)
        assertEquals("whisper", app.engineFor("en-IN").id)
        app.settings.offlineOnly = true
        assertEquals("whisper", app.engineFor("gu").id)            // offline-only always wins
        app.settings.engine = "parakeet"
        assertEquals("whisper", app.engineFor("hi").id)            // Parakeet can't do Hindi
        app.settings.engine = "whisper"
    }
}
