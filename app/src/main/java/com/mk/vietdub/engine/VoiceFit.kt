package com.mk.vietdub.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Quy tắc đặt giọng thuyết minh lên dòng thời gian của video:
 * - Câu tiếng Việt bắt đầu đúng lúc câu gốc bắt đầu, trừ khi câu trước còn đang đọc
 *   (khi đó đọc nối ngay sau, lấn sang khoảng lặng).
 * - Nếu câu đọc dài hơn khoảng trống tới câu kế tiếp thì đọc nhanh hơn, tối đa [MAX_SPEED] lần.
 */
object VoiceFit {
    const val MAX_SPEED = 1.5f
    const val GAP_SEC = 0.05
    private const val MIN_AVAILABLE_SEC = 0.2

    fun startFor(segmentStart: Double, previousEnd: Double): Double =
        max(segmentStart, previousEnd + GAP_SEC)

    /** Khoảng thời gian có thể đọc mà không đè lên câu kế tiếp (hoặc hết video). */
    fun availableFor(start: Double, nextStart: Double?, videoEnd: Double): Double {
        val limit = if (nextStart != null) min(nextStart, videoEnd) else videoEnd
        return max(MIN_AVAILABLE_SEC, limit - start)
    }

    /** Tốc độ đọc cần thiết (1.0 = bình thường). */
    fun speedFor(naturalSec: Double, availableSec: Double): Float {
        if (naturalSec <= availableSec) return 1f
        val need = naturalSec / availableSec * 1.03
        return min(MAX_SPEED.toDouble(), need).toFloat()
    }

    /** Cắt bớt khoảng lặng ở đầu và cuối đoạn giọng đọc, chừa lại một chút cho tự nhiên. */
    fun trimSilence(samples: FloatArray, sampleRate: Int, threshold: Float = 0.01f, padSec: Double = 0.03): FloatArray {
        if (samples.isEmpty()) return samples
        var first = 0
        while (first < samples.size && abs(samples[first]) < threshold) first++
        if (first == samples.size) return FloatArray(0)
        var last = samples.size - 1
        while (last > first && abs(samples[last]) < threshold) last--
        val pad = (padSec * sampleRate).roundToInt()
        val from = max(0, first - pad)
        val to = min(samples.size, last + 1 + pad)
        return samples.copyOfRange(from, to)
    }

    /** Đổi tần số mẫu (nội suy tuyến tính), dùng khi 2 giọng đọc khác tần số. */
    fun resample(samples: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || samples.isEmpty() || from <= 0 || to <= 0) return samples
        val n = max(1, (samples.size.toLong() * to / from).toInt())
        val out = FloatArray(n)
        val step = from.toDouble() / to
        for (i in 0 until n) {
            val pos = i * step
            val k = pos.toInt().coerceAtMost(samples.size - 1)
            val frac = (pos - k).toFloat()
            val next = samples[min(k + 1, samples.size - 1)]
            out[i] = samples[k] + (next - samples[k]) * frac
        }
        return out
    }

    /** Nối các đoạn giọng đọc của một câu, chèn khoảng nghỉ ngắn giữa các đoạn. */
    fun join(pieces: List<FloatArray>, sampleRate: Int, gapSec: Double = 0.06): FloatArray {
        if (pieces.isEmpty()) return FloatArray(0)
        if (pieces.size == 1) return pieces[0]
        val gap = (gapSec * sampleRate).roundToInt()
        val out = FloatArray(pieces.sumOf { it.size } + gap * (pieces.size - 1))
        var pos = 0
        for ((i, p) in pieces.withIndex()) {
            if (i > 0) pos += gap
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    /** Trộn 1 mẫu tiếng gốc (16-bit) với 1 mẫu giọng đọc (-1..1), có giới hạn để không rè. */
    fun mix(original: Int, voice: Float, originalGain: Float): Short {
        val v = original * originalGain + voice * 32767f
        return v.coerceIn(-32768f, 32767f).toInt().toShort()
    }
}
