package com.mk.vietdub

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import com.mk.vietdub.engine.Archive
import com.mk.vietdub.engine.ModelFile
import com.mk.vietdub.engine.Models
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Tiện ích cho kiểm thử trên máy ảo: tải model, chép video mẫu, đọc thông tin video. */
object TestSupport {
    private const val TAG = "MkTest"

    /** Tải (nếu chưa có) các model cần cho quy trình, bằng HTTP trực tiếp. */
    fun ensureModels(ctx: Context, models: List<ModelFile> = Models.ALL) {
        for (m in models) {
            if (Models.isReady(ctx, m)) continue
            val dest = Models.file(ctx, m)
            var lastError: Throwable? = null
            for (url in m.urls) {
                try {
                    Log.i(TAG, "Tải ${m.fileName} từ $url")
                    download(url, dest)
                    lastError = null
                    break
                } catch (e: Throwable) {
                    Log.w(TAG, "Tải lỗi $url: ${e.message}")
                    lastError = e
                }
            }
            lastError?.let { throw it }
            if (m.archive) {
                Archive.extractTarBz2(dest, Models.dir(ctx)) { !it.contains("espeak-ng-data") }
                dest.delete()
            }
            check(Models.isReady(ctx, m)) { "Model ${m.key} chưa sẵn sàng sau khi tải" }
        }
    }

    private fun download(url: String, dest: File) {
        var current = url
        repeat(8) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            val code = conn.responseCode
            if (code in 300..399) {
                current = URL(URL(current), conn.getHeaderField("Location")).toString()
                conn.disconnect()
                return@repeat
            }
            check(code == 200) { "HTTP $code cho $current" }
            val tmp = File(dest.path + ".tmp")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
            conn.disconnect()
            dest.delete()
            check(tmp.renameTo(dest)) { "Không đổi tên được ${dest.name}" }
            return
        }
        error("Chuyển hướng quá nhiều lần: $url")
    }

    /** Chép video mẫu trong assets của gói kiểm thử ra file để app đọc. */
    fun sampleVideo(testCtx: Context, appCtx: Context, asset: String = "sample.mp4"): Uri {
        val f = File(appCtx.cacheDir, asset)
        testCtx.assets.open(asset).use { input -> f.outputStream().use { input.copyTo(it) } }
        return Uri.fromFile(f)
    }

    data class TrackInfo(val hasVideo: Boolean, val hasAudio: Boolean, val durationUs: Long, val audioMime: String?)

    fun tracks(ctx: Context, uri: Uri): TrackInfo {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var v = false
        var a = false
        var dur = 0L
        var amime: String? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) v = true
            if (mime.startsWith("audio/")) {
                a = true
                amime = mime
            }
            if (f.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, f.getLong(MediaFormat.KEY_DURATION))
        }
        ex.release()
        return TrackInfo(v, a, dur, amime)
    }
}
