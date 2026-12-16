package com.mk.vietdub.engine

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Một file model cần tải về máy. */
data class ModelFile(
    val key: String,
    val label: String,
    val fileName: String,
    val urls: List<String>,
    val approxBytes: Long,
    val minBytes: Long,
    /** File nén .tar.bz2: sau khi tải sẽ giải nén, rồi kiểm tra các file trong [checkFiles]. */
    val archive: Boolean = false,
    /** Đường dẫn (tính từ thư mục models) phải có sau khi giải nén; file đầu tiên phải >= minBytes. */
    val checkFiles: List<String> = emptyList(),
)

data class DownloadInfo(
    val status: Int,
    val downloaded: Long,
    val total: Long,
    val reason: Int,
)

/**
 * Quản lý việc tải model bằng DownloadManager của Android: tải ngầm, tự nối lại khi mất mạng,
 * vẫn chạy khi đóng app. Mỗi model có 2 địa chỉ (Hugging Face và bản mirror).
 */
object Models {
    private const val HF = "https://huggingface.co"
    private const val HF_MIRROR = "https://hf-mirror.com"
    private const val SENSE_VOICE = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"

    val VAD = ModelFile(
        key = "vad",
        label = "Phát hiện giọng nói (Silero VAD)",
        fileName = "silero_vad.onnx",
        urls = listOf(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        ),
        approxBytes = 2_000_000,
        minBytes = 500_000,
    )

    val ASR = ModelFile(
        key = "asr",
        label = "Nghe lời thoại (SenseVoice)",
        fileName = "sensevoice-model.int8.onnx",
        urls = listOf(
            "$HF/$SENSE_VOICE/resolve/main/model.int8.onnx",
            "$HF_MIRROR/$SENSE_VOICE/resolve/main/model.int8.onnx",
        ),
        approxBytes = 240_000_000,
        minBytes = 100_000_000,
    )

    val ASR_TOKENS = ModelFile(
        key = "asr_tokens",
        label = "Từ điển của SenseVoice",
        fileName = "sensevoice-tokens.txt",
        urls = listOf(
            "$HF/$SENSE_VOICE/resolve/main/tokens.txt",
            "$HF_MIRROR/$SENSE_VOICE/resolve/main/tokens.txt",
        ),
        approxBytes = 300_000,
        minBytes = 50_000,
    )

    private const val SHERPA_TTS = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
    const val VOICE_DIR = "vits-piper-vi_VN-vais1000-medium"

    val TTS_VOICE = ModelFile(
        key = "tts_voice",
        label = "Giọng đọc tiếng Việt (Piper vais1000)",
        fileName = "$VOICE_DIR.tar.bz2",
        urls = listOf("$SHERPA_TTS/$VOICE_DIR.tar.bz2"),
        approxBytes = 65_000_000,
        minBytes = 20_000_000,
        archive = true,
        checkFiles = listOf("$VOICE_DIR/vi_VN-vais1000-medium.onnx", "$VOICE_DIR/tokens.txt"),
    )

    val TTS_LEXICON = ModelFile(
        key = "tts_lexicon",
        label = "Cách đọc tiếng Việt (lexicon)",
        fileName = "lexicon-vi.txt",
        urls = listOf("$SHERPA_TTS/lexicon-vi.txt"),
        approxBytes = 2_000_000,
        minBytes = 50_000,
    )

    val TTS_NORMALIZER = ModelFile(
        key = "tts_tn",
        label = "Đọc số, ngày tháng tiếng Việt",
        fileName = "vietnamese-tn.tar.bz2",
        urls = listOf("$SHERPA_TTS/vietnamese-tn.tar.bz2"),
        approxBytes = 1_000_000,
        minBytes = 1_000,
        archive = true,
        checkFiles = listOf("vietnamese-tn/vietnamese_tn.fst"),
    )

    const val VOICE_EN_DIR = "vits-piper-en_US-lessac-medium"

    /** Giọng Mỹ: đọc tên riêng, từ tiếng Anh còn giữ nguyên trong bản dịch. */
    val TTS_VOICE_EN = ModelFile(
        key = "tts_voice_en",
        label = "Giọng đọc tiếng Anh (Piper lessac)",
        fileName = "$VOICE_EN_DIR.tar.bz2",
        urls = listOf("$SHERPA_TTS/$VOICE_EN_DIR.tar.bz2"),
        approxBytes = 67_000_000,
        minBytes = 20_000_000,
        archive = true,
        checkFiles = listOf("$VOICE_EN_DIR/en_US-lessac-medium.onnx", "$VOICE_EN_DIR/tokens.txt"),
    )

    val TTS_LEXICON_EN = ModelFile(
        key = "tts_lexicon_en",
        label = "Cách đọc tiếng Anh (lexicon)",
        fileName = "lexicon-en-us.txt",
        urls = listOf("$SHERPA_TTS/lexicon-en-us.txt"),
        approxBytes = 6_300_000,
        minBytes = 1_000_000,
    )

    val ALL = listOf(VAD, ASR, ASR_TOKENS, TTS_VOICE, TTS_LEXICON, TTS_NORMALIZER, TTS_VOICE_EN, TTS_LEXICON_EN)

    fun voiceModel(ctx: Context) = File(dir(ctx), TTS_VOICE.checkFiles[0])
    fun voiceTokens(ctx: Context) = File(dir(ctx), TTS_VOICE.checkFiles[1])
    fun voiceEnModel(ctx: Context) = File(dir(ctx), TTS_VOICE_EN.checkFiles[0])
    fun voiceEnTokens(ctx: Context) = File(dir(ctx), TTS_VOICE_EN.checkFiles[1])
    fun normalizerFst(ctx: Context) = File(dir(ctx), TTS_NORMALIZER.checkFiles[0])

    private val extractor = Executors.newSingleThreadExecutor()
    private val extracting = ConcurrentHashMap<String, Boolean>()
    private val extractErrors = ConcurrentHashMap<String, String>()

    private const val PREFS = "models"

    fun dir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null), "models").apply { mkdirs() }

    fun file(ctx: Context, m: ModelFile): File = File(dir(ctx), m.fileName)

    private fun partFile(ctx: Context, m: ModelFile): File = File(dir(ctx), m.fileName + ".download")

    fun isReady(ctx: Context, m: ModelFile): Boolean {
        if (m.archive) {
            val files = m.checkFiles.map { File(dir(ctx), it) }
            return files.all { it.exists() && it.length() > 0 } && files[0].length() >= m.minBytes
        }
        val f = file(ctx, m)
        return f.exists() && f.length() >= m.minBytes
    }

    /** Giải nén file .tar.bz2 đã tải (chạy nền, mỗi lần một file). */
    private fun startExtract(ctx: Context, m: ModelFile) {
        if (extracting.putIfAbsent(m.key, true) != null) return
        extractErrors.remove(m.key)
        val app = ctx.applicationContext
        extractor.execute {
            try {
                Archive.extractTarBz2(file(app, m), dir(app)) { name -> !name.contains("espeak-ng-data") }
                if (isReady(app, m)) file(app, m).delete()
                else extractErrors[m.key] = "Giải nén xong nhưng thiếu file"
            } catch (e: Throwable) {
                extractErrors[m.key] = "Giải nén lỗi: ${e.message}"
                file(app, m).delete()
            } finally {
                extracting.remove(m.key)
            }
        }
    }

    fun allReady(ctx: Context): Boolean = ALL.all { isReady(ctx, it) }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun dm(ctx: Context) = ctx.getSystemService(DownloadManager::class.java)

    /** Bắt đầu tải các model còn thiếu (bỏ qua model đang tải). */
    fun startMissing(ctx: Context) {
        for (m in ALL) {
            if (isReady(ctx, m)) continue
            if (m.archive && (extracting.containsKey(m.key) || file(ctx, m).exists())) continue
            val id = prefs(ctx).getLong("id_${m.key}", -1L)
            if (id >= 0) {
                val info = query(ctx, id)
                if (info != null && info.status in setOf(
                        DownloadManager.STATUS_PENDING,
                        DownloadManager.STATUS_RUNNING,
                        DownloadManager.STATUS_PAUSED,
                    )
                ) continue
            }
            enqueue(ctx, m, urlIndex = 0)
        }
    }

    private fun enqueue(ctx: Context, m: ModelFile, urlIndex: Int) {
        partFile(ctx, m).delete()
        val req = DownloadManager.Request(Uri.parse(m.urls[urlIndex]))
            .setTitle("MK VietDub: ${m.label}")
            .setDescription(m.fileName)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setDestinationInExternalFilesDir(ctx, "models", m.fileName + ".download")
        val id = dm(ctx).enqueue(req)
        prefs(ctx).edit()
            .putLong("id_${m.key}", id)
            .putInt("url_${m.key}", urlIndex)
            .apply()
    }

    private fun query(ctx: Context, id: Long): DownloadInfo? {
        dm(ctx).query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (c == null || !c.moveToFirst()) return null
            return DownloadInfo(
                status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                downloaded = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
            )
        }
    }

    /**
     * Cập nhật trạng thái tải: đổi tên file khi tải xong, thử địa chỉ dự phòng khi lỗi.
     * Trả về tiến độ (0..1) cho từng model, hoặc null nếu model chưa tải/không tải.
     */
    fun poll(ctx: Context): Map<String, ModelStatus> {
        val result = mutableMapOf<String, ModelStatus>()
        for (m in ALL) {
            if (isReady(ctx, m)) {
                result[m.key] = ModelStatus.Ready
                continue
            }
            if (m.archive) {
                if (extracting.containsKey(m.key)) {
                    result[m.key] = ModelStatus.Extracting
                    continue
                }
                extractErrors[m.key]?.let {
                    result[m.key] = ModelStatus.Failed(it)
                    continue
                }
                if (file(ctx, m).exists() && file(ctx, m).length() >= 1000) {
                    startExtract(ctx, m)
                    result[m.key] = ModelStatus.Extracting
                    continue
                }
            }
            val id = prefs(ctx).getLong("id_${m.key}", -1L)
            if (id < 0) {
                result[m.key] = ModelStatus.Missing
                continue
            }
            val info = query(ctx, id)
            if (info == null) {
                result[m.key] = ModelStatus.Missing
                continue
            }
            when (info.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val part = partFile(ctx, m)
                    val dest = file(ctx, m)
                    if (part.exists()) {
                        dest.delete()
                        part.renameTo(dest)
                    }
                    if (m.archive) {
                        if (dest.exists()) startExtract(ctx, m)
                        result[m.key] = if (dest.exists() || extracting.containsKey(m.key)) {
                            ModelStatus.Extracting
                        } else {
                            ModelStatus.Failed(extractErrors[m.key] ?: "Không thấy file đã tải")
                        }
                        continue
                    }
                    result[m.key] = if (isReady(ctx, m)) {
                        ModelStatus.Ready
                    } else {
                        ModelStatus.Failed("File tải về quá nhỏ (${dest.length()} byte)")
                    }
                }
                DownloadManager.STATUS_FAILED -> {
                    val urlIndex = prefs(ctx).getInt("url_${m.key}", 0)
                    if (urlIndex + 1 < m.urls.size) {
                        dm(ctx).remove(id)
                        enqueue(ctx, m, urlIndex + 1)
                        result[m.key] = ModelStatus.Downloading(0f, 0L, m.approxBytes)
                    } else {
                        result[m.key] = ModelStatus.Failed("Lỗi tải (mã ${info.reason})")
                    }
                }
                else -> {
                    val total = if (info.total > 0) info.total else m.approxBytes
                    result[m.key] = ModelStatus.Downloading(
                        (info.downloaded.toFloat() / total).coerceIn(0f, 1f),
                        info.downloaded,
                        total,
                    )
                }
            }
        }
        return result
    }

    /** Xóa model dịch HY-MT của bản thử cũ (khoảng 1,1 GB) vì đã chuyển sang Google Dịch offline. */
    fun removeOldTranslationModel(ctx: Context) {
        val id = prefs(ctx).getLong("id_mt", -1L)
        if (id >= 0) {
            runCatching { dm(ctx).remove(id) }
            prefs(ctx).edit().remove("id_mt").remove("url_mt").apply()
        }
        File(dir(ctx), "HY-MT1.5-1.8B-Q4_K_M.gguf").delete()
        File(dir(ctx), "HY-MT1.5-1.8B-Q4_K_M.gguf.download").delete()
    }

    /** Xóa lượt tải lỗi để có thể bấm tải lại từ đầu. */
    fun resetFailed(ctx: Context) {
        extractErrors.clear()
        for (m in ALL) {
            if (isReady(ctx, m)) continue
            if (m.archive && (extracting.containsKey(m.key) || file(ctx, m).exists())) continue
            val id = prefs(ctx).getLong("id_${m.key}", -1L)
            if (id >= 0) {
                val info = query(ctx, id)
                if (info == null || info.status == DownloadManager.STATUS_FAILED) {
                    dm(ctx).remove(id)
                    prefs(ctx).edit().remove("id_${m.key}").remove("url_${m.key}").apply()
                }
            }
        }
    }
}

sealed class ModelStatus {
    data object Missing : ModelStatus()
    data object Ready : ModelStatus()
    data object Extracting : ModelStatus()
    data class Downloading(val fraction: Float, val done: Long, val total: Long) : ModelStatus()
    data class Failed(val message: String) : ModelStatus()
}
