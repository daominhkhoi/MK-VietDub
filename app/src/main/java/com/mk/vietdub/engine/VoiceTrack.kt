package com.mk.vietdub.engine

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.floor

/**
 * Rãnh giọng đọc tiếng Việt dài bằng cả video, lưu tạm thành file PCM 16-bit mono
 * (file "thưa": chỗ không có giọng đọc không tốn dung lượng).
 */
class VoiceTrack(private val file: File, val sampleRate: Int, durationSec: Double) : Closeable {
    val totalSamples: Long = samplesFor(durationSec, sampleRate)
    private val raf = RandomAccessFile(file, "rw").apply { setLength(totalSamples * 2) }

    /** Ghi đoạn giọng đọc bắt đầu tại [startSec]. Trả về số giây thực sự đã ghi. */
    fun write(startSec: Double, samples: FloatArray): Double {
        val start = (startSec * sampleRate).toLong().coerceAtLeast(0)
        if (start >= totalSamples) return 0.0
        val n = minOf(samples.size.toLong(), totalSamples - start).toInt()
        val bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            val s = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
            bytes[2 * i] = (s and 0xFF).toByte()
            bytes[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
        }
        raf.seek(start * 2)
        raf.write(bytes)
        return n.toDouble() / sampleRate
    }

    override fun close() = raf.close()

    fun reader(): VoiceReader = VoiceReader(file, sampleRate, totalSamples)

    companion object {
        fun samplesFor(durationSec: Double, sampleRate: Int): Long = (durationSec * sampleRate).toLong() + 1
    }
}

/** Đọc rãnh giọng theo thời gian, có nội suy tuyến tính và bộ đệm theo khối. */
class VoiceReader(file: File, val sampleRate: Int, private val totalSamples: Long) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val blockSize = 65536
    private val block = ShortArray(blockSize)
    private val bytes = ByteArray(blockSize * 2)
    private var blockStart = -1L
    private var blockLen = 0

    fun sample(index: Long): Float {
        if (index < 0 || index >= totalSamples) return 0f
        if (blockStart < 0 || index < blockStart || index >= blockStart + blockLen) load(index)
        return block[(index - blockStart).toInt()] / 32768f
    }

    fun at(timeSec: Double): Float {
        val pos = timeSec * sampleRate
        val i = floor(pos).toLong()
        val frac = (pos - i).toFloat()
        val a = sample(i)
        val b = sample(i + 1)
        return a + (b - a) * frac
    }

    private fun load(index: Long) {
        blockStart = index
        blockLen = minOf(blockSize.toLong(), totalSamples - index).toInt()
        raf.seek(index * 2)
        raf.readFully(bytes, 0, blockLen * 2)
        for (i in 0 until blockLen) {
            block[i] = ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        }
    }

    override fun close() = raf.close()
}
