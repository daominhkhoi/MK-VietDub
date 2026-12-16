package com.mk.vietdub.engine

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File

/** Một file model cần tải về máy. */
data class ModelFile(
    val key: String,
    val label: String,
    val fileName: String,
    val urls: List<String>,
    val approxBytes: Long,
    val minBytes: Long,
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

    val ALL = listOf(VAD, ASR, ASR_TOKENS)

    private const val PREFS = "models"

    fun dir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null), "models").apply { mkdirs() }

    fun file(ctx: Context, m: ModelFile): File = File(dir(ctx), m.fileName)

    private fun partFile(ctx: Context, m: ModelFile): File = File(dir(ctx), m.fileName + ".download")

    fun isReady(ctx: Context, m: ModelFile): Boolean {
        val f = file(ctx, m)
        return f.exists() && f.length() >= m.minBytes
    }

    fun allReady(ctx: Context): Boolean = ALL.all { isReady(ctx, it) }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun dm(ctx: Context) = ctx.getSystemService(DownloadManager::class.java)

    /** Bắt đầu tải các model còn thiếu (bỏ qua model đang tải). */
    fun startMissing(ctx: Context) {
        for (m in ALL) {
            if (isReady(ctx, m)) continue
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
        for (m in ALL) {
            if (isReady(ctx, m)) continue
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
    data class Downloading(val fraction: Float, val done: Long, val total: Long) : ModelStatus()
    data class Failed(val message: String) : ModelStatus()
}
