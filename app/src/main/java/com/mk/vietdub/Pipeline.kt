package com.mk.vietdub

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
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
import com.mk.vietdub.engine.HanViet
import com.mk.vietdub.engine.JobStore
import com.mk.vietdub.engine.LanguageLock
import com.mk.vietdub.engine.Models
import com.mk.vietdub.engine.NameReader
import com.mk.vietdub.engine.OutputVideo
import com.mk.vietdub.engine.Segment
import com.mk.vietdub.engine.SentenceMerge
import com.mk.vietdub.engine.SpeechPart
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
import kotlin.coroutines.CoroutineContext

/**
 * Quy trình thuyết minh 1 video:
 * 1. Nghe lời thoại (Silero VAD + SenseVoice)
 * 2. Dịch sang tiếng Việt (Google Dịch offline)
 * 3. Đọc thuyết minh (Piper) và canh theo thời gian
 * 4. Trộn với tiếng gốc, ghép với hình gốc ra video mới
 *
 * Tiến độ được lưu sau mỗi bước (và trong lúc đọc), nên nếu app bị tắt giữa chừng,
 * chạy lại cùng video sẽ làm tiếp từ chỗ dở.
 */
class Pipeline(
    private val ctx: Context,
    private val uri: Uri,
    private val videoName: String,
    private val settings: RunSettings,
) {
    private val segments = ArrayList<Segment>()
    private var lastUiUpdate = 0L
    private lateinit var coroutine: CoroutineContext
    private lateinit var job: JobStore

    private var videoSec = 0.0
    private var listenSec = 0.0
    private var asrSec = 0.0
    private var loadMtSec = 0.0
    private var translateSec = 0.0
    private var speakSec = 0.0
    private var renderSec = 0.0
    private var spedUp = 0
    private var maxSpeed = 1f
    private var resumedFrom: String? = null
    private var namedSentences = 0
    private var englishParts = 0

    private fun now() = System.nanoTime()
    private fun secs(fromNanos: Long) = (System.nanoTime() - fromNanos) / 1e9

    suspend fun run() {
        val totalStart = now()
        coroutine = currentCoroutineContext()

        val sizeBytes = videoSize()
        job = JobStore(jobDir(ctx, uri.toString(), sizeBytes))
        resumedFrom = job.progressLabel()
        if (resumedFrom != null) {
            Diag.step("Làm tiếp video đã làm dở: $resumedFrom")
            AppState.update { it.copy(resumedFrom = resumedFrom) }
        }
        checkFreeSpace(sizeBytes)

        listen()
        translate()
        val names = nameReader()
        applyHanViet(names)

        // Lưu phụ đề ngay để lỡ bước sau lỗi thì vẫn có kết quả.
        val base = videoName.substringBeforeLast('.').ifBlank { "video" }
        Diag.step("Lưu phụ đề")
        val outputs = mutableListOf(
            Srt.saveToDownloads(ctx, "$base.vi.srt", Srt.vietnamese(segments), "application/x-subrip"),
            Srt.saveToDownloads(ctx, "$base.song-ngu.srt", Srt.bilingual(segments), "application/x-subrip"),
        )

        speak(names)
        val output = render(base)
        outputs.add(0, output.displayPath)

        // ---------------- Báo cáo ----------------
        AppState.update { it.copy(stage = Stage.SAVING) }
        val totalSec = secs(totalStart)
        val reportText = buildReport(totalSec)
        outputs.add(Srt.saveToDownloads(ctx, "$base.bao-cao.txt", reportText, "text/plain"))
        job.delete()
        History.add(
            ctx,
            HistoryItem(
                time = System.currentTimeMillis(),
                videoName = videoName,
                videoUri = output.uri.toString(),
                outputs = outputs,
                videoSec = videoSec,
                totalSec = totalSec,
                segments = segments.size,
            ),
        )
        Diag.step("Xong")
        AppState.update {
            it.copy(
                stage = Stage.DONE,
                progress = 1f,
                finishedAtMs = System.currentTimeMillis(),
                outputs = outputs,
                videoUri = output.uri.toString(),
                report = Report(
                    videoSec, listenSec, asrSec, loadMtSec, translateSec, speakSec, renderSec,
                    totalSec, segments.size, reportText,
                ),
            )
        }
    }

    // ------------------------------------------------------------ Bước 1: nghe

    private fun listen() {
        if (job.listened) {
            segments.addAll(job.loadSegments())
            videoSec = job.videoSec
            Diag.step("Bỏ qua bước nghe (đã có ${segments.size} câu)")
            AppState.update {
                it.copy(segmentsFound = segments.size, videoDurationSec = videoSec, recent = segments.takeLast(6))
            }
            return
        }
        AppState.update { it.copy(stage = Stage.LISTENING, progress = 0f) }
        Diag.step("Nạp VAD")
        val listenStart = now()
        var asrNanos = 0L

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
        fun makeRecognizer(lang: String) = OfflineRecognizer(
            assetManager = null,
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = Models.file(ctx, Models.ASR).absolutePath,
                        language = lang,
                        useInverseTextNormalization = true,
                    ),
                    tokens = Models.file(ctx, Models.ASR_TOKENS).absolutePath,
                    numThreads = settings.threads,
                    provider = "cpu",
                    debug = false,
                ),
            ),
        )

        // Ngôn ngữ dùng cho cả video. "" = đang tự nhận: nghe vài câu đầu, chọn ngôn ngữ chính
        // rồi khóa lại cho cả video (tránh câu tiếng Anh ngắn bị nhận nhầm sang tiếng Nhật...).
        var lockedLang = settings.language
        Diag.step("Nạp SenseVoice (${settings.threads} luồng, ngôn ngữ='${lockedLang.ifEmpty { "tự nhận" }}')")
        var recognizer = try {
            makeRecognizer(lockedLang)
        } catch (e: Throwable) {
            vad.release()
            throw e
        }
        Diag.step("Nạp model nghe OK")
        var firstAsr = true
        var firstChunk = true
        // Âm thanh các câu nghe được trong lúc tự nhận, để nghe lại sau khi đã chốt ngôn ngữ.
        val probe = ArrayList<Pair<Int, FloatArray>>()

        fun recognize(samples: FloatArray): com.k2fsa.sherpa.onnx.OfflineRecognizerResult {
            val t0 = now()
            val stream = recognizer.createStream()
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            val r = recognizer.getResult(stream)
            stream.release()
            asrNanos += System.nanoTime() - t0
            return r
        }

        fun lockLanguage() {
            if (lockedLang.isNotEmpty()) return
            val main = LanguageLock.choose(segments) ?: return
            lockedLang = main
            Diag.step("Ngôn ngữ chính: $main (${LanguageLock.summary(segments)}), áp dụng cho cả video")
            recognizer.release()
            recognizer = makeRecognizer(main)
            for ((idx, samples) in probe) {
                val text = recognize(samples).text.trim()
                segments[idx] = segments[idx].copy(text = text, lang = main)
            }
            probe.clear()
            segments.removeAll { LanguageLock.isEmptyText(it.text) }
            AppState.update {
                it.copy(segmentsFound = segments.size, recent = segments.takeLast(6), detectedLang = main)
            }
        }

        fun drainVad() {
            while (!vad.empty()) {
                val seg = vad.front()
                vad.pop()
                if (firstAsr) Diag.step("Nhận lời câu đầu (${seg.samples.size} mẫu)")
                val r = recognize(seg.samples)
                if (firstAsr) {
                    Diag.step("Câu đầu OK: lang=${r.lang} '${r.text.take(40)}'")
                    firstAsr = false
                }
                val text = r.text.trim()
                if (LanguageLock.isEmptyText(text)) continue
                val lang = lockedLang.ifEmpty { parseLang(r.lang) }
                val start = seg.start.toDouble() / SAMPLE_RATE
                val end = start + seg.samples.size.toDouble() / SAMPLE_RATE
                val s = Segment(segments.size, start, end, text, lang)
                segments.add(s)
                if (lockedLang.isEmpty()) {
                    probe.add(segments.size - 1 to seg.samples)
                    if (probe.size >= LanguageLock.PROBE_SEGMENTS) lockLanguage()
                }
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
            // Video ngắn chưa đủ số câu để chốt: chốt với những gì đã nghe được.
            lockLanguage()
        } finally {
            vad.release()
            recognizer.release()
        }
        videoSec = decoder.durationUs / 1e6
        listenSec = secs(listenStart)
        asrSec = asrNanos / 1e9
        Diag.step("Nghe xong: ${segments.size} câu")
        AppState.update { it.copy(videoDurationSec = videoSec, progress = 1f) }
        if (segments.isEmpty()) throw IllegalStateException("Không nghe thấy lời thoại nào trong video")

        // Ghép các đoạn bị cắt giữa câu để dịch đúng nghĩa hơn.
        val merged = SentenceMerge.merge(segments)
        if (merged.size != segments.size) Diag.step("Ghép ${segments.size} đoạn thành ${merged.size} câu")
        segments.clear()
        segments.addAll(merged)
        AppState.update { it.copy(segmentsFound = segments.size) }

        job.videoSec = videoSec
        job.listened = true
        job.saveSegments(segments)
        job.saveMeta()
    }

    // ------------------------------------------------------------ Bước 2: dịch

    private fun translate() {
        if (job.translated) {
            Diag.step("Bỏ qua bước dịch (đã dịch xong)")
            AppState.update { it.copy(translated = segments.size) }
            return
        }
        AppState.update { it.copy(stage = Stage.LOADING_MT, progress = 0f, recent = emptyList()) }
        val loadStart = now()
        Diag.step("Chuẩn bị Google Dịch offline")
        GoogleTranslate.Session().use { session ->
            // Chuẩn bị sẵn bộ dịch cho thứ tiếng xuất hiện nhiều nhất (tải gói nếu thiếu).
            val mainLang = segments.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: "en"
            session.translate("OK", GoogleTranslate.sourceFor(mainLang))
            loadMtSec = secs(loadStart)
            Diag.step("Google Dịch sẵn sàng ($mainLang)")

            AppState.update { it.copy(stage = Stage.TRANSLATING, translated = 0) }
            val translateStart = now()
            for (i in segments.indices) {
                coroutine.ensureActive()
                val seg = segments[i]
                if (i == 0) Diag.step("Dịch câu đầu")
                val vi = runCatching { session.translate(seg.text, GoogleTranslate.sourceFor(seg.lang)) }
                    .getOrElse { e ->
                        Diag.step("Câu ${i + 1} dịch lỗi: ${e.message}")
                        ""
                    }
                    .ifBlank { UNTRANSLATED }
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
            translateSec = secs(translateStart)
        }
        job.translated = true
        job.saveSegments(segments)
        job.saveMeta()
    }

    // ------------------------------------------------------------ tên riêng

    /** Bộ xử lý tên riêng: bảng phát âm Việt/Anh và bảng Hán Việt chỉ nạp khi cần. */
    private fun nameReader(): NameReader {
        val viWords = lazy { loadLexiconWords(Models.file(ctx, Models.TTS_LEXICON)) }
        val enFile = Models.file(ctx, Models.TTS_LEXICON_EN)
        val enWords = if (englishVoiceReady()) lazy { loadLexiconWords(enFile) } else null
        val needHanViet = segments.any { NameReader.isChinese(it.lang) }
        val hanViet = if (needHanViet) {
            runCatching { HanViet.load(ctx.assets.open("hanviet.tsv").bufferedReader()) }
                .onFailure { Diag.step("Không nạp được bảng Hán Việt: ${it.message}") }
                .getOrNull()
        } else null
        return NameReader(
            isVi = { viWords.value.contains(it) },
            isEn = enWords?.let { w -> { word: String -> w.value.contains(word) } },
            hanViet = hanViet,
        )
    }

    private fun englishVoiceReady(): Boolean =
        Models.voiceEnModel(ctx).isFile && Models.voiceEnTokens(ctx).isFile &&
            Models.file(ctx, Models.TTS_LEXICON_EN).isFile

    /** Video tiếng Trung: đổi tên pinyin trong bản dịch sang âm Hán Việt (cả phụ đề). */
    private fun applyHanViet(names: NameReader) {
        if (segments.none { NameReader.isChinese(it.lang) }) return
        var changed = 0
        for (i in segments.indices) {
            val seg = segments[i]
            if (seg.vi.isBlank() || seg.vi == UNTRANSLATED) continue
            val out = names.subtitle(seg.vi, seg.lang, seg.text)
            if (out != seg.vi) {
                segments[i] = seg.copy(vi = out)
                changed++
            }
        }
        Diag.step("Đổi tên sang Hán Việt: $changed câu")
    }

    // ------------------------------------------------------------ Bước 3: đọc thuyết minh

    private fun newTts(model: File, tokens: File, lexicon: File, ruleFsts: String): OfflineTts =
        OfflineTts(
            assetManager = null,
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = model.absolutePath,
                        lexicon = lexicon.absolutePath,
                        tokens = tokens.absolutePath,
                    ),
                    numThreads = settings.threads,
                    debug = false,
                    provider = "cpu",
                ),
                ruleFsts = ruleFsts,
                maxNumSentences = 1,
            ),
        )

    /** Đọc từng đoạn bằng đúng giọng rồi nối lại (cùng tần số mẫu [rate]). */
    private fun synth(parts: List<SpeechPart>, speed: Float, vi: OfflineTts, rate: Int, english: () -> OfflineTts?): FloatArray {
        if (parts.size == 1 && !parts[0].english) {
            return VoiceFit.trimSilence(vi.generate(parts[0].text, 0, speed).samples, rate)
        }
        val pieces = parts.mapNotNull { p ->
            val engine = (if (p.english) english() else null) ?: vi
            val audio = engine.generate(p.text, 0, speed).samples
            val resampled = VoiceFit.resample(audio, engine.sampleRate(), rate)
            VoiceFit.trimSilence(resampled, rate).takeIf { it.isNotEmpty() }
        }
        return VoiceFit.join(pieces, rate)
    }

    private fun speak(names: NameReader) {
        AppState.update { it.copy(stage = Stage.SPEAKING, progress = 0f, spoken = job.spokenCount) }
        val speakStart = now()
        Diag.step("Nạp giọng đọc Piper")
        val tts = newTts(
            Models.voiceModel(ctx), Models.voiceTokens(ctx), Models.file(ctx, Models.TTS_LEXICON),
            Models.normalizerFst(ctx).absolutePath,
        )
        var enTts: OfflineTts? = null
        var enFailed = !englishVoiceReady()
        val english: () -> OfflineTts? = {
            if (enTts == null && !enFailed) {
                Diag.step("Nạp giọng Mỹ (đọc tên tiếng Anh)")
                enTts = runCatching {
                    newTts(Models.voiceEnModel(ctx), Models.voiceEnTokens(ctx), Models.file(ctx, Models.TTS_LEXICON_EN), "")
                }.onFailure { Diag.step("Không nạp được giọng Mỹ: ${it.message}") }.getOrNull()
                enFailed = enTts == null
            }
            enTts
        }
        try {
            val rate = tts.sampleRate()
            if (job.voiceRate != rate) {
                // Giọng đọc khác lần trước: đọc lại từ đầu.
                job.voiceFile.delete()
                job.spokenCount = 0
                job.spokenPrevEnd = -1.0
                job.voiceRate = rate
                job.saveMeta()
            }
            Diag.step("Giọng đọc sẵn sàng ($rate Hz), bắt đầu từ câu ${job.spokenCount + 1}")
            VoiceTrack(job.voiceFile, rate, videoSec).use { track ->
                var prevEnd = job.spokenPrevEnd
                for (i in job.spokenCount until segments.size) {
                    coroutine.ensureActive()
                    val seg = segments[i]
                    val text = seg.vi
                    if (text.isNotBlank() && text != UNTRANSLATED) {
                        val start = VoiceFit.startFor(seg.startSec, prevEnd)
                        if (start >= videoSec) break
                        val available = VoiceFit.availableFor(start, segments.getOrNull(i + 1)?.startSec, videoSec)
                        val base = settings.readingSpeed
                        val parts = runCatching { names.speech(text, seg.lang, seg.text) }
                            .getOrElse { listOf(SpeechPart(text, false)) }
                        if (parts.size > 1 || parts[0].text != text) namedSentences++
                        englishParts += parts.count { it.english }
                        var audio = synth(parts, base, tts, rate, english)
                        val extra = VoiceFit.speedFor(audio.size.toDouble() / rate, available)
                        if (extra > 1.001f) {
                            val speed = (base * extra).coerceAtMost(VoiceFit.MAX_SPEED * maxOf(1f, base))
                            audio = synth(parts, speed, tts, rate, english)
                            spedUp++
                            maxSpeed = maxOf(maxSpeed, speed)
                        }
                        val written = track.write(start, audio)
                        prevEnd = start + written
                    }
                    AppState.update { it.copy(spoken = i + 1, progress = (i + 1).toFloat() / segments.size) }
                    if ((i + 1) % 10 == 0 || i == segments.size - 1) {
                        job.spokenCount = i + 1
                        job.spokenPrevEnd = prevEnd
                        job.saveMeta()
                    }
                }
            }
        } finally {
            tts.release()
            enTts?.release()
        }
        speakSec = secs(speakStart)
        Diag.step("Tên riêng/từ nước ngoài: $namedSentences câu, $englishParts đoạn giọng Mỹ")
    }

    // ------------------------------------------------------------ Bước 4: ghép video

    private fun render(base: String): OutputVideo {
        AppState.update { it.copy(stage = Stage.RENDERING, progress = 0f) }
        val renderStart = now()
        Diag.step("Ghép video")
        val workDir = File(ctx.cacheDir, "work").apply { mkdirs() }
        val output = OutputVideo.create(ctx, "$base.thuyet-minh.mp4")
        var hasVideo = false
        try {
            output.open(ctx).use { pfd ->
                VoiceReader(job.voiceFile, job.voiceRate, VoiceTrack.samplesFor(videoSec, job.voiceRate)).use { reader ->
                    hasVideo = VideoRenderer(ctx, uri, reader, settings.originalVolume, workDir).render(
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
            File(workDir, "audio.aac.bin").delete()
        }
        renderSec = secs(renderStart)
        Diag.step("Ghép video OK (có hình: $hasVideo)")
        return output
    }

    // ------------------------------------------------------------ tiện ích

    private fun videoSize(): Long = sizeOf(ctx, uri) ?: 0L

    /** Cần chỗ cho: video mới (~ bằng video gốc) + rãnh giọng đọc + file tạm. */
    private fun checkFreeSpace(videoBytes: Long) {
        val free = runCatching { StatFs(ctx.getExternalFilesDir(null)!!.path).availableBytes }.getOrNull() ?: return
        val need = (videoBytes * 1.2).toLong() + 300L * 1024 * 1024
        if (free < need) {
            throw IllegalStateException(
                "Không đủ dung lượng trống: cần khoảng ${need / 1_000_000} MB, máy còn ${free / 1_000_000} MB",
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

    private fun buildReport(totalSec: Double): String {
        val langs = segments.groupingBy { it.lang.ifEmpty { "?" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .joinToString(", ") { "${it.key}: ${it.value} câu" }
        val perVideoMinute = if (videoSec > 0) totalSec / (videoSec / 60.0) else 0.0
        val est100 = perVideoMinute * 100 / 60.0
        fun f(x: Double) = String.format(Locale.US, "%.1f", x)
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
        return buildString {
            appendLine("MK VietDub $version – báo cáo")
            appendLine("Video: $videoName")
            appendLine("Thời lượng video: ${Srt.time(videoSec).substringBefore(',')}")
            appendLine("Ngôn ngữ nhận ra: $langs")
            appendLine(
                "Cài đặt: ${settings.threads} luồng CPU, ngôn ngữ: ${settings.language.ifEmpty { "tự nhận" }}, " +
                    "tiếng gốc ${(settings.originalVolume * 100).toInt()}%, tốc độ đọc ${f(settings.readingSpeed.toDouble())}",
            )
            resumedFrom?.let { appendLine("Làm tiếp từ lần trước ($it); thời gian dưới đây chỉ tính lần này") }
            appendLine("Số câu thoại: ${segments.size}")
            appendLine()
            appendLine("Bước 1 – Nghe lời thoại: ${f(listenSec)} giây (riêng model nghe: ${f(asrSec)} giây)")
            appendLine("Chuẩn bị bộ dịch: ${f(loadMtSec)} giây")
            appendLine("Bước 2 – Dịch: ${f(translateSec)} giây (trung bình ${f(translateSec / segments.size)} giây/câu)")
            appendLine("Bước 3 – Đọc thuyết minh: ${f(speakSec)} giây ($spedUp câu phải đọc nhanh hơn, nhanh nhất ${f(maxSpeed.toDouble())} lần)")
            appendLine("Tên riêng/từ nước ngoài: $namedSentences câu ($englishParts đoạn đọc giọng Mỹ)")
            appendLine("Bước 4 – Ghép video: ${f(renderSec)} giây")
            appendLine("Tổng cộng: ${f(totalSec)} giây (${f(totalSec / 60)} phút)")
            appendLine("=> Mỗi phút video cần ${f(perVideoMinute)} giây xử lý")
            appendLine("=> Ước tính video 1h40: khoảng ${f(est100)} phút")
        }
    }

    companion object {
        /** Các từ có trong file lexicon ("từ || phiên âm"), chữ thường. */
        fun loadLexiconWords(file: File): Set<String> {
            val out = HashSet<String>(200_000)
            file.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val end = line.indexOf(" ||").takeIf { it > 0 } ?: line.indexOf(' ').takeIf { it > 0 } ?: continue
                    out += NameReader.lower(line.substring(0, end))
                }
            }
            return out
        }

        const val SAMPLE_RATE = 16000
        const val WINDOW = 512
        const val UNTRANSLATED = "[chưa dịch được]"

        fun parseLang(raw: String): String =
            raw.removePrefix("<|").removeSuffix("|>").trim().lowercase(Locale.ROOT)

        fun jobDir(ctx: Context, uri: String, sizeBytes: Long): File =
            File(ctx.filesDir, "jobs/" + JobStore.keyFor(uri, sizeBytes))

        private fun sizeOf(ctx: Context, uri: Uri): Long? = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            } ?: uri.path?.let { File(it).length() }
        }.getOrNull()

        /** Mô tả phần đã làm dở của video (nếu có), để hiện trên màn hình. */
        fun pendingLabel(ctx: Context, uri: Uri): String? {
            val size = sizeOf(ctx, uri) ?: return null
            val dir = jobDir(ctx, uri.toString(), size)
            if (!dir.exists()) return null
            return JobStore(dir).progressLabel()
        }

        /** Xóa phần đã làm dở để lần sau làm lại từ đầu. */
        fun discardPending(ctx: Context, uri: Uri) {
            val size = sizeOf(ctx, uri) ?: return
            jobDir(ctx, uri.toString(), size).deleteRecursively()
        }
    }
}
