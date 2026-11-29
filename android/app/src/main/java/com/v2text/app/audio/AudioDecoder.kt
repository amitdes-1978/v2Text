package com.v2text.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.v2text.app.core.Wav
import java.nio.ByteOrder

/**
 * Decodes any audio/video file Android can play (MP3, M4A, WAV, OGG, FLAC, MP4, MOV, WebM, …) to
 * 16 kHz mono PCM, streamed into a [PcmFile] so hours of audio don't need hours of RAM.
 */
object AudioDecoder {
    fun decode(context: Context, uri: Uri, out: PcmFile, onProgress: (Float) -> Unit, cancelled: () -> Boolean) {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        try {
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("This file has no audio track.")
            ex.selectTrack(track)
            val inFmt = ex.getTrackFormat(track)
            val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
            val durUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else -1L
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inFmt, null, null, 0)
            codec.start()
            var rate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            val info = MediaCodec.BufferInfo()
            var inputDone = false; var outputDone = false
            try {
                while (!outputDone) {
                    if (cancelled()) throw InterruptedException("cancelled")
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val mono: FloatArray = if (floatPcm) {
                                val fb = buf.asFloatBuffer(); val frames = fb.remaining() / channels
                                FloatArray(frames) { f -> var acc = 0f; for (c in 0 until channels) acc += fb.get(f * channels + c); acc / channels }
                            } else {
                                val sb = buf.asShortBuffer(); val frames = sb.remaining() / channels
                                FloatArray(frames) { f -> var acc = 0f; for (c in 0 until channels) acc += sb.get(f * channels + c) / 32768f; acc / channels }
                            }
                            if (mono.isNotEmpty()) out.append(Wav.toPcm(Wav.resample(mono, rate, 16000)))
                            codec.releaseOutputBuffer(o, false)
                            if (durUs > 0) onProgress((info.presentationTimeUs.toFloat() / durUs).coerceIn(0f, 1f))
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally { codec.stop(); codec.release() }
        } finally { ex.release() }
    }
}
