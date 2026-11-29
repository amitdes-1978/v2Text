package com.v2text.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** Long recording (meetings) streamed straight to a [PcmFile]: memory stays flat however long it runs. */
class StreamRecorder(private val out: PcmFile) {
    @Volatile var running = false; private set
    @Volatile var level = 0f; private set
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        val sr = 16000
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // VOICE_RECOGNITION: unprocessed; MIC would apply call-style processing tuned for one close speaker.
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sr, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, sr))
        check(r.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be opened" }
        running = true
        r.startRecording()
        thread = Thread({
            val buf = ShortArray(sr / 2)   // 0.5 s per write
            try {
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n > 0) {
                        out.append(buf, n)
                        var e = 0.0; for (i in 0 until n) e += buf[i] * buf[i].toDouble()
                        level = (Math.sqrt(e / n) / 32768.0).toFloat()
                    }
                }
            } finally { r.stop(); r.release() }
        }, "v2text-meeting").apply { start() }
    }

    fun stop() { running = false; thread?.join(2000); thread = null; level = 0f }
}
