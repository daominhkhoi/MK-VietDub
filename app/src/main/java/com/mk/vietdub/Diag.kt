package com.mk.vietdub

import android.app.Application
import android.util.Log

/** Ghi chẩn đoán nội bộ vào Logcat. */
object Diag {
    fun init(app: Application) {
        // Dọn dữ liệu báo lỗi do các bản cũ ghi trong bộ nhớ riêng.
        runCatching {
            val old = java.io.File(app.filesDir, "diag")
            java.io.File(old, "crash.txt").delete()
            java.io.File(old, "step.txt").delete()
        }
    }

    fun step(text: String) {
        Log.d("MKVietDub", text)
    }
}
