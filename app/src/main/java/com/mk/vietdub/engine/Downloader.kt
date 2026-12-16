package com.mk.vietdub.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * Tải video Facebook/TikTok (và các trang yt-dlp hỗ trợ) bằng yt-dlp chạy ngay trên máy.
 * Video tải xong được chép vào Thư viện (Movies/MK-VietDub).
 */
object Downloader {
    data class Result(val uri: Uri, val displayName: String, val displayPath: String)

    private const val PROCESS_ID = "mk-download"
    private const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000

    @Volatile private var initialized = false

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        val app = ctx.applicationContext
        YoutubeDL.init(app)
        FFmpeg.init(app)
        initialized = true
    }

    /** Cập nhật yt-dlp tối đa 1 lần/ngày (Facebook, TikTok hay đổi cách chặn tải). */
    fun updateIfStale(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("downloader", Context.MODE_PRIVATE)
        val last = prefs.getLong("last_update", 0L)
        if (System.currentTimeMillis() - last < UPDATE_INTERVAL_MS) return "bỏ qua (mới cập nhật)"
        val status = YoutubeDL.updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        prefs.edit().putLong("last_update", System.currentTimeMillis()).apply()
        return status?.name ?: "?"
    }

    /** Lấy link đầu tiên trong đoạn chữ được chia sẻ (TikTok/Facebook thường kèm chữ). */
    fun extractUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')', ']', '"', '\'')
    }

    fun cancel() {
        runCatching { YoutubeDL.destroyProcessById(PROCESS_ID) }
    }

    /**
     * Tải video về. [onProgress] nhận (0..1, dòng trạng thái của yt-dlp).
     */
    fun download(ctx: Context, url: String, onProgress: (Float, String) -> Unit): Result {
        val dir = File(ctx.getExternalFilesDir(null), "downloads").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }

        val req = YoutubeDLRequest(url).apply {
            // Ưu tiên mp4 H.264 + âm thanh m4a để ghép thuyết minh được.
            addOption("-f", "bv*[vcodec^=avc]+ba[ext=m4a]/b[vcodec^=avc]/bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b")
            addOption("--merge-output-format", "mp4")
            addOption("-o", "${dir.absolutePath}/%(title).60B [%(id)s].%(ext)s")
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--no-part")
        }
        try {
            YoutubeDL.execute(req, PROCESS_ID) { progress, _, line ->
                onProgress((progress / 100f).coerceIn(0f, 1f), line)
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(friendlyError(e.message ?: ""), e)
        }

        val file = dir.listFiles()
            ?.filter { it.isFile && it.length() > 0 && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Không tìm thấy file video sau khi tải")
        return try {
            saveToGallery(ctx, file)
        } finally {
            file.delete()
        }
    }

    /** Đổi lỗi của yt-dlp sang lời giải thích dễ hiểu. */
    fun friendlyError(raw: String): String {
        val m = raw.lowercase()
        return when {
            "login" in m || "cookies" in m || "log in" in m || "private" in m ->
                "Video này cần đăng nhập hoặc không công khai, app chỉ tải được video công khai."
            "unsupported url" in m -> "Link này chưa được hỗ trợ."
            "unable to download webpage" in m || "timed out" in m || "network" in m ->
                "Không kết nối được tới trang web, kiểm tra mạng rồi thử lại."
            "requested format is not available" in m -> "Không tìm thấy định dạng video phù hợp."
            else -> "Tải video lỗi: " + raw.lines().lastOrNull { it.contains("ERROR") }.orEmpty().ifBlank { raw.take(300) }
        }
    }

    private fun saveToGallery(ctx: Context, file: File): Result {
        val name = file.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MK-VietDub")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Không lưu được video vào Thư viện")
            try {
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                    ?: throw IllegalStateException("Không ghi được video vào Thư viện")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            return Result(uri, name, "Movies/MK-VietDub/$name")
        }
        val outDir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "MK-VietDub").apply { mkdirs() }
        val dest = File(outDir, name)
        file.copyTo(dest, overwrite = true)
        return Result(Uri.fromFile(dest), name, dest.absolutePath)
    }
}
