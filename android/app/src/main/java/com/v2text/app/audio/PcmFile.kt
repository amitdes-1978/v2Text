package com.v2text.app.audio

import java.io.File
import java.io.RandomAccessFile

/** 16 kHz mono 16-bit PCM on disk, for long audio (meetings, imported files) without holding it in RAM. */
class PcmFile(val file: File) {
    val samples: Int get() = (file.length() / 2).toInt()

    fun append(pcm: ShortArray, n: Int = pcm.size) {
        val b = ByteArray(n * 2)
        for (i in 0 until n) { b[2 * i] = (pcm[i].toInt() and 0xff).toByte(); b[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
        file.appendBytes(b)
    }

    fun read(from: Int, to: Int): ShortArray {
        val end = minOf(to, samples); if (from >= end) return ShortArray(0)
        val b = ByteArray((end - from) * 2)
        RandomAccessFile(file, "r").use { it.seek(from * 2L); it.readFully(b) }
        return ShortArray(end - from) { ((b[2 * it].toInt() and 0xff) or (b[2 * it + 1].toInt() shl 8)).toShort() }
    }
}
