package com.mk.vietdub.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File

/** Nơi lưu video thuyết minh: thư mục Movies/MK-VietDub (hiện trong Thư viện ảnh). */
class OutputVideo(val uri: Uri, val displayPath: String, private val file: File?) {
    fun open(ctx: Context): ParcelFileDescriptor =
        if (file != null) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
        } else {
            ctx.contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("Không mở được file video để ghi")
        }

    /** Đánh dấu file đã ghi xong để hiện trong Thư viện. */
    fun publish(ctx: Context) {
        if (file == null && Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            ctx.contentResolver.update(uri, v, null, null)
        }
    }

    fun discard(ctx: Context) {
        if (file != null) file.delete() else runCatching { ctx.contentResolver.delete(uri, null, null) }
    }

    companion object {
        fun create(ctx: Context, fileName: String): OutputVideo {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MK-VietDub")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Không tạo được file video $fileName")
                return OutputVideo(uri, "Movies/MK-VietDub/$fileName", null)
            }
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "MK-VietDub").apply { mkdirs() }
            val f = File(dir, fileName)
            return OutputVideo(Uri.fromFile(f), f.absolutePath, f)
        }
    }
}
