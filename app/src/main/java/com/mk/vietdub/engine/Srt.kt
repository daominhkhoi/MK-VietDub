package com.mk.vietdub.engine

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.Locale

/** Một câu thoại có mốc thời gian. */
data class Segment(
    val index: Int,
    val startSec: Double,
    val endSec: Double,
    val text: String,
    val lang: String,
    val vi: String = "",
)

object Srt {
    fun time(sec: Double): String {
        val ms = (sec * 1000).toLong().coerceAtLeast(0)
        val h = ms / 3_600_000
        val m = (ms / 60_000) % 60
        val s = (ms / 1000) % 60
        val milli = ms % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }

    fun vietnamese(segments: List<Segment>): String = buildString {
        segments.forEachIndexed { i, seg ->
            append(i + 1).append('\n')
            append(time(seg.startSec)).append(" --> ").append(time(seg.endSec)).append('\n')
            append(seg.vi.ifBlank { seg.text }).append("\n\n")
        }
    }

    fun bilingual(segments: List<Segment>): String = buildString {
        segments.forEachIndexed { i, seg ->
            append(i + 1).append('\n')
            append(time(seg.startSec)).append(" --> ").append(time(seg.endSec)).append('\n')
            append(seg.text).append('\n')
            append(seg.vi).append("\n\n")
        }
    }

    /**
     * Lưu file vào thư mục Download/MK-VietDub (thấy được trong app Quản lý file).
     * Trả về đường dẫn để hiện cho người dùng.
     */
    fun saveToDownloads(ctx: Context, fileName: String, content: String, mime: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MK-VietDub")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Không tạo được file $fileName")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Download/MK-VietDub/$fileName"
        } else {
            val dir = File(ctx.getExternalFilesDir(null), "output").apply { mkdirs() }
            val f = File(dir, fileName)
            f.writeBytes(bytes)
            return f.absolutePath
        }
    }
}
