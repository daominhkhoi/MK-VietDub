package com.mk.vietdub

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mk.vietdub.engine.Downloader
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Kiểm tra bộ tải yt-dlp khởi động được (giải nén Python, chạy được lệnh). */
@RunWith(AndroidJUnit4::class)
class DownloaderInitTest {

    @Test
    fun khoiDongYtDlp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        Downloader.init(app)
        val req = YoutubeDLRequest(emptyList<String>()).apply { addOption("--version") }
        val res = YoutubeDL.execute(req, null, null)
        Log.i("MkTest", "yt-dlp version: ${res.out.trim()}")
        assertTrue("yt-dlp phải in ra số phiên bản", res.out.trim().isNotEmpty())
    }
}
