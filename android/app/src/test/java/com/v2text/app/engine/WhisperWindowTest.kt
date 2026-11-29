package com.v2text.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperWindowTest {
    @Test fun encoderWindowFollowsAudioLength() {
        assertEquals(256, WhisperEngine.audioCtxFor(16000 * 1))        // 1 s → minimum window
        assertEquals(378, WhisperEngine.audioCtxFor(16000 * 5))        // 5 s → 250 frames + 128 margin
        assertEquals(678, WhisperEngine.audioCtxFor(16000 * 11))       // 11 s
        assertEquals(0, WhisperEngine.audioCtxFor(16000 * 26))         // near 30 s → full window
        assertEquals(0, WhisperEngine.audioCtxFor(16000 * 60))
    }
}
