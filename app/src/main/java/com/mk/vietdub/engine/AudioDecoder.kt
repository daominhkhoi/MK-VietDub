package com.mk.vietdub.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Giải mã rãnh âm thanh của video thành PCM mono 16 kHz, theo từng khúc nhỏ
 * (không nạp cả video vào RAM, nên video 1h40 vẫn chạy được).
 */
class AudioDecoder(private val ctx: Context, private val uri: Uri) {

    var durationUs: Long = 0L
        private set

    /**
     * @param onChunk nhận các mẫu float 16 kHz mono trong khoảng [-1, 1].
     * @param onProgress tiến độ 0..1 theo thời lượng video.
     * @param isCancelled trả về true để dừng giữa chừng.
     */
    fun decode(
        onChunk: (FloatArray) -> Unit,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val extractor = MediaExtractor()
        extractor.setDataSource(ctx, uri, null)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            throw IllegalStateException("Video không có rãnh âm thanh")
        }
        extractor.selectTrack(trackIndex)
        if (format.containsKey(MediaFormat.KEY_DURATION)) {
            durationUs = format.getLong(MediaFormat.KEY_DURATION)
        }

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        var resampler = Resampler(sampleRate, 16000)

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (isCancelled()) break
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        resampler = Resampler(sampleRate, 16000)
                    }
                    outIndex >= 0 -> {
                        if (info.size > 0) {
                            val out = codec.getOutputBuffer(outIndex)!!
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val mono: FloatArray
                            if (floatPcm) {
                                val fb = out.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                val all = FloatArray(fb.remaining())
                                fb.get(all)
                                mono = downmix(all, channels)
                            } else {
                                val sb = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                                val all = ShortArray(sb.remaining())
                                sb.get(all)
                                val f = FloatArray(all.size)
                                for (i in all.indices) f[i] = all[i] / 32768f
                                mono = downmix(f, channels)
                            }
                            val resampled = resampler.process(mono)
                            if (resampled.isNotEmpty()) onChunk(resampled)
                            if (durationUs > 0) {
                                onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
        onProgress(1f)
    }

    private fun downmix(samples: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return samples
        val frames = samples.size / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var s = 0f
            for (c in 0 until channels) s += samples[i * channels + c]
            out[i] = s / channels
        }
        return out
    }
}

/**
 * Đổi tần số lấy mẫu kiểu "lấy trung bình theo cửa sổ" (vừa giảm mẫu vừa lọc bớt
 * tần số cao), đủ tốt cho nhận giọng nói. Chạy theo dòng, giữ lại phần thừa giữa các khúc.
 */
class Resampler(private val inRate: Int, private val outRate: Int) {
    private val step = inRate.toDouble() / outRate
    private val half = step / 2.0
    private var nextCenter = half
    private var bufStart = 0L
    private var buf = FloatArray(0)

    fun process(input: FloatArray): FloatArray {
        if (inRate == outRate) return input
        val merged = FloatArray(buf.size + input.size)
        System.arraycopy(buf, 0, merged, 0, buf.size)
        System.arraycopy(input, 0, merged, buf.size, input.size)
        buf = merged

        val bufEnd = bufStart + buf.size
        val est = ((buf.size / step) + 2).toInt()
        val out = FloatArray(est)
        var n = 0
        while (n < est) {
            val lo = floor(nextCenter - half).toLong().coerceAtLeast(bufStart)
            val hi = ceil(nextCenter + half).toLong()
            if (hi > bufEnd) break
            var s = 0f
            var cnt = 0
            var i = lo
            while (i < hi) {
                s += buf[(i - bufStart).toInt()]
                cnt++
                i++
            }
            out[n++] = if (cnt > 0) s / cnt else 0f
            nextCenter += step
        }
        val keepFrom = floor(nextCenter - half).toLong().coerceIn(bufStart, bufEnd)
        buf = buf.copyOfRange((keepFrom - bufStart).toInt(), buf.size)
        bufStart = keepFrom
        return out.copyOf(n)
    }
}
