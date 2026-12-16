package com.mk.vietdub

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.mk.vietdub.engine.AudioDecoder
import com.mk.vietdub.engine.GoogleTranslate
import com.mk.vietdub.engine.Models
import com.mk.vietdub.engine.Segment
import com.mk.vietdub.engine.Srt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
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

        // ---------------- Lưu kết quả ----------------
        AppState.update { it.copy(stage = Stage.SAVING) }
        Diag.step("Lưu phụ đề")
        val base = videoName.substringBeforeLast('.').ifBlank { "video" }
        val totalSec = secs(totalStart)
        val reportText = buildReport(videoSec, listenSec, asrNanos / 1e9, loadMtSec, translateSec, totalSec)
        val outputs = listOf(
            Srt.saveToDownloads(ctx, "$base.vi.srt", Srt.vietnamese(segments), "application/x-subrip"),
            Srt.saveToDownloads(ctx, "$base.song-ngu.srt", Srt.bilingual(segments), "application/x-subrip"),
            Srt.saveToDownloads(ctx, "$base.bao-cao.txt", reportText, "text/plain"),
        )
        Diag.step("Xong")
        AppState.update {
            it.copy(
                stage = Stage.DONE,
                progress = 1f,
                finishedAtMs = System.currentTimeMillis(),
                outputs = outputs,
                report = Report(
                    videoSec, listenSec, asrNanos / 1e9, loadMtSec, translateSec, totalSec,
                    segments.size, reportText,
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
        totalSec: Double,
    ): String {
        val langs = segments.groupingBy { it.lang.ifEmpty { "?" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .joinToString(", ") { "${it.key}: ${it.value} câu" }
        val perVideoMinute = if (videoSec > 0) totalSec / (videoSec / 60.0) else 0.0
        val est100 = perVideoMinute * 100 / 60.0
        fun f(x: Double) = String.format(Locale.US, "%.1f", x)
        return buildString {
            appendLine("MK VietDub – báo cáo chạy thử")
            appendLine("Video: $videoName")
            appendLine("Thời lượng video: ${Srt.time(videoSec).substringBefore(',')}")
            appendLine("Ngôn ngữ nhận ra: $langs")
            appendLine("Cài đặt: ${settings.threads} luồng CPU, ngôn ngữ: ${settings.language.ifEmpty { "tự nhận" }}, dịch bằng Google Dịch offline")
            appendLine("Số câu thoại: ${segments.size}")
            appendLine()
            appendLine("Bước 1 – Tách âm + nghe lời thoại: ${f(listenSec)} giây (riêng model nghe: ${f(asrSec)} giây)")
            appendLine("Chuẩn bị bộ dịch: ${f(loadMtSec)} giây")
            appendLine("Bước 2 – Dịch: ${f(translateSec)} giây (trung bình ${f(translateSec / segments.size)} giây/câu)")
            appendLine("Tổng cộng: ${f(totalSec)} giây (${f(totalSec / 60)} phút)")
            appendLine("=> Mỗi phút video cần ${f(perVideoMinute)} giây xử lý")
            appendLine("=> Ước tính video 1h40: khoảng ${f(est100)} phút (chưa gồm bước đọc thuyết minh)")
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val WINDOW = 512

        fun parseLang(raw: String): String =
            raw.removePrefix("<|").removeSuffix("|>").trim().lowercase(Locale.ROOT)
    }
}
