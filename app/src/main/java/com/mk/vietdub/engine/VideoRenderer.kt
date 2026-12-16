package com.mk.vietdub.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.io.FileDescriptor
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Tạo video thuyết minh:
 * 1. Giải mã âm thanh gốc, trộn với giọng đọc (tiếng gốc nhỏ bên dưới), mã hóa lại AAC.
 * 2. Ghép âm thanh mới với hình gốc (chép nguyên hình, không mã hóa lại nên nhanh và giữ chất lượng).
 */
class VideoRenderer(
    private val ctx: Context,
    private val uri: Uri,
    private val voice: VoiceReader,
    private val originalGain: Float,
    private val workDir: File,
) {
    /** Danh sách khung AAC đã mã hóa, lưu tạm trong file. */
    private class EncodedAudio(val file: File) {
        var format: MediaFormat? = null
        var count = 0
        var offsets = LongArray(4096)
        var sizes = IntArray(4096)
        var pts = LongArray(4096)
        var flags = IntArray(4096)

        fun add(offset: Long, size: Int, ptsUs: Long, flag: Int) {
            if (count == offsets.size) {
                val n = count * 2
                offsets = offsets.copyOf(n); sizes = sizes.copyOf(n); pts = pts.copyOf(n); flags = flags.copyOf(n)
            }
            offsets[count] = offset; sizes[count] = size; pts[count] = ptsUs; flags[count] = flag
            count++
        }
    }

    /** @return true nếu video có hình (đã ghép hình), false nếu chỉ có âm thanh. */
    fun render(out: FileDescriptor, onProgress: (Float) -> Unit, isCancelled: () -> Boolean): Boolean {
        val encoded = encodeMixedAudio({ p -> onProgress(p * 0.7f) }, isCancelled)
        if (isCancelled()) return false
        return mux(out, encoded, { p -> onProgress(0.7f + p * 0.3f) }, isCancelled)
    }

    // ---------------------------------------------------------------- âm thanh

    private fun encodeMixedAudio(onProgress: (Float) -> Unit, isCancelled: () -> Boolean): EncodedAudio {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                track = i; break
            }
        }
        require(track >= 0) { "Video không có âm thanh" }
        val inFmt = ex.getTrackFormat(track)
        ex.selectTrack(track)
        val durationUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else 0L

        val dec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(inFmt, null, null, 0)
        dec.start()

        var rate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false

        val result = EncodedAudio(File(workDir, "audio.aac.bin"))
        val sink = RandomAccessFile(result.file, "rw").apply { setLength(0) }
        var sinkPos = 0L
        var enc: MediaCodec? = null
        var outChannels = 2
        var encFrames = 0L
        var frameCursor = -1L
        val encInfo = MediaCodec.BufferInfo()
        var encDone = false

        fun drainEncoder(untilEos: Boolean) {
            val e = enc ?: return
            while (true) {
                val idx = e.dequeueOutputBuffer(encInfo, if (untilEos) 10_000 else 0)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEos) return
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> result.format = e.outputFormat
                    idx >= 0 -> {
                        val buf = e.getOutputBuffer(idx)!!
                        val isConfig = encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && encInfo.size > 0) {
                            val bytes = ByteArray(encInfo.size)
                            buf.position(encInfo.offset)
                            buf.get(bytes)
                            sink.write(bytes)
                            result.add(sinkPos, encInfo.size, encInfo.presentationTimeUs, encInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                            sinkPos += encInfo.size
                        }
                        e.releaseOutputBuffer(idx, false)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encDone = true
                            return
                        }
                    }
                }
            }
        }

        fun startEncoder() {
            require(rate in 8000..48000) { "Tần số âm thanh $rate Hz chưa hỗ trợ" }
            outChannels = min(2, channels).coerceAtLeast(1)
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, outChannels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, if (outChannels == 2) 192_000 else 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        }

        fun feedEncoder(pcm: ByteArray) {
            val e = enc!!
            val frameBytes = 2 * outChannels
            var off = 0
            while (off < pcm.size) {
                val idx = e.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    val buf = e.getInputBuffer(idx)!!
                    buf.clear()
                    var n = min(buf.remaining(), pcm.size - off)
                    n -= n % frameBytes
                    buf.put(pcm, off, n)
                    val ptsUs = encFrames * 1_000_000L / rate
                    e.queueInputBuffer(idx, 0, n, ptsUs, 0)
                    encFrames += n / frameBytes
                    off += n
                }
                drainEncoder(false)
            }
        }

        fun mixChunk(interleaved: ShortArray): ByteArray {
            val frames = interleaved.size / channels
            val out = ByteArray(frames * outChannels * 2)
            var o = 0
            for (f in 0 until frames) {
                val t = (frameCursor + f).toDouble() / rate
                val v = voice.at(t)
                if (outChannels == 1) {
                    var sum = 0
                    for (c in 0 until channels) sum += interleaved[f * channels + c]
                    val s = VoiceFit.mix(sum / channels, v, originalGain).toInt()
                    out[o++] = (s and 0xFF).toByte(); out[o++] = ((s shr 8) and 0xFF).toByte()
                } else {
                    for (c in 0 until 2) {
                        val s = VoiceFit.mix(interleaved[f * channels + c].toInt(), v, originalGain).toInt()
                        out[o++] = (s and 0xFF).toByte(); out[o++] = ((s shr 8) and 0xFF).toByte()
                    }
                }
            }
            frameCursor += frames
            return out
        }

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var decodeDone = false
        try {
            while (!decodeDone) {
                if (isCancelled()) return result
                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = dec.getInputBuffer(inIdx)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(inIdx, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val outIdx = dec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = dec.outputFormat
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            if (enc == null) startEncoder()
                            if (frameCursor < 0) {
                                frameCursor = (info.presentationTimeUs.coerceAtLeast(0) * rate / 1_000_000.0).roundToLong()
                            }
                            val buf = dec.getOutputBuffer(outIdx)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val shorts: ShortArray = if (floatPcm) {
                                val fb = buf.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                ShortArray(fb.remaining()) { (fb.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                            } else {
                                val sb = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                                ShortArray(sb.remaining()).also { sb.get(it) }
                            }
                            feedEncoder(mixChunk(shorts))
                            if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decodeDone = true
                    }
                }
            }
            val e = enc ?: throw IllegalStateException("Không giải mã được âm thanh gốc")
            // Báo hết dữ liệu cho bộ mã hóa rồi lấy nốt các khung cuối.
            while (true) {
                val idx = e.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    e.queueInputBuffer(idx, 0, 0, encFrames * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drainEncoder(false)
            }
            while (!encDone) drainEncoder(true)
        } finally {
            runCatching { dec.stop() }
            dec.release()
            enc?.let { runCatching { it.stop() }; it.release() }
            ex.release()
            sink.close()
        }
        checkNotNull(result.format) { "Bộ mã hóa âm thanh không trả về định dạng" }
        onProgress(1f)
        return result
    }

    // ---------------------------------------------------------------- ghép hình + tiếng

    private fun mux(out: FileDescriptor, audio: EncodedAudio, onProgress: (Float) -> Unit, isCancelled: () -> Boolean): Boolean {
        val muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vex = MediaExtractor()
        vex.setDataSource(ctx, uri, null)
        var vTrack = -1
        for (i in 0 until vex.trackCount) {
            if (vex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                vTrack = i; break
            }
        }
        val audioFile = RandomAccessFile(audio.file, "r")
        var started = false
        try {
            var vIndex = -1
            var durationUs = 1L
            if (vTrack >= 0) {
                val vf = vex.getTrackFormat(vTrack)
                vex.selectTrack(vTrack)
                if (vf.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION))
                if (vf.containsKey(MediaFormat.KEY_DURATION)) durationUs = vf.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1)
                vIndex = try {
                    muxer.addTrack(vf)
                } catch (e: Exception) {
                    throw IllegalStateException("Không ghép được hình dạng ${vf.getString(MediaFormat.KEY_MIME)}: ${e.message}")
                }
            }
            val aIndex = muxer.addTrack(audio.format!!)
            muxer.start()
            started = true

            val vBuf = ByteBuffer.allocateDirect(16 * 1024 * 1024)
            val vInfo = MediaCodec.BufferInfo()
            var vDone = vTrack < 0
            fun readVideo() {
                vBuf.clear()
                val size = vex.readSampleData(vBuf, 0)
                if (size < 0) {
                    vDone = true
                } else {
                    val flag = if (vex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    vInfo.set(0, size, vex.sampleTime, flag)
                }
            }
            if (!vDone) readVideo()

            val aBuf = ByteBuffer.allocateDirect(64 * 1024)
            val aBytes = ByteArray(64 * 1024)
            val aInfo = MediaCodec.BufferInfo()
            var aPos = 0
            var lastProgress = 0L
            while (!vDone || aPos < audio.count) {
                if (isCancelled()) return vTrack >= 0
                val takeVideo = !vDone && (aPos >= audio.count || vInfo.presentationTimeUs <= audio.pts[aPos])
                if (takeVideo) {
                    muxer.writeSampleData(vIndex, vBuf, vInfo)
                    vex.advance()
                    val now = System.currentTimeMillis()
                    if (now - lastProgress > 300) {
                        lastProgress = now
                        onProgress((vInfo.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                    }
                    readVideo()
                } else {
                    val size = audio.sizes[aPos]
                    audioFile.seek(audio.offsets[aPos])
                    audioFile.readFully(aBytes, 0, size)
                    aBuf.clear()
                    aBuf.put(aBytes, 0, size)
                    aBuf.flip()
                    aInfo.set(0, size, audio.pts[aPos], audio.flags[aPos])
                    muxer.writeSampleData(aIndex, aBuf, aInfo)
                    aPos++
                }
            }
            onProgress(1f)
            return vTrack >= 0
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            vex.release()
            audioFile.close()
        }
    }
}
