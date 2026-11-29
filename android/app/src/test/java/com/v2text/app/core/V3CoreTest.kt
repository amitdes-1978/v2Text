package com.v2text.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class V3CoreTest {
    // ---- segments & exports
    @Test fun parsesNativeTimedOutput() {
        val s = Segment.parseTimed("0\t2500\t Hello there.\n2500\t4100\tSecond line\n\n5000\t5100\t  \n")
        assertEquals(listOf(Segment(0, 2500, "Hello there."), Segment(2500, 4100, "Second line")), s)
    }

    @Test fun srtVttTxtMarkdown() {
        val segs = listOf(Segment(0, 1500, "Hi."), Segment(3_661_005, 3_662_000, "Bye."))
        assertEquals("1\n00:00:00,000 --> 00:00:01,500\nHi.\n\n2\n01:01:01,005 --> 01:01:02,000\nBye.\n", Subtitles.srt(segs))
        assertTrue(Subtitles.vtt(segs).startsWith("WEBVTT\n\n00:00:00.000 --> 00:00:01.500\nHi.\n"))
        assertEquals("Hi. Bye.", Subtitles.txt(segs))
        val md = Subtitles.markdown("Call", segs, "Short summary")
        assertTrue(md.contains("## Summary\n\nShort summary") && md.contains("**[1:01:01]** Bye."))
    }

    // ---- tones
    @Test fun toneByApp() {
        assertEquals(Tone.CASUAL, Tone.forApp("com.whatsapp", emptyMap()))
        assertEquals(Tone.FORMAL, Tone.forApp("com.google.android.gm.gmail", emptyMap()))
        assertEquals(Tone.RAW, Tone.forApp("com.termux", emptyMap()))
        assertEquals(Tone.FORMAL, Tone.forApp("com.whatsapp", mapOf("com.whatsapp" to Tone.FORMAL)))
        assertEquals(Tone.FORMAL, Tone.forApp(null, emptyMap()))
    }

    @Test fun ruleTones() {
        assertEquals("See you at 5", ToneRules.apply("See you at 5.", Tone.CASUAL, "x"))
        assertEquals("Done. See you.", ToneRules.apply("Done. See you.", Tone.CASUAL, "x"))   // multi-sentence kept
        assertEquals("Please review the report.", ToneRules.apply("Please review the report", Tone.FORMAL, "x"))
        assertEquals("git status", ToneRules.apply("Git status.", Tone.RAW, "git status"))
    }

    // ---- protection for AI
    @Test fun maskAndValidate() {
        val m = Protect.mask("Truck GJ 01 AB 1234 reaches LNG depot at 4 pm with 2,500 litres", listOf("LNG"))
        assertTrue("GJ 01 AB 1234" !in m.text && "LNG" !in m.text && "4 pm" !in m.text && "2,500" !in m.text)
        val good = m.text.replace("reaches", "will reach")
        assertNull(Protect.violation(good, m))
        assertEquals("Truck GJ 01 AB 1234 will reach LNG depot at 4 pm with 2,500 litres", Protect.unmask(good, m.map))
        assertNotNull(Protect.violation(m.text + " by 6 pm", m))       // invented number
        assertNotNull(Protect.violation(m.text + " [[P99]]", m))       // invented placeholder
    }

    // ---- live segmentation
    private fun tone(ms: Int) = ShortArray(16 * ms) { i -> (6000 * sin(2 * PI * 220 * i / 16000)).toInt().toShort() }
    private fun silence(ms: Int) = ShortArray(16 * ms)

    @Test fun cutsInsidePauseAfterMinimumSpeech() {
        val a = tone(3000) + silence(800) + tone(1000)
        val cut = LiveSegmenter().nextCut(a, 0)!!
        assertTrue("cut $cut must be inside the pause", cut in 48000 until 48000 + 12800)
    }

    @Test fun noCutForShortOrUnpausedAudio() {
        assertNull(LiveSegmenter().nextCut(tone(2000), 0))
        assertNull(LiveSegmenter().nextCut(tone(10000), 0))
        assertNull(LiveSegmenter().nextCut(silence(400) + tone(1000) + silence(800), 0))   // < 2.5 s of audio before pause
    }

    @Test fun forcedCutForVeryLongSpeech() {
        val cut = LiveSegmenter().nextCut(tone(26000), 0)!!
        assertTrue(cut in 16 * 23000..16 * 24000)
    }

    @Test fun cutRelativeToPreviousCut() {
        val a = tone(3000) + silence(800) + tone(3000) + silence(800) + tone(500)
        val first = LiveSegmenter().nextCut(a, 0)!!
        val second = LiveSegmenter().nextCut(a, first)!!
        assertTrue(second > 16 * (3000 + 800 + 3000) - 1)
    }

    // ---- voice shortcuts
    @Test fun shortcutsMatchWholeUtteranceOnly() {
        val list = listOf(VoiceShortcut("standup notes", VoiceShortcut.Kind.URL, "https://example.com/notes"),
            VoiceShortcut("WhatsApp", VoiceShortcut.Kind.APP, "com.whatsapp"),
            VoiceShortcut("disabled one", VoiceShortcut.Kind.APP, "x", enabled = false))
        assertEquals("standup notes", Shortcuts.match("Standup notes.", list)?.phrase)
        assertEquals("WhatsApp", Shortcuts.match("Open WhatsApp", list)?.phrase)
        assertNull(Shortcuts.match("please send the standup notes to Ravi", list))
        assertNull(Shortcuts.match("disabled one", list))
    }
}
