package com.mk.vietdub

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.mk.vietdub.engine.AudioDecoder
import com.mk.vietdub.engine.GoogleTranslate
import com.mk.vietdub.engine.Models
import com.mk.vietdub.engine.OutputVideo
import com.mk.vietdub.engine.Segment
import com.mk.vietdub.engine.Srt
import com.mk.vietdub.engine.VideoRenderer
import com.mk.vietdub.engine.VoiceFit
import com.mk.vietdub.engine.VoiceReader
import com.mk.vietdub.engine.VoiceTrack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.io.File
import java.util.Locale

/**
 * Quy trình chạy thử: nghe lời thoại (VAD + SenseVoice) → dịch (HY-MT) → lưu phụ đề .srt
 * kèm báo cáo thời gian từng bước.
 */
class Pipeline(
    private val ctx: Context,
    private val uri: Uri,
    private val videoName: String,
    private val settings: RunSettings,
) {
    private val segments = ArrayList<Segment>()
    private var lastUiUpdate = 0L

    private fun now() = System.nanoTime()
    private fun secs(fromNanos: Long) = (System.nanoTime() - fromNanos) / 1e9

    suspend fun run() {
        val totalStart = now()
        val coroutine = currentCoroutineContext()

        // ---------------- Bước 1: nghe lời thoại ----------------
        AppState.update { it.copy(stage = Stage.LISTENING, progress = 0f) }
        Diag.step("Nạp VAD")
        val listenStart = now()
        var asrNanos = 0L
        var videoSec: Double

        val vad = Vad(
            assetManager = null,
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = Models.file(ctx, Models.VAD).absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.3f,
                    minSpeechDuration = 0.25f,
                    windowSize = WINDOW,
                    maxSpeechDuration = 8f,
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
            ),
        )
        Diag.step("Nạp SenseVoice (${settings.threads} luồng, ngôn ngữ='${settings.language}')")
        val recognizer = OfflineRecognizer(
            assetManager = null,
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = Models.file(ctx, Models.ASR).absolutePath,
                        language = settings.language,
                        useInverseTextNormalization = true,
                    ),
                    tokens = Models.file(ctx, Models.ASR_TOKENS).absolutePath,
                    numThreads = settings.threads,
                    provider = "cpu",
                    debug = false,
                ),
            ),
        )

        Diag.step("Nạp model nghe OK")
        var firstAsr = true
        var firstChunk = true

        fun drainVad() {
            while (!vad.empty()) {
                val seg = vad.front()
                vad.pop()
                if (firstAsr) Diag.step("Nhận lời câu đầu (${seg.samples.size} mẫu)")
                val t0 = now()
                val stream = recognizer.createStream()
                stream.acceptWaveform(seg.samples, SAMPLE_RATE)
                recognizer.decode(stream)
                val r = recognizer.getResult(stream)
                stream.release()
                asrNanos += System.nanoTime() - t0

                if (firstAsr) {
                    Diag.step("Câu đầu OK: lang=${r.lang} '${r.text.take(40)}'")
                    firstAsr = false
                }
                val text = r.text.trim()
                if (text.isEmpty() || text.all { !it.isLetterOrDigit() }) continue
                val lang = settings.language.ifEmpty { parseLang(r.lang) }
                val start = seg.start.toDouble() / SAMPLE_RATE
                val end = start + seg.samples.size.toDouble() / SAMPLE_RATE
                val s = Segment(segments.size, start, end, text, lang)
                segments.add(s)
                AppState.update {
                    it.copy(segmentsFound = segments.size, recent = (it.recent + s).takeLast(6))
                }
            }
        }

        Diag.step("Mở video")
        val decoder = AudioDecoder(ctx, uri)
        try {
            var pending = FloatArray(0)
            decoder.decode(
                onChunk = { chunk ->
                    if (firstChunk) {
                        Diag.step("Giải mã âm thanh OK, khúc đầu ${chunk.size} mẫu")
                        firstChunk = false
                    }
                    val merged = FloatArray(pending.size + chunk.size)
                    System.arraycopy(pending, 0, merged, 0, pending.size)
                    System.arraycopy(chunk, 0, merged, pending.size, chunk.size)
                    var offset = 0
                    while (merged.size - offset >= WINDOW) {
                        vad.acceptWaveform(merged.copyOfRange(offset, offset + WINDOW))
                        offset += WINDOW
                        drainVad()
                    }
                    pending = merged.copyOfRange(offset, merged.size)
                },
                onProgress = { p -> throttledProgress(p) },
                isCancelled = { !coroutine.isActive },
            )
            coroutine.ensureActive()
            if (pending.isNotEmpty()) vad.acceptWaveform(pending)
            vad.flush()
            drainVad()
        } finally {
            vad.release()
            recognizer.release()
        }
        videoSec = decoder.durationUs / 1e6
        Diag.step("Nghe xong: ${segments.size} câu")
        val listenSec = secs(listenStart)
        AppState.update { it.copy(videoDurationSec = videoSec, progress = 1f) }

        if (segments.isEmpty()) {
            throw IllegalStateException("Không nghe thấy lời thoại nào trong video")
        }

        // ---------------- Bước 2: dịch (Google Dịch offline) ----------------
        AppState.update { it.copy(stage = Stage.LOADING_MT, progress = 0f, recent = emptyList()) }
        val loadStart = now()
        Diag.step("Chuẩn bị Google Dịch offline")
        val session = GoogleTranslate.Session()
        var loadMtSec = 0.0
        val translateStart: Long
        try {
            // Chuẩn bị sẵn bộ dịch cho thứ tiếng xuất hiện nhiều nhất (tải gói nếu thiếu).
            val mainLang = segments.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: "en"
            session.translate("OK", GoogleTranslate.sourceFor(mainLang))
            loadMtSec = secs(loadStart)
            Diag.step("Google Dịch sẵn sàng (${mainLang})")

            AppState.update { it.copy(stage = Stage.TRANSLATING, translated = 0) }
            translateStart = now()
            for (i in segments.indices) {
                coroutine.ensureActive()
                val seg = segments[i]
                if (i == 0) Diag.step("Dịch câu đầu")
                val vi = runCatching { session.translate(seg.text, GoogleTranslate.sourceFor(seg.lang)) }
                    .getOrElse { e ->
                        Diag.step("Câu ${i + 1} dịch lỗi: ${e.message}")
                        ""
                    }
                    .ifBlank { "[chưa dịch được]" }
                if (i == 0) Diag.step("Dịch câu đầu OK: '${vi.take(40)}'")
                val done = seg.copy(vi = vi)
                segments[i] = done
                AppState.update {
                    it.copy(
                        translated = i + 1,
                        progress = (i + 1).toFloat() / segments.size,
                        recent = (it.recent + done).takeLast(6),
                    )
                }
            }
        } finally {
            session.close()
        }
        val translateSec = secs(translateStart)

        // Lưu phụ đề ngay để lỡ bước sau lỗi thì vẫn có kết quả.
        val base = videoName.substringBeforeLast('.').ifBlank { "video" }
        Diag.step("Lưu phụ đề")
        val outputs = mutableListOf(
            Srt.saveToDownloads(ctx, "$base.vi.srt", Srt.vietnamese(segments), "application/x-subrip"),
            Srt.saveToDownloads(ctx, "$base.song-ngu.srt", Srt.bilingual(segments), "application/x-subrip"),
        )

        // ---------------- Bước 3: đọc thuyết minh ----------------
        AppState.update { it.copy(stage = Stage.SPEAKING, progress = 0f, spoken = 0) }
        val speakStart = now()
        val workDir = File(ctx.cacheDir, "work").apply { mkdirs() }
        val voiceFile = File(workDir, "voice.pcm")
        Diag.step("Nạp giọng đọc Piper")
        val tts = OfflineTts(
            assetManager = null,
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = Models.voiceModel(ctx).absolutePath,
                        lexicon = Models.file(ctx, Models.TTS_LEXICON).absolutePath,
                        tokens = Models.voiceTokens(ctx).absolutePath,
                    ),
                    numThreads = settings.threads,
                    debug = false,
                    provider = "cpu",
                ),
                ruleFsts = Models.normalizerFst(ctx).absolutePath,
                maxNumSentences = 1,
            ),
        )
        val ttsRate = tts.sampleRate()
        Diag.step("Giọng đọc sẵn sàng (${ttsRate} Hz)")
        var spedUp = 0
        var maxSpeed = 1f
        try {
            VoiceTrack(voiceFile, ttsRate, videoSec).use { track ->
                var prevEnd = -1.0
                for (i in segments.indices) {
                    coroutine.ensureActive()
                    val seg = segments[i]
                    val text = seg.vi
                    if (text.isBlank() || text.startsWith("[")) continue
                    if (i == 0) Diag.step("Đọc câu đầu")
                    val start = VoiceFit.startFor(seg.startSec, prevEnd)
                    if (start >= videoSec) break
                    val available = VoiceFit.availableFor(start, segments.getOrNull(i + 1)?.startSec, videoSec)
                    var audio = VoiceFit.trimSilence(tts.generate(text, 0, 1f).samples, ttsRate)
                    val speed = VoiceFit.speedFor(audio.size.toDouble() / ttsRate, available)
                    if (speed > 1.001f) {
                        audio = VoiceFit.trimSilence(tts.generate(text, 0, speed).samples, ttsRate)
                        spedUp++
                        maxSpeed = maxOf(maxSpeed, speed)
                    }
                    val written = track.write(start, audio)
                    prevEnd = start + written
                    if (i == 0) Diag.step("Đọc câu đầu OK (${String.format(Locale.US, "%.1f", written)} giây)")
                    AppState.update {
                        it.copy(spoken = i + 1, progress = (i + 1).toFloat() / segments.size)
                    }
                }
            }
        } finally {
            tts.release()
        }
        val speakSec = secs(speakStart)

        // ---------------- Bước 4: ghép video ----------------
        AppState.update { it.copy(stage = Stage.RENDERING, progress = 0f) }
        val renderStart = now()
        Diag.step("Ghép video")
        val output = OutputVideo.create(ctx, "$base.thuyet-minh.mp4")
        var hasVideo = false
        try {
            output.open(ctx).use { pfd ->
                VoiceReader(voiceFile, ttsRate, VoiceTrack.samplesFor(videoSec, ttsRate)).use { reader ->
                    hasVideo = VideoRenderer(ctx, uri, reader, ORIGINAL_GAIN, workDir).render(
                        pfd.fileDescriptor,
                        onProgress = { p -> throttledProgress(p) },
                        isCancelled = { !coroutine.isActive },
                    )
                }
            }
            coroutine.ensureActive()
            output.publish(ctx)
        } catch (e: Throwable) {
            output.discard(ctx)
            throw e
        } finally {
            voiceFile.delete()
            File(workDir, "audio.aac.bin").delete()
        }
        val renderSec = secs(renderStart)
        outputs.add(0, output.displayPath)
        Diag.step("Ghép video OK (có hình: $hasVideo)")

        // ---------------- Báo cáo ----------------
        AppState.update { it.copy(stage = Stage.SAVING) }
        val totalSec = secs(totalStart)
        val reportText = buildReport(
            videoSec, listenSec, asrNanos / 1e9, loadMtSec, translateSec, speakSec, renderSec, totalSec,
            spedUp, maxSpeed,
        )
        outputs.add(Srt.saveToDownloads(ctx, "$base.bao-cao.txt", reportText, "text/plain"))
        Diag.step("Xong")
        AppState.update {
            it.copy(
                stage = Stage.DONE,
                progress = 1f,
                finishedAtMs = System.currentTimeMillis(),
                outputs = outputs,
                videoUri = output.uri.toString(),
                report = Report(
                    videoSec, listenSec, asrNanos / 1e9, loadMtSec, translateSec, speakSec, renderSec,
                    totalSec, segments.size, reportText,
                ),
            )
        }
    }

    private fun throttledProgress(p: Float) {
        val t = System.currentTimeMillis()
        if (t - lastUiUpdate > 300 || p >= 1f) {
            lastUiUpdate = t
            AppState.update { it.copy(progress = p) }
        }
    }

    private fun buildReport(
        videoSec: Double,
        listenSec: Double,
        asrSec: Double,
        loadMtSec: Double,
        translateSec: Double,
        speakSec: Double,
        renderSec: Double,
        totalSec: Double,
        spedUp: Int,
        maxSpeed: Float,
    ): String {
        val langs = segments.groupingBy { it.lang.ifEmpty { "?" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .joinToString(", ") { "${it.key}: ${it.value} câu" }
        val perVideoMinute = if (videoSec > 0) totalSec / (videoSec / 60.0) else 0.0
        val est100 = perVideoMinute * 100 / 60.0
        fun f(x: Double) = String.format(Locale.US, "%.1f", x)
        return buildString {
            val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
            appendLine("MK VietDub $version – báo cáo")
            appendLine("Video: $videoName")
            appendLine("Thời lượng video: ${Srt.time(videoSec).substringBefore(',')}")
            appendLine("Ngôn ngữ nhận ra: $langs")
            appendLine("Cài đặt: ${settings.threads} luồng CPU, ngôn ngữ: ${settings.language.ifEmpty { "tự nhận" }}, dịch bằng Google Dịch offline")
            appendLine("Số câu thoại: ${segments.size}")
            appendLine()
            appendLine("Bước 1 – Tách âm + nghe lời thoại: ${f(listenSec)} giây (riêng model nghe: ${f(asrSec)} giây)")
            appendLine("Chuẩn bị bộ dịch: ${f(loadMtSec)} giây")
            appendLine("Bước 2 – Dịch: ${f(translateSec)} giây (trung bình ${f(translateSec / segments.size)} giây/câu)")
            appendLine("Bước 3 – Đọc thuyết minh: ${f(speakSec)} giây ($spedUp câu phải đọc nhanh hơn, nhanh nhất ${f(maxSpeed.toDouble())} lần)")
            appendLine("Bước 4 – Ghép video: ${f(renderSec)} giây")
            appendLine("Tổng cộng: ${f(totalSec)} giây (${f(totalSec / 60)} phút)")
            appendLine("=> Mỗi phút video cần ${f(perVideoMinute)} giây xử lý")
            appendLine("=> Ước tính video 1h40: khoảng ${f(est100)} phút")
        }
    }

    companion object {
        /** Âm lượng tiếng gốc khi có thuyết minh (giữ nhỏ bên dưới). */
        const val ORIGINAL_GAIN = 0.3f
        const val SAMPLE_RATE = 16000
        const val WINDOW = 512

        fun parseLang(raw: String): String =
            raw.removePrefix("<|").removeSuffix("|>").trim().lowercase(Locale.ROOT)
    }
}
